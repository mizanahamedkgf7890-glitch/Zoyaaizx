package com.zoya.ai.voice

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import com.zoya.ai.data.WakeGreetingMatcher
import com.zoya.ai.data.WakeWordCommandMatch

data class WakeEngineCapabilities(
    val isAvailable: Boolean,
    val usesOnDeviceRecognizerApi: Boolean,
    val engineLabel: String
)

/**
 * Dedicated lightweight offline wake-word detection engine.
 * - Uses Android 12+ on-device SpeechRecognizer when available, or offline-preferred SpeechRecognizer.
 * - Never streams continuous audio to Gemini or cloud LLM endpoints.
 * - Releases the microphone immediately when a wake phrase or pause signal occurs.
 */
class OfflineWakeWordEngine(context: Context) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private var recognizer: SpeechRecognizer? = null
    private var recognizerUsesOnDeviceApi = false
    private var forceStandardOfflineFallback = false
    private var preferOfflineExtra = true
    private var isRunning = false
    private var isPaused = false
    private var isBurstListening = false
    private var isRestartScheduled = false
    private var lastTriggerMs = 0L
    private var consecutiveBusyCount = 0
    private var latestPartial = ""

    private var activeLanguageLocale: String = "en-IN"
    private var onWakeCallback: ((WakeWordCommandMatch) -> Unit)? = null
    private var onStopCallback: ((String) -> Unit)? = null
    private var onStateChanged: ((String) -> Unit)? = null
    private var onFatalRestriction: ((String) -> Unit)? = null

    private val restartRunnable = Runnable {
        isRestartScheduled = false
        if (isRunning && !isPaused) {
            startBurst()
        }
    }

    private fun runOnMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            mainHandler.post(action)
        }
    }

    fun inspectCapabilities(): WakeEngineCapabilities {
        val onDeviceApi = !forceStandardOfflineFallback && if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)
            } catch (_: Exception) {
                false
            }
        } else {
            false
        }
        val standardAvailable = SpeechRecognizer.isRecognitionAvailable(appContext)
        val label = when {
            onDeviceApi -> "On-Device Neural Engine (API ${Build.VERSION.SDK_INT})"
            standardAvailable && preferOfflineExtra -> "Offline SpeechRecognizer (EXTRA_PREFER_OFFLINE)"
            standardAvailable -> "Android SpeechRecognizer (Fallback)"
            else -> "Unavailable on device"
        }
        return WakeEngineCapabilities(
            isAvailable = onDeviceApi || standardAvailable,
            usesOnDeviceRecognizerApi = onDeviceApi,
            engineLabel = label
        )
    }

    fun start(
        languageLocale: String,
        onWakeDetected: (WakeWordCommandMatch) -> Unit,
        onStopDetected: (String) -> Unit,
        onStatusChanged: (String) -> Unit,
        onRestricted: (String) -> Unit
    ) {
        runOnMain {
            activeLanguageLocale = languageLocale
            onWakeCallback = onWakeDetected
            onStopCallback = onStopDetected
            onStateChanged = onStatusChanged
            onFatalRestriction = onRestricted

            // Tear down any previous session cleanly so duplicate starts never overlap.
            mainHandler.removeCallbacks(restartRunnable)
            isRestartScheduled = false
            isBurstListening = false
            latestPartial = ""
            destroyRecognizer()

            forceStandardOfflineFallback = false
            preferOfflineExtra = true

            val caps = inspectCapabilities()
            if (!caps.isAvailable) {
                isRunning = false
                onRestricted("Device speech recognizer is unavailable.")
                return@runOnMain
            }

            isRunning = true
            isPaused = false
            consecutiveBusyCount = 0
            Log.i(TAG, "WAKE_WORD_ENGINE_INITIALIZED: mode=${caps.engineLabel}, locale=$activeLanguageLocale")
            onStatusChanged("Listening (${caps.engineLabel})")
            scheduleBurst(40L)
        }
    }

    fun pause() {
        runOnMain {
            if (!isPaused || recognizer != null || isBurstListening || isRestartScheduled) {
                isPaused = true
                isBurstListening = false
                latestPartial = ""
                mainHandler.removeCallbacks(restartRunnable)
                isRestartScheduled = false
                destroyRecognizer()
            }
        }
    }

    fun resume(languageLocale: String) {
        runOnMain {
            val localeChanged = activeLanguageLocale != languageLocale
            activeLanguageLocale = languageLocale
            if (isRunning && (isPaused || localeChanged)) {
                isPaused = false
                isBurstListening = false
                latestPartial = ""
                consecutiveBusyCount = 0
                mainHandler.removeCallbacks(restartRunnable)
                isRestartScheduled = false
                if (localeChanged) {
                    destroyRecognizer()
                }
                val caps = inspectCapabilities()
                Log.i(TAG, "WAKE_WORD_RESUMED: locale=$activeLanguageLocale, mode=${caps.engineLabel}")
                onStateChanged?.invoke("Listening (${caps.engineLabel})")
                scheduleBurst(180L)
            }
        }
    }

    fun stop() {
        runOnMain {
            isRunning = false
            isPaused = false
            isBurstListening = false
            latestPartial = ""
            forceStandardOfflineFallback = false
            preferOfflineExtra = true
            mainHandler.removeCallbacks(restartRunnable)
            isRestartScheduled = false
            destroyRecognizer()
        }
    }

    private fun scheduleBurst(delayMs: Long) {
        if (!isRunning || isPaused || isRestartScheduled || isBurstListening) return
        isRestartScheduled = true
        mainHandler.postDelayed(restartRunnable, delayMs)
    }

    private fun createOfflineRecognizer(): Pair<SpeechRecognizer, Boolean>? {
        if (!forceStandardOfflineFallback && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                if (SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)) {
                    return SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext) to true
                }
            } catch (_: Exception) {
            }
        }
        return try {
            if (SpeechRecognizer.isRecognitionAvailable(appContext)) {
                SpeechRecognizer.createSpeechRecognizer(appContext) to false
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun ensureRecognizer(): Pair<SpeechRecognizer, Boolean>? {
        val existing = recognizer
        if (existing != null) {
            return existing to recognizerUsesOnDeviceApi
        }
        val created = createOfflineRecognizer() ?: return null
        val (instance, isOnDeviceApi) = created
        recognizer = instance
        recognizerUsesOnDeviceApi = isOnDeviceApi
        attachRecognitionListener(instance)
        return created
    }

    private fun handleRecognizedTranscript(transcript: String, isPartial: Boolean): Boolean {
        val clean = transcript.trim()
        if (clean.isEmpty()) return false

        val stopPhrase = WakeGreetingMatcher.matchStopCommand(clean)
        if (stopPhrase != null) {
            emitStop(stopPhrase)
            return true
        }

        val wake = WakeGreetingMatcher.matchWakeOrCommand(clean, enabled = true)
        if (wake != null && (!isPartial || wake.inlineCommand == null)) {
            emitWake(wake)
            return true
        }
        return false
    }

    private fun attachRecognitionListener(instance: SpeechRecognizer) {
        instance.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit

            override fun onPartialResults(partialResults: Bundle?) {
                if (!isRunning || isPaused) return
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                if (partial.isEmpty()) return
                latestPartial = partial
                handleRecognizedTranscript(partial, isPartial = true)
            }

            override fun onResults(results: Bundle?) {
                isBurstListening = false
                consecutiveBusyCount = 0
                if (!isRunning || isPaused) return

                val transcript = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                    .ifEmpty { latestPartial }
                latestPartial = ""

                if (handleRecognizedTranscript(transcript, isPartial = false)) {
                    return
                }
                scheduleBurst(IDLE_RELISTEN_DELAY_MS)
            }

            override fun onError(error: Int) {
                isBurstListening = false
                if (!isRunning || isPaused) return

                if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                    val pendingPartial = latestPartial
                    latestPartial = ""
                    if (pendingPartial.isNotEmpty() && handleRecognizedTranscript(pendingPartial, isPartial = false)) {
                        return
                    }
                    consecutiveBusyCount = 0
                    scheduleBurst(IDLE_RELISTEN_DELAY_MS)
                    return
                }

                latestPartial = ""

                if (shouldFallbackToStandardOffline(error, recognizerUsesOnDeviceApi) &&
                    SpeechRecognizer.isRecognitionAvailable(appContext)
                ) {
                    forceStandardOfflineFallback = true
                    destroyRecognizer()
                    onStateChanged?.invoke("Switched to Offline SpeechRecognizer")
                    scheduleBurst(240L)
                    return
                }

                if (shouldDisablePreferOfflineExtra(error, recognizerUsesOnDeviceApi, preferOfflineExtra)) {
                    preferOfflineExtra = false
                    destroyRecognizer()
                    onStateChanged?.invoke("Listening via Android SpeechRecognizer")
                    scheduleBurst(320L)
                    return
                }

                when (error) {
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                        isRunning = false
                        destroyRecognizer()
                        onFatalRestriction?.invoke("Microphone permission revoked or denied by Android.")
                    }
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                    SpeechRecognizer.ERROR_AUDIO -> {
                        consecutiveBusyCount++
                        destroyRecognizer()
                        val backoff = calculateErrorBackoffMs(consecutiveBusyCount)
                        if (error == SpeechRecognizer.ERROR_AUDIO && consecutiveBusyCount >= 3) {
                            onStateChanged?.invoke("Mic standby · Retrying (check battery saver if screen off)")
                        } else if (consecutiveBusyCount >= 5) {
                            onStateChanged?.invoke("Mic busy in another app · Retrying safely")
                        }
                        scheduleBurst(backoff)
                    }
                    SpeechRecognizer.ERROR_CLIENT -> {
                        destroyRecognizer()
                        scheduleBurst(550L)
                    }
                    else -> {
                        destroyRecognizer()
                        scheduleBurst(1100L)
                    }
                }
            }
        })
    }

    private fun startBurst() {
        if (!isRunning || isPaused || isBurstListening) return

        val ready = ensureRecognizer()
        if (ready == null) {
            isRunning = false
            onFatalRestriction?.invoke("SpeechRecognizer service could not be created.")
            return
        }
        val (instance, isOnDeviceApi) = ready

        latestPartial = ""
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, activeLanguageLocale)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, preferOfflineExtra)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1000L)
            if (isOnDeviceApi && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                putExtra(RecognizerIntent.EXTRA_HIDE_PARTIAL_TRAILING_PUNCTUATION, true)
            }
        }

        try {
            isBurstListening = true
            instance.startListening(intent)
            Log.i(TAG, "WAKE_WORD_LISTENING: locale=$activeLanguageLocale, onDevice=$isOnDeviceApi")
        } catch (ex: SecurityException) {
            isBurstListening = false
            isRunning = false
            destroyRecognizer()
            onFatalRestriction?.invoke("Android blocked background microphone start: ${ex.message ?: "Restricted"}")
        } catch (_: Exception) {
            isBurstListening = false
            destroyRecognizer()
            scheduleBurst(1400L)
        }
    }

    private fun emitWake(match: WakeWordCommandMatch) {
        val now = System.currentTimeMillis()
        if (now - lastTriggerMs < 2000L) return
        lastTriggerMs = now
        Log.i(TAG, "WAKE_WORD_DETECTED: phrase=${match.triggerPhrase}, inlineCommand=${match.inlineCommand != null}")
        pause()
        onWakeCallback?.invoke(match)
    }

    private fun emitStop(phrase: String) {
        val now = System.currentTimeMillis()
        if (now - lastTriggerMs < 1500L) return
        lastTriggerMs = now
        pause()
        onStopCallback?.invoke(phrase)
    }

    private fun destroyRecognizer() {
        isBurstListening = false
        try {
            recognizer?.cancel()
            recognizer?.destroy()
        } catch (_: Exception) {
        } finally {
            recognizer = null
            recognizerUsesOnDeviceApi = false
        }
    }

    companion object {
        private const val TAG = "ZoyaWakeEngine"
        const val IDLE_RELISTEN_DELAY_MS = 220L
        private const val ERROR_SERVER_DISCONNECTED_CODE = 11
        private const val ERROR_LANGUAGE_NOT_SUPPORTED_CODE = 12
        private const val ERROR_LANGUAGE_UNAVAILABLE_CODE = 13
        private const val ERROR_CANNOT_CHECK_SUPPORT_CODE = 14

        fun shouldFallbackToStandardOffline(errorCode: Int, usingOnDeviceApi: Boolean): Boolean {
            if (!usingOnDeviceApi) return false
            return errorCode == SpeechRecognizer.ERROR_SERVER ||
                errorCode == SpeechRecognizer.ERROR_NETWORK ||
                errorCode == ERROR_SERVER_DISCONNECTED_CODE ||
                errorCode == ERROR_LANGUAGE_NOT_SUPPORTED_CODE ||
                errorCode == ERROR_LANGUAGE_UNAVAILABLE_CODE ||
                errorCode == ERROR_CANNOT_CHECK_SUPPORT_CODE
        }

        fun shouldDisablePreferOfflineExtra(
            errorCode: Int,
            usingOnDeviceApi: Boolean,
            preferOfflineExtra: Boolean
        ): Boolean {
            if (usingOnDeviceApi || !preferOfflineExtra) return false
            return errorCode == SpeechRecognizer.ERROR_NETWORK ||
                errorCode == SpeechRecognizer.ERROR_NETWORK_TIMEOUT ||
                errorCode == SpeechRecognizer.ERROR_SERVER ||
                errorCode == ERROR_SERVER_DISCONNECTED_CODE ||
                errorCode == ERROR_LANGUAGE_NOT_SUPPORTED_CODE ||
                errorCode == ERROR_LANGUAGE_UNAVAILABLE_CODE ||
                errorCode == ERROR_CANNOT_CHECK_SUPPORT_CODE
        }

        fun calculateErrorBackoffMs(consecutiveFailures: Int): Long {
            val safeCount = consecutiveFailures.coerceAtLeast(1)
            return when (safeCount) {
                1 -> 900L
                2 -> 1800L
                3 -> 3200L
                else -> 5000L
            }
        }
    }
}
