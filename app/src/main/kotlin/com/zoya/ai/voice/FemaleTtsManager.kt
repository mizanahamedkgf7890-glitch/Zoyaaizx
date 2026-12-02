package com.zoya.ai.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.zoya.ai.data.GeminiPayloadCodec
import com.zoya.ai.model.AnimeExpression
import com.zoya.ai.model.FemaleVoiceOption
import com.zoya.ai.model.VoiceEngineOption
import com.zoya.ai.model.VoiceSettings
import com.zoya.ai.model.ZoyaLanguage
import java.util.Locale
import java.util.UUID

data class VoiceCandidate(
    val id: String,
    val localeTag: String,
    val isNetworkRequired: Boolean,
    val quality: Int
)

data class VoiceLockResolution(
    val resolvedVoiceId: String?,
    val autoLockedVoiceId: String?,
    val activeLabel: String,
    val fallbackNotice: String?,
    val languageSupported: Boolean,
    val voiceUnavailable: Boolean = false,
    val resolvedVoiceName: String? = null
)

data class TtsInventorySnapshot(
    val ready: Boolean,
    val activeLabel: String,
    val activeEnginePackage: String?,
    val activeEngineLabel: String,
    val voices: List<FemaleVoiceOption>,
    val engines: List<VoiceEngineOption>,
    val qualityNotice: String?,
    val fallbackNotice: String?,
    val autoLockedVoiceId: String? = null,
    val autoLockedVoiceName: String? = null
)

class FemaleTtsManager(
    context: Context,
    initialEnginePackage: String? = null,
    private val onInventorySnapshot: (TtsInventorySnapshot) -> Unit = {},
    private val onAudioFocusInterrupted: () -> Unit = {}
) : TextToSpeech.OnInitListener {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val ttsAudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANT)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private var currentEnginePackage: String? = initialEnginePackage?.trim()?.ifBlank { null }
    private var tts: TextToSpeech? = createTtsInstance(currentEnginePackage)
    private var isInitialized = false
    private var currentCallbacks: UtteranceCallbacks? = null
    private var currentStartUtteranceId: String? = null
    private var currentFinalUtteranceId: String? = null
    private var hasStartedCurrentSpeech = false
    @Volatile
    private var isStreamingSessionActive = false
    @Volatile
    private var streamingSessionStreamEnded = false
    @Volatile
    private var hasQueuedAnyStreamingChunk = false
    private var streamingPauseMs = 115L
    private var activeFocusRequest: AudioFocusRequest? = null
    private var latestSettings: VoiceSettings = VoiceSettings(selectedEnginePackage = currentEnginePackage)
    private var latestLanguage: ZoyaLanguage = ZoyaLanguage.HINGLISH

    private val utteranceTimeoutRunnable = Runnable {
        if (!hasStartedCurrentSpeech && currentCallbacks != null) {
            val cb = currentCallbacks
            clearUtteranceTracking()
            abandonAudioFocus()
            try {
                tts?.stop()
            } catch (_: Exception) {
            }
            cb?.onError?.invoke("Text-to-Speech engine timed out before audio started.")
        }
    }

    private data class UtteranceCallbacks(
        val onStart: () -> Unit,
        val onWordBoundary: () -> Unit,
        val onDone: () -> Unit,
        val onError: (String) -> Unit
    )

    private data class PendingInitSpeak(
        val text: String,
        val language: ZoyaLanguage,
        val settings: VoiceSettings,
        val expression: AnimeExpression,
        val excludeVoiceIds: Set<String>,
        val callbacks: UtteranceCallbacks
    )

    private var pendingInitSpeak: PendingInitSpeak? = null

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                mainHandler.post {
                    if (currentCallbacks != null) {
                        stop()
                        onAudioFocusInterrupted()
                    }
                }
            }
        }
    }

    private fun createTtsInstance(enginePackage: String?): TextToSpeech? {
        return try {
            if (enginePackage.isNullOrBlank()) {
                TextToSpeech(appContext, this)
            } else {
                TextToSpeech(appContext, this, enginePackage)
            }
        } catch (_: Exception) {
            null
        }
    }

    override fun onInit(status: Int) {
        val engine = tts ?: return
        if (status != TextToSpeech.SUCCESS) {
            isInitialized = false
            val targetLabel = currentEnginePackage ?: "System Default TTS"
            val message =
                "Android TTS engine ($targetLabel) failed to initialize (code $status). Select another TTS engine in ZOYA Settings or check Android Text-to-Speech settings."
            val failedPending = pendingInitSpeak
            pendingInitSpeak = null
            mainHandler.post {
                onInventorySnapshot(
                    TtsInventorySnapshot(
                        ready = false,
                        activeLabel = "TTS Initialization Error",
                        activeEnginePackage = currentEnginePackage,
                        activeEngineLabel = targetLabel,
                        voices = emptyList(),
                        engines = emptyList(),
                        qualityNotice = message,
                        fallbackNotice = message
                    )
                )
                failedPending?.callbacks?.onError?.invoke(message)
            }
            return
        }

        isInitialized = true
        try {
            engine.setAudioAttributes(ttsAudioAttributes)
            engine.setPitch(latestSettings.pitch.coerceIn(VoiceSettings.MIN_PITCH, VoiceSettings.MAX_PITCH))
            engine.setSpeechRate(latestSettings.speed.coerceIn(VoiceSettings.MIN_SPEED, VoiceSettings.MAX_SPEED))
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    mainHandler.post {
                        if (!hasStartedCurrentSpeech && utteranceId == currentStartUtteranceId) {
                            hasStartedCurrentSpeech = true
                            mainHandler.removeCallbacks(utteranceTimeoutRunnable)
                            currentCallbacks?.onStart?.invoke()
                        }
                    }
                }

                override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                    mainHandler.post {
                        if (currentCallbacks != null) {
                            currentCallbacks?.onWordBoundary?.invoke()
                        }
                    }
                }

                override fun onDone(utteranceId: String?) {
                    mainHandler.post {
                        if (utteranceId != null && utteranceId == currentFinalUtteranceId) {
                            if (isStreamingSessionActive && !streamingSessionStreamEnded) {
                                currentFinalUtteranceId = null
                                return@post
                            }
                            abandonAudioFocus()
                            val cb = currentCallbacks
                            clearUtteranceTracking()
                            cb?.onDone?.invoke()
                        }
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    mainHandler.post {
                        abandonAudioFocus()
                        val cb = currentCallbacks
                        clearUtteranceTracking()
                        cb?.onError?.invoke("Text-to-Speech playback error.")
                    }
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    mainHandler.post {
                        abandonAudioFocus()
                        val cb = currentCallbacks
                        clearUtteranceTracking()
                        cb?.onError?.invoke("Text-to-Speech playback error (code $errorCode).")
                    }
                }
            })
        } catch (_: Exception) {
        }

        refreshVoiceInventory(latestLanguage, latestSettings)
        val queued = pendingInitSpeak
        pendingInitSpeak = null
        if (queued != null) {
            mainHandler.post {
                speak(
                    text = queued.text,
                    language = queued.language,
                    settings = queued.settings,
                    expression = queued.expression,
                    excludeVoiceIds = queued.excludeVoiceIds,
                    onStart = queued.callbacks.onStart,
                    onWordBoundary = queued.callbacks.onWordBoundary,
                    onDone = queued.callbacks.onDone,
                    onError = queued.callbacks.onError
                )
            }
        }
    }

    fun switchEngine(enginePackage: String?, language: ZoyaLanguage, settings: VoiceSettings) {
        val normalizedPkg = enginePackage?.trim()?.ifBlank { null }
        latestLanguage = language
        latestSettings = settings.copy(selectedEnginePackage = normalizedPkg)
        if (normalizedPkg == currentEnginePackage && tts != null && isInitialized) {
            refreshVoiceInventory(language, latestSettings)
            return
        }

        stop()
        try {
            tts?.shutdown()
        } catch (_: Exception) {
        }
        tts = null
        isInitialized = false
        currentEnginePackage = normalizedPkg
        tts = createTtsInstance(normalizedPkg)
    }

    fun resetEngine(language: ZoyaLanguage, settings: VoiceSettings) {
        val normalizedPkg = settings.selectedEnginePackage?.trim()?.ifBlank { null }
        latestLanguage = language
        latestSettings = settings.copy(selectedEnginePackage = normalizedPkg)
        stop()
        try {
            tts?.shutdown()
        } catch (_: Exception) {
        }
        tts = null
        isInitialized = false
        currentEnginePackage = normalizedPkg
        tts = createTtsInstance(normalizedPkg)
    }

    fun ensureEngineReady(language: ZoyaLanguage, settings: VoiceSettings) {
        latestLanguage = language
        latestSettings = settings
        val desiredPkg = settings.selectedEnginePackage?.trim()?.ifBlank { null }
        if (tts == null || desiredPkg != currentEnginePackage) {
            switchEngine(desiredPkg, language, settings)
            return
        }
        if (isInitialized) {
            refreshVoiceInventory(language, settings)
        }
    }

    fun refreshVoiceInventory(language: ZoyaLanguage, settings: VoiceSettings) {
        latestLanguage = language
        latestSettings = settings
        val engine = tts ?: return
        if (!isInitialized) return

        val engines = discoverAvailableEngines(engine)
        val engineLabel = resolveActiveEngineLabel(engine, currentEnginePackage, engines)
        val effectiveLocaleTag = language.ttsLocaleTag
        val discovered = discoverFemaleVoices(engine.voices.orEmpty(), effectiveLocaleTag)
        val resolution = applyLockedVoiceAndProsody(
            engine = engine,
            preferredLocaleTag = effectiveLocaleTag,
            settings = settings
        )
        val qualityNotice = buildVoiceQualityNotice(engine, discovered, effectiveLocaleTag)

        mainHandler.post {
            onInventorySnapshot(
                TtsInventorySnapshot(
                    ready = !resolution.voiceUnavailable,
                    activeLabel = resolution.activeLabel,
                    activeEnginePackage = currentEnginePackage,
                    activeEngineLabel = engineLabel,
                    voices = discovered,
                    engines = engines,
                    qualityNotice = qualityNotice,
                    fallbackNotice = resolution.fallbackNotice,
                    autoLockedVoiceId = resolution.autoLockedVoiceId,
                    autoLockedVoiceName = if (resolution.autoLockedVoiceId != null) resolution.resolvedVoiceName else null
                )
            )
        }
    }

    fun speak(
        text: String,
        language: ZoyaLanguage,
        settings: VoiceSettings,
        expression: AnimeExpression = AnimeExpression.NEUTRAL,
        excludeVoiceIds: Set<String> = emptySet(),
        onStart: () -> Unit,
        onWordBoundary: () -> Unit = {},
        onDone: () -> Unit,
        onError: (String) -> Unit
    ) {
        latestLanguage = language
        latestSettings = settings

        val engine = tts
        if (!isInitialized || engine == null) {
            pendingInitSpeak = PendingInitSpeak(
                text = text,
                language = language,
                settings = settings,
                expression = expression,
                excludeVoiceIds = excludeVoiceIds,
                callbacks = UtteranceCallbacks(onStart, onWordBoundary, onDone, onError)
            )
            if (tts == null) {
                ensureEngineReady(language, settings)
            }
            return
        }
        pendingInitSpeak = null

        val cleanText = GeminiPayloadCodec.stripEmojisForTts(GeminiPayloadCodec.sanitizeForSpeech(text))
        if (cleanText.isEmpty()) {
            onError("Response text was empty after speech sanitization.")
            return
        }

        // Stop any active or queued utterance before queuing the next spoken response.
        clearUtteranceTracking()
        try {
            engine.stop()
        } catch (_: Exception) {
        }

        // Preserve consistent speaking style when voice lock is active; never switch voice ID based on text script.
        val effectiveSettings = if (settings.voiceLocked) {
            settings
        } else {
            applyExpressiveTone(settings, expression)
        }

        val engines = discoverAvailableEngines(engine)
        val engineLabel = resolveActiveEngineLabel(engine, currentEnginePackage, engines)
        val requestedLocaleTag = language.ttsLocaleTag
        val resolution = applyLockedVoiceAndProsody(
            engine = engine,
            preferredLocaleTag = requestedLocaleTag,
            settings = effectiveSettings,
            excludeVoiceIds = excludeVoiceIds
        )
        val discovered = discoverFemaleVoices(engine.voices.orEmpty(), requestedLocaleTag)
        val qualityNotice = buildVoiceQualityNotice(engine, discovered, requestedLocaleTag)

        mainHandler.post {
            onInventorySnapshot(
                TtsInventorySnapshot(
                    ready = !resolution.voiceUnavailable,
                    activeLabel = resolution.activeLabel,
                    activeEnginePackage = currentEnginePackage,
                    activeEngineLabel = engineLabel,
                    voices = discovered,
                    engines = engines,
                    qualityNotice = qualityNotice,
                    fallbackNotice = resolution.fallbackNotice,
                    autoLockedVoiceId = resolution.autoLockedVoiceId,
                    autoLockedVoiceName = if (resolution.autoLockedVoiceId != null) resolution.resolvedVoiceName else null
                )
            )
        }

        if ((settings.voiceLocked && !settings.autoVoiceFallback) && resolution.voiceUnavailable) {
            onError(
                resolution.fallbackNotice
                    ?: "Selected female voice is unavailable on the active TTS engine. Voice Lock will auto-release so you can pick or reset another voice."
            )
            return
        }

        if (!requestAudioFocus()) {
            onError("Audio focus is currently held by another app.")
            return
        }

        val sentences = splitIntoNaturalSentences(cleanText)
        if (sentences.isEmpty()) {
            abandonAudioFocus()
            onError("Nothing to speak.")
            return
        }

        currentCallbacks = UtteranceCallbacks(onStart, onWordBoundary, onDone, onError)

        val firstId = UUID.randomUUID().toString()
        val lastId = if (sentences.size == 1) firstId else UUID.randomUUID().toString()
        currentStartUtteranceId = firstId
        currentFinalUtteranceId = lastId

        val pauseDurationMs = when {
            settings.voiceLocked -> 140L
            expression == AnimeExpression.CARING -> 195L
            expression == AnimeExpression.CELEBRATING -> 120L
            expression == AnimeExpression.HAPPY || expression == AnimeExpression.PLAYFUL -> 135L
            else -> 150L
        }

        mainHandler.postDelayed(utteranceTimeoutRunnable, UTTERANCE_START_TIMEOUT_MS)

        try {
            sentences.forEachIndexed { index, sentence ->
                val utteranceId = when (index) {
                    0 -> firstId
                    sentences.lastIndex -> lastId
                    else -> UUID.randomUUID().toString()
                }
                val queueMode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                val result = engine.speak(sentence, queueMode, null, utteranceId)
                if (result == TextToSpeech.ERROR) {
                    abandonAudioFocus()
                    clearUtteranceTracking()
                    onError("Failed to queue speech on device TTS engine.")
                    return
                }

                if (index < sentences.lastIndex) {
                    engine.playSilentUtterance(pauseDurationMs, TextToSpeech.QUEUE_ADD, UUID.randomUUID().toString())
                }
            }
        } catch (ex: Exception) {
            abandonAudioFocus()
            clearUtteranceTracking()
            onError("Text-to-Speech error: ${ex.message ?: "Playback failed"}")
        }
    }

    fun startStreamingSpeechSession(
        language: ZoyaLanguage,
        settings: VoiceSettings,
        expression: AnimeExpression = AnimeExpression.NEUTRAL,
        excludeVoiceIds: Set<String> = emptySet(),
        onStart: () -> Unit,
        onWordBoundary: () -> Unit = {},
        onDone: () -> Unit,
        onError: (String) -> Unit
    ): Boolean {
        latestLanguage = language
        latestSettings = settings

        val engine = tts
        if (!isInitialized || engine == null) {
            if (tts == null) {
                ensureEngineReady(language, settings)
            }
            onError("Text-to-Speech engine is initializing. Please retry in a moment.")
            return false
        }

        clearUtteranceTracking()
        try {
            engine.stop()
        } catch (_: Exception) {
        }

        val effectiveSettings = if (settings.voiceLocked) {
            settings
        } else {
            applyExpressiveTone(settings, expression)
        }

        val engines = discoverAvailableEngines(engine)
        val engineLabel = resolveActiveEngineLabel(engine, currentEnginePackage, engines)
        val requestedLocaleTag = language.ttsLocaleTag
        val resolution = applyLockedVoiceAndProsody(
            engine = engine,
            preferredLocaleTag = requestedLocaleTag,
            settings = effectiveSettings,
            excludeVoiceIds = excludeVoiceIds
        )
        val discovered = discoverFemaleVoices(engine.voices.orEmpty(), requestedLocaleTag)
        val qualityNotice = buildVoiceQualityNotice(engine, discovered, requestedLocaleTag)

        mainHandler.post {
            onInventorySnapshot(
                TtsInventorySnapshot(
                    ready = !resolution.voiceUnavailable,
                    activeLabel = resolution.activeLabel,
                    activeEnginePackage = currentEnginePackage,
                    activeEngineLabel = engineLabel,
                    voices = discovered,
                    engines = engines,
                    qualityNotice = qualityNotice,
                    fallbackNotice = resolution.fallbackNotice,
                    autoLockedVoiceId = resolution.autoLockedVoiceId,
                    autoLockedVoiceName = if (resolution.autoLockedVoiceId != null) resolution.resolvedVoiceName else null
                )
            )
        }

        if ((settings.voiceLocked && !settings.autoVoiceFallback) && resolution.voiceUnavailable) {
            onError(
                resolution.fallbackNotice
                    ?: "Selected female voice is unavailable on the active TTS engine. Voice Lock will auto-release so you can pick or reset another voice."
            )
            return false
        }

        if (!requestAudioFocus()) {
            onError("Audio focus is currently held by another app.")
            return false
        }

        streamingPauseMs = when {
            settings.voiceLocked -> 115L
            expression == AnimeExpression.CARING -> 160L
            expression == AnimeExpression.CELEBRATING -> 100L
            else -> 115L
        }
        isStreamingSessionActive = true
        streamingSessionStreamEnded = false
        hasQueuedAnyStreamingChunk = false
        currentCallbacks = UtteranceCallbacks(onStart, onWordBoundary, onDone, onError)
        return true
    }

    fun enqueueStreamingSentence(rawSentence: String): Boolean {
        val engine = tts
        if (!isStreamingSessionActive || !isInitialized || engine == null) return false
        val clean = GeminiPayloadCodec.stripEmojisForTts(GeminiPayloadCodec.sanitizeForSpeech(rawSentence))
        if (clean.isEmpty()) return true

        val utteranceId = UUID.randomUUID().toString()
        val isFirst = !hasQueuedAnyStreamingChunk
        return try {
            if (isFirst) {
                hasQueuedAnyStreamingChunk = true
                currentStartUtteranceId = utteranceId
                currentFinalUtteranceId = utteranceId
                mainHandler.postDelayed(utteranceTimeoutRunnable, UTTERANCE_START_TIMEOUT_MS)
                val res = engine.speak(clean, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
                if (res == TextToSpeech.ERROR) {
                    val cb = currentCallbacks
                    abandonAudioFocus()
                    clearUtteranceTracking()
                    cb?.onError?.invoke("Failed to queue speech on device TTS engine.")
                    false
                } else {
                    true
                }
            } else {
                engine.playSilentUtterance(streamingPauseMs, TextToSpeech.QUEUE_ADD, UUID.randomUUID().toString())
                currentFinalUtteranceId = utteranceId
                val res = engine.speak(clean, TextToSpeech.QUEUE_ADD, null, utteranceId)
                if (res == TextToSpeech.ERROR) {
                    val cb = currentCallbacks
                    abandonAudioFocus()
                    clearUtteranceTracking()
                    cb?.onError?.invoke("Failed to queue streamed sentence on device TTS engine.")
                    false
                } else {
                    true
                }
            }
        } catch (ex: Exception) {
            val cb = currentCallbacks
            abandonAudioFocus()
            clearUtteranceTracking()
            cb?.onError?.invoke("Text-to-Speech error: ${ex.message ?: "Playback failed"}")
            false
        }
    }

    fun finishStreamingSpeechSession(fallbackText: String? = null) {
        if (!isStreamingSessionActive) return
        streamingSessionStreamEnded = true

        if (!hasQueuedAnyStreamingChunk) {
            if (!fallbackText.isNullOrBlank()) {
                val sentences = splitIntoNaturalSentences(
                    GeminiPayloadCodec.stripEmojisForTts(GeminiPayloadCodec.sanitizeForSpeech(fallbackText))
                )
                if (sentences.isNotEmpty()) {
                    for (sentence in sentences) {
                        if (!enqueueStreamingSentence(sentence)) return
                    }
                    return
                }
            }
            val cb = currentCallbacks
            abandonAudioFocus()
            clearUtteranceTracking()
            cb?.onDone?.invoke()
            return
        }

        if (currentFinalUtteranceId == null) {
            val cb = currentCallbacks
            abandonAudioFocus()
            clearUtteranceTracking()
            cb?.onDone?.invoke()
        }
    }

    fun stop() {
        pendingInitSpeak = null
        clearUtteranceTracking()
        abandonAudioFocus()
        try {
            tts?.stop()
        } catch (_: Exception) {
        }
    }

    fun shutdown() {
        pendingInitSpeak = null
        clearUtteranceTracking()
        abandonAudioFocus()
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Exception) {
        }
        tts = null
        isInitialized = false
    }

    private fun clearUtteranceTracking() {
        mainHandler.removeCallbacks(utteranceTimeoutRunnable)
        currentCallbacks = null
        currentStartUtteranceId = null
        currentFinalUtteranceId = null
        hasStartedCurrentSpeech = false
        isStreamingSessionActive = false
        streamingSessionStreamEnded = false
        hasQueuedAnyStreamingChunk = false
    }

    private fun requestAudioFocus(): Boolean {
        val manager = audioManager ?: return true
        abandonAudioFocus()
        return try {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(ttsAudioAttributes)
                .setAcceptsDelayedFocusGain(false)
                .setOnAudioFocusChangeListener(focusChangeListener)
                .build()
            val granted = manager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            activeFocusRequest = if (granted) request else null
            granted
        } catch (_: Exception) {
            activeFocusRequest = null
            false
        }
    }

    private fun abandonAudioFocus() {
        val manager = audioManager ?: return
        activeFocusRequest?.let { req ->
            try {
                manager.abandonAudioFocusRequest(req)
            } catch (_: Exception) {
            }
            activeFocusRequest = null
        }
    }

    private fun applyLockedVoiceAndProsody(
        engine: TextToSpeech,
        preferredLocaleTag: String,
        settings: VoiceSettings,
        excludeVoiceIds: Set<String> = emptySet()
    ): VoiceLockResolution {
        val clampedSpeed = settings.speed.coerceIn(VoiceSettings.MIN_SPEED, VoiceSettings.MAX_SPEED)
        val clampedPitch = settings.pitch.coerceIn(VoiceSettings.MIN_PITCH, VoiceSettings.MAX_PITCH)
        try {
            engine.setSpeechRate(clampedSpeed)
            engine.setPitch(clampedPitch)
        } catch (_: Exception) {
        }

        val availableVoices: Set<Voice> = try {
            engine.voices.orEmpty()
        } catch (_: Exception) {
            emptySet()
        }
        if (availableVoices.isEmpty()) {
            try {
                engine.language = Locale.forLanguageTag(preferredLocaleTag)
            } catch (_: Exception) {
            }
            return VoiceLockResolution(
                resolvedVoiceId = settings.selectedVoiceId,
                autoLockedVoiceId = null,
                activeLabel = "System Voice ($preferredLocaleTag)",
                fallbackNotice = settings.selectedVoiceId?.let {
                    "Locked voice ($it) could not be listed by this engine; using engine default for $preferredLocaleTag."
                },
                languageSupported = false
            )
        }

        val candidates = availableVoices.map { voice ->
            VoiceCandidate(
                id = voice.name,
                localeTag = voice.locale.toLanguageTag(),
                isNetworkRequired = voice.isNetworkConnectionRequired,
                quality = voice.quality
            )
        }

        val resolution = resolveLockedVoiceSelection(
            candidates = candidates,
            preferredLocaleTag = preferredLocaleTag,
            selectedVoiceId = settings.selectedVoiceId,
            voiceLocked = settings.voiceLocked,
            autoVoiceFallback = settings.autoVoiceFallback,
            excludeVoiceIds = excludeVoiceIds
        )

        if (resolution.voiceUnavailable) {
            return resolution
        }

        val resolvedVoice = resolution.resolvedVoiceId?.let { id ->
            availableVoices.firstOrNull { it.name == id }
        }
        if (resolvedVoice != null) {
            val status = try {
                engine.setVoice(resolvedVoice)
            } catch (_: Exception) {
                TextToSpeech.ERROR
            }
            if (status == TextToSpeech.SUCCESS) {
                return resolution.copy(
                    activeLabel = formatVoiceLabel(resolvedVoice),
                    resolvedVoiceName = friendlyVoiceName(resolvedVoice.name, resolvedVoice.locale.toLanguageTag())
                )
            }
            if (settings.autoVoiceFallback) {
                val backup = selectFallbackFemaleVoice(
                    candidates = candidates,
                    preferredLocaleTag = preferredLocaleTag,
                    excludeVoiceIds = excludeVoiceIds + resolvedVoice.name
                )
                val backupVoice = backup?.let { b -> availableVoices.firstOrNull { it.name == b.id } }
                if (backupVoice != null && runCatching { engine.setVoice(backupVoice) }.getOrDefault(TextToSpeech.ERROR) == TextToSpeech.SUCCESS) {
                    return resolution.copy(
                        resolvedVoiceId = backupVoice.name,
                        activeLabel = formatVoiceLabel(backupVoice),
                        resolvedVoiceName = friendlyVoiceName(backupVoice.name, backupVoice.locale.toLanguageTag()),
                        fallbackNotice = "Temporary fallback voice active (${friendlyVoiceName(backupVoice.name, backupVoice.locale.toLanguageTag())}). Your preferred voice stays preserved."
                    )
                }
            }
            val voiceLabel = friendlyVoiceName(resolvedVoice.name, resolvedVoice.locale.toLanguageTag())
            return resolution.copy(
                resolvedVoiceId = if (settings.voiceLocked) null else resolution.resolvedVoiceId,
                voiceUnavailable = settings.voiceLocked,
                fallbackNotice = "Voice '$voiceLabel' failed to apply on this TTS engine (code $status). Voice Lock will release cleanly."
            )
        }

        try {
            engine.language = Locale.forLanguageTag(preferredLocaleTag)
        } catch (_: Exception) {
        }
        return resolution
    }

    private fun discoverAvailableEngines(engine: TextToSpeech): List<VoiceEngineOption> {
        val systemDefaultPkg = engine.defaultEngine.orEmpty()
        val installed = try {
            engine.engines.orEmpty().map { info ->
                VoiceEngineOption(
                    packageName = info.name,
                    label = info.label.ifBlank { info.name },
                    isSystemDefault = info.name == systemDefaultPkg
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
        return installed.sortedWith(
            compareByDescending<VoiceEngineOption> { it.packageName == "com.google.android.tts" }
                .thenByDescending { it.isSystemDefault }
                .thenBy { it.label.lowercase(Locale.ROOT) }
        )
    }

    private fun resolveActiveEngineLabel(
        engine: TextToSpeech,
        explicitPkg: String?,
        engines: List<VoiceEngineOption>
    ): String {
        val activePkg = explicitPkg ?: engine.defaultEngine
        val matched = engines.firstOrNull { it.packageName == activePkg }
        return when {
            matched != null && explicitPkg == null -> "${matched.label} (Default)"
            matched != null -> matched.label
            explicitPkg != null -> explicitPkg
            else -> "System Default TTS"
        }
    }

    private fun formatVoiceLabel(voice: Voice): String {
        val offlineTag = if (voice.isNetworkConnectionRequired) "Online" else "Offline"
        val quality = qualityLabelFor(voice.quality)
        return "${friendlyVoiceName(voice.name, voice.locale.toLanguageTag())} · $quality ($offlineTag)"
    }

    private fun discoverFemaleVoices(
        voices: Set<Voice>,
        preferredLocaleTag: String
    ): List<FemaleVoiceOption> {
        if (voices.isEmpty()) return emptyList()
        val preferredLang = preferredLocaleTag.substringBefore("-").lowercase(Locale.ROOT)

        val relevantVoices = voices.filter { v ->
            val lang = v.locale.toLanguageTag().substringBefore("-").lowercase(Locale.ROOT)
            lang == "hi" || lang == "en" || lang == preferredLang
        }.ifEmpty { voices.toList() }

        val nonMale = relevantVoices.filterNot { isLikelyMaleVoice(it.name) }
        val pool = nonMale.ifEmpty { relevantVoices }

        return pool
            .map { voice ->
                val localeTag = voice.locale.toLanguageTag()
                val isRecommended = isLikelyFemaleVoice(voice.name) && voice.quality >= Voice.QUALITY_HIGH
                FemaleVoiceOption(
                    id = voice.name,
                    displayName = friendlyVoiceName(voice.name, localeTag),
                    localeTag = localeTag,
                    qualityLabel = qualityLabelFor(voice.quality),
                    qualityScore = voice.quality,
                    isOffline = !voice.isNetworkConnectionRequired,
                    isRecommendedFemale = isRecommended
                )
            }
            .sortedWith(
                compareByDescending<FemaleVoiceOption> {
                    it.localeTag.equals(preferredLocaleTag, ignoreCase = true)
                }
                    .thenByDescending {
                        it.localeTag.substringBefore("-").equals(preferredLang, ignoreCase = true)
                    }
                    .thenByDescending { isLikelyFemaleVoice(it.id) }
                    .thenByDescending { it.qualityScore }
                    .thenByDescending { it.isOffline }
            )
    }

    private fun buildVoiceQualityNotice(
        engine: TextToSpeech,
        voices: List<FemaleVoiceOption>,
        preferredLocaleTag: String
    ): String? {
        val hasHighQualityLocaleVoice = voices.any { v ->
            v.localeTag.substringBefore("-").equals(
                preferredLocaleTag.substringBefore("-"),
                ignoreCase = true
            ) && v.qualityScore >= Voice.QUALITY_HIGH
        }
        if (hasHighQualityLocaleVoice) return null

        val activeEngine = currentEnginePackage ?: engine.defaultEngine ?: "device TTS"
        return "Current engine ($activeEngine) has no high-quality $preferredLocaleTag female voice installed. For a natural Indian female voice, select Google Speech Services or install en-IN / hi-IN voice data in Android TTS Settings."
    }

    companion object {
        private const val UTTERANCE_START_TIMEOUT_MS = 5_000L

        private val FEMALE_HINTS = listOf(
            "female", "woman", "sfg", "hia", "hie", "ena", "enc",
            "tpf", "iol", "iob", "samantha", "veena", "lekha", "kalpana", "heera", "kore", "zephyr"
        )

        private val MALE_HINTS = listOf(
            "male", "man", "hid", "hif", "enb", "end", "iol_m", "rishi", "daniel", "hemant"
        )

        private val MALE_HINT_REGEX = Regex(
            "(?:^|[-_])(?:${MALE_HINTS.joinToString("|")})(?:$|[-_])"
        )

        fun doesVoiceSupportLocale(voiceLocaleTag: String, requestedLocaleTag: String): Boolean {
            val vClean = voiceLocaleTag.trim().lowercase(Locale.ROOT)
            val rClean = requestedLocaleTag.trim().lowercase(Locale.ROOT)
            if (vClean.isEmpty() || rClean.isEmpty()) return true
            if (vClean == rClean) return true
            val vBase = vClean.substringBefore("-")
            val rBase = rClean.substringBefore("-")
            return vBase == rBase
        }

        fun selectFallbackFemaleVoice(
            candidates: List<VoiceCandidate>,
            preferredLocaleTag: String,
            excludeVoiceIds: Set<String>
        ): VoiceCandidate? {
            val remaining = candidates.filterNot { excludeVoiceIds.contains(it.id) }
            if (remaining.isEmpty()) return null
            val zephyrFailed = excludeVoiceIds.any { it.contains("zephyr", ignoreCase = true) }
            if (zephyrFailed) {
                remaining.firstOrNull { it.id.contains("kore", ignoreCase = true) }?.let { return it }
            }
            return selectBestFemaleVoice(remaining, preferredLocaleTag)
        }

        fun resolveLockedVoiceSelection(
            candidates: List<VoiceCandidate>,
            preferredLocaleTag: String,
            selectedVoiceId: String?,
            voiceLocked: Boolean,
            autoVoiceFallback: Boolean = true,
            excludeVoiceIds: Set<String> = emptySet()
        ): VoiceLockResolution {
            if (candidates.isEmpty()) {
                return VoiceLockResolution(
                    resolvedVoiceId = selectedVoiceId,
                    autoLockedVoiceId = null,
                    activeLabel = "System Voice ($preferredLocaleTag)",
                    fallbackNotice = selectedVoiceId?.let {
                        "Voice ($it) could not be listed because the TTS engine reported no voices."
                    },
                    languageSupported = false,
                    voiceUnavailable = voiceLocked && !autoVoiceFallback && !selectedVoiceId.isNullOrBlank()
                )
            }

            if (autoVoiceFallback && excludeVoiceIds.isNotEmpty()) {
                val backup = selectFallbackFemaleVoice(candidates, preferredLocaleTag, excludeVoiceIds)
                if (backup != null) {
                    val label = friendlyVoiceName(backup.id, backup.localeTag)
                    return VoiceLockResolution(
                        resolvedVoiceId = backup.id,
                        autoLockedVoiceId = null,
                        activeLabel = "$label (${backup.localeTag})",
                        fallbackNotice = "Temporary fallback voice active ($label). Your preferred voice stays preserved.",
                        languageSupported = doesVoiceSupportLocale(backup.localeTag, preferredLocaleTag),
                        resolvedVoiceName = label
                    )
                }
            }

            if (!selectedVoiceId.isNullOrBlank()) {
                val locked = candidates.firstOrNull { it.id == selectedVoiceId }
                if (locked != null) {
                    val supportsLang = doesVoiceSupportLocale(locked.localeTag, preferredLocaleTag)
                    val friendly = friendlyVoiceName(locked.id, locked.localeTag)
                    val activeVoiceDesc = if (voiceLocked) "locked female voice" else "preferred female voice"
                    val notice = if (supportsLang) {
                        null
                    } else {
                        "Selected voice ($friendly) is configured for ${locked.localeTag} and may not natively support $preferredLocaleTag. Keeping your $activeVoiceDesc active."
                    }
                    return VoiceLockResolution(
                        resolvedVoiceId = locked.id,
                        autoLockedVoiceId = null,
                        activeLabel = "$friendly (${locked.localeTag})",
                        fallbackNotice = notice,
                        languageSupported = supportsLang,
                        voiceUnavailable = false,
                        resolvedVoiceName = friendly
                    )
                }

                // Selected voice ID is missing on the active TTS engine.
                if (voiceLocked && !autoVoiceFallback) {
                    return VoiceLockResolution(
                        resolvedVoiceId = null,
                        autoLockedVoiceId = null,
                        activeLabel = "Unavailable ($selectedVoiceId)",
                        fallbackNotice = "Voice '$selectedVoiceId' is unavailable and Auto Voice Fallback is OFF. Use Emergency Unlock or switch voice.",
                        languageSupported = false,
                        voiceUnavailable = true
                    )
                }

                val bestFallback = selectFallbackFemaleVoice(candidates, preferredLocaleTag, setOf(selectedVoiceId))
                    ?: selectBestFemaleVoice(candidates, preferredLocaleTag)
                val fallbackLabel = bestFallback?.let { friendlyVoiceName(it.id, it.localeTag) } ?: "System Voice"
                return VoiceLockResolution(
                    resolvedVoiceId = bestFallback?.id,
                    autoLockedVoiceId = null,
                    activeLabel = fallbackLabel,
                    fallbackNotice = "Saved voice '$selectedVoiceId' is unavailable on active engine. Using fallback '$fallbackLabel' — preferred voice stays preserved.",
                    languageSupported = bestFallback?.let { doesVoiceSupportLocale(it.localeTag, preferredLocaleTag) } ?: false,
                    resolvedVoiceName = fallbackLabel
                )
            }

            // First launch or after selecting a new engine before picking a voice: pick once and lock if Voice Lock is ON.
            val best = selectBestFemaleVoice(candidates, preferredLocaleTag)
            val bestLabel = best?.let { friendlyVoiceName(it.id, it.localeTag) } ?: "System Voice ($preferredLocaleTag)"
            return VoiceLockResolution(
                resolvedVoiceId = best?.id,
                autoLockedVoiceId = if (voiceLocked) best?.id else null,
                activeLabel = bestLabel,
                fallbackNotice = null,
                languageSupported = best?.let { doesVoiceSupportLocale(it.localeTag, preferredLocaleTag) } ?: true,
                resolvedVoiceName = bestLabel
            )
        }

        fun isLikelyFemaleVoice(voiceId: String): Boolean {
            val lower = voiceId.lowercase(Locale.ROOT)
            return FEMALE_HINTS.any { lower.contains(it) } && !isLikelyMaleVoice(lower)
        }

        fun isLikelyMaleVoice(voiceId: String): Boolean {
            val lower = voiceId.lowercase(Locale.ROOT)
            return MALE_HINT_REGEX.containsMatchIn(lower) ||
                (lower.contains("male") && !lower.contains("female"))
        }

        fun qualityLabelFor(quality: Int): String {
            return when {
                quality >= Voice.QUALITY_VERY_HIGH -> "Studio"
                quality >= Voice.QUALITY_HIGH -> "Natural"
                quality >= Voice.QUALITY_NORMAL -> "Standard"
                else -> "Basic"
            }
        }

        fun friendlyVoiceName(rawId: String, localeTag: String): String {
            val lower = rawId.lowercase(Locale.ROOT)
            val regionLabel = when {
                localeTag.equals("hi-IN", ignoreCase = true) -> "Hindi (India)"
                localeTag.equals("en-IN", ignoreCase = true) -> "English (India)"
                localeTag.startsWith("en", ignoreCase = true) -> "English ($localeTag)"
                else -> localeTag
            }
            val voiceFlavor = when {
                lower.contains("hia") -> "Aria Soft"
                lower.contains("hie") -> "Meera Warm"
                lower.contains("ena") -> "Ananya Soft"
                lower.contains("enc") -> "Diya Warm"
                lower.contains("sfg") -> "Serena Soft"
                lower.contains("tpf") -> "Tara Clear"
                isLikelyFemaleVoice(lower) -> "Female"
                else -> "Voice"
            }
            val shortCode = rawId.substringBefore("-local").substringBefore("-network").takeLast(6)
            return "$voiceFlavor · $regionLabel ($shortCode)"
        }

        fun applyExpressiveTone(base: VoiceSettings, expression: AnimeExpression): VoiceSettings {
            val (speedMult, pitchMult) = when (expression) {
                AnimeExpression.CELEBRATING -> 1.04f to 1.05f
                AnimeExpression.HAPPY, AnimeExpression.PLAYFUL -> 1.02f to 1.03f
                AnimeExpression.CARING -> 0.94f to 0.98f
                AnimeExpression.NEUTRAL -> 1.0f to 1.0f
            }
            return base.copy(
                speed = (base.speed * speedMult).coerceIn(VoiceSettings.MIN_SPEED, VoiceSettings.MAX_SPEED),
                pitch = (base.pitch * pitchMult).coerceIn(VoiceSettings.MIN_PITCH, VoiceSettings.MAX_PITCH)
            )
        }

        private val SENTENCE_SPLIT_REGEX = Regex("(?<=[.!?।])\\s+")

        fun splitIntoNaturalSentences(text: String): List<String> {
            return text
                .split(SENTENCE_SPLIT_REGEX)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        }

        fun selectBestFemaleVoice(
            voices: List<VoiceCandidate>,
            preferredLocaleTag: String
        ): VoiceCandidate? {
            if (voices.isEmpty()) return null
            val preferredLang = preferredLocaleTag.substringBefore("-").lowercase(Locale.ROOT)

            return voices.maxByOrNull { candidate ->
                val lowerId = candidate.id.lowercase(Locale.ROOT)
                val lowerLocale = candidate.localeTag.lowercase(Locale.ROOT)
                val candidateLang = lowerLocale.substringBefore("-")

                var score = 0
                if (lowerLocale == preferredLocaleTag.lowercase(Locale.ROOT)) {
                    score += 100
                } else if (candidateLang == preferredLang) {
                    score += 65
                } else if (candidateLang == "en") {
                    score += 20
                }

                if (FEMALE_HINTS.any { lowerId.contains(it) }) {
                    score += 80
                }
                if (isLikelyMaleVoice(lowerId)) {
                    score -= 120
                }

                if (!candidate.isNetworkRequired) {
                    score += 25
                }

                score += (candidate.quality / 100)
                score
            }
        }
    }
}
