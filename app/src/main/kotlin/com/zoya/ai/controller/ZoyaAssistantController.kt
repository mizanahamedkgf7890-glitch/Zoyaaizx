package com.zoya.ai.controller

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.zoya.ai.MainActivity
import com.zoya.ai.data.AndroidActionManager
import com.zoya.ai.data.ApiKeySecurityUtils
import com.zoya.ai.data.ApiRuntimeCredentials
import com.zoya.ai.data.AppLauncher
import com.zoya.ai.data.CodingWorkspaceManager
import com.zoya.ai.data.CompanionActionRouter
import com.zoya.ai.data.CompanionCommandOutcome
import com.zoya.ai.data.CompanionMemoryStore
import com.zoya.ai.data.ContactCallManager
import com.zoya.ai.data.DailyCareScheduler
import com.zoya.ai.data.DailyCareStore
import com.zoya.ai.data.EntertainmentEngine
import com.zoya.ai.data.GeminiPayloadCodec
import com.zoya.ai.data.GeminiRateLimitException
import com.zoya.ai.data.GeminiToolCall
import com.zoya.ai.data.GeminiVoiceClient
import com.zoya.ai.data.MediaControlAction
import com.zoya.ai.data.ParsedVoiceCommand
import com.zoya.ai.data.SecureApiKeyStore
import com.zoya.ai.data.WakeGreetingMatcher
import com.zoya.ai.data.WakeWordCommandMatch
import com.zoya.ai.data.WorkspaceWriteOutcome
import com.zoya.ai.model.ActiveHomeDestination
import com.zoya.ai.model.AiProvider
import com.zoya.ai.model.AnimeExpression
import com.zoya.ai.model.ApiConnectionStatus
import com.zoya.ai.model.ApiSettingsUiState
import com.zoya.ai.model.CareReminderType
import com.zoya.ai.model.CodingLanguageOption
import com.zoya.ai.model.CompanionActionInfo
import com.zoya.ai.model.ContactCandidate
import com.zoya.ai.model.ConversationTurn
import com.zoya.ai.model.DailyCareState
import com.zoya.ai.model.EntertainmentMode
import com.zoya.ai.model.HandsFreeListeningPhase
import com.zoya.ai.model.OverlayAndSystemState
import com.zoya.ai.model.PendingCallConfirmation
import com.zoya.ai.model.PendingReminderConfirmation
import com.zoya.ai.model.PendingVoiceChange
import com.zoya.ai.model.StandbyMode
import com.zoya.ai.model.VoiceGameType
import com.zoya.ai.model.VoiceSettings
import com.zoya.ai.model.ZoyaDebugTelemetry
import com.zoya.ai.model.ZoyaLanguage
import com.zoya.ai.model.ZoyaState
import com.zoya.ai.model.ZoyaUiState
import com.zoya.ai.service.FloatingZoyaService
import com.zoya.ai.service.WakeWordForegroundService
import com.zoya.ai.service.ZoyaAccessibilityService
import com.zoya.ai.voice.OfflineWakeWordEngine
import com.zoya.ai.voice.SpeechRecognitionManager
import com.zoya.ai.voice.ZoyaVoiceManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Shared application-scoped coordinator synchronizing state across MainActivity,
 * FloatingZoyaService, and WakeWordForegroundService without duplicating STT/TTS/Gemini engines.
 */
class ZoyaAssistantController private constructor(
    private val app: Application
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs = app.getSharedPreferences("zoya_voice_prefs", Context.MODE_PRIVATE)
    private val secureApiStore = SecureApiKeyStore(app)
    private val companionMemoryStore = CompanionMemoryStore(app)
    private val dailyCareStore = DailyCareStore(app)
    private val geminiClient = GeminiVoiceClient()
    private val speechRecognizer = SpeechRecognitionManager(app)
    private val offlineWakeProbe = OfflineWakeWordEngine(app)
    private val workspaceRoot = CodingWorkspaceManager.getWorkspaceRoot(app)

    private val voiceManager = ZoyaVoiceManager.getInstance(app)
    private val _uiState = MutableStateFlow(loadInitialUiState())
    val uiState: StateFlow<ZoyaUiState> = _uiState.asStateFlow()

    private val conversationHistory = mutableListOf<ConversationTurn>()
    private var speechEnvelopeJob: Job? = null
    private var activeGeminiJob: Job? = null
    private var wakeActivationJob: Job? = null
    private var continuousInactivityJob: Job? = null
    private var rateLimitCooldownJob: Job? = null
    private var pendingCooldownRetry: (() -> Unit)? = null
    private var continuousTurnsCount = 0
    private var continuousSilenceRetries = 0
    private var continuousBusyRetries = 0
    private var lastWakeServiceStartAttemptMs = 0L
    private var lastWakeTriggerAtMs = 0L
    private var lastWakePhraseNorm = ""
    private var lastTranscriptNorm = ""
    private var lastTranscriptAtMs = 0L
    private var lastCompanionGreetingText = ""
    private var companionGreetingRotationIndex = 0
    private var lastActiveInitiationAtMs = 0L
    private var lastActiveInitiationLine = ""

    @Volatile
    private var activePipelineStartedElapsedMs = 0L

    @Volatile
    private var speechBoundaryBoost = 0f

    private fun cancelActiveGeminiRequest() {
        activeGeminiJob?.cancel()
        activeGeminiJob = null
    }

    private fun cancelWakeActivation() {
        wakeActivationJob?.cancel()
        wakeActivationJob = null
    }

    private fun cancelContinuousInactivityWatchdog() {
        continuousInactivityJob?.cancel()
        continuousInactivityJob = null
    }

    init {
        voiceManager.attachListeners(
            onStateUpdated = { syncedSettings, snapshot ->
                _uiState.update { current ->
                    current.copy(
                        voiceSettings = syncedSettings,
                        activeVoiceLabel = snapshot.activeLabel,
                        activeVoiceEngineLabel = snapshot.activeEngineLabel,
                        availableVoices = snapshot.voices,
                        availableVoiceEngines = snapshot.engines,
                        voiceQualityNotice = snapshot.qualityNotice,
                        voiceFallbackNotice = snapshot.fallbackNotice,
                        debug = current.debug.copy(
                            ttsStatus = if (snapshot.ready) {
                                "Ready (${snapshot.activeLabel})"
                            } else {
                                "Error: ${snapshot.activeLabel}"
                            }
                        )
                    )
                }
            },
            onAudioFocusInterrupted = {
                _uiState.update { current ->
                    current.copy(
                        state = if (current.state == ZoyaState.SPEAKING) ZoyaState.IDLE else current.state,
                        isTestingVoice = false,
                        audioLevel = 0f,
                        statusDetail = "Voice paused by another audio source · Say \"Hey Zoya\"",
                        debug = current.debug.copy(playbackStatus = "Interrupted (Audio Focus Lost)")
                    )
                }
            }
        )
        voiceManager.refreshInventory()
        refreshSystemStatuses()
        scope.launch {
            refreshWorkspaceFilesAndOpenStarter()
        }
        refreshInstalledApps()
    }

    private fun loadInitialUiState(): ZoyaUiState {
        val savedLanguage = voiceManager.getCurrentLanguage()
        val savedVoiceSettings = voiceManager.getCurrentSettings()
        val savedStandbyName = prefs.getString("standby_mode", StandbyMode.WAKE_STANDBY.name)
        val savedStandby = StandbyMode.entries.firstOrNull { it.name == savedStandbyName }
            ?: StandbyMode.WAKE_STANDBY
        val wakeDisabled = prefs.getBoolean("wake_word_user_disabled", false)

        val apiConfig = secureApiStore.loadConfiguration()
        val companionMem = companionMemoryStore.load()
        val careReminders = dailyCareStore.loadReminders()
        val wakeCaps = offlineWakeProbe.inspectCapabilities()

        val bossName = companionMem.userName.trim().ifBlank { "Rehan Boss" }
        val (initialGreeting, initialExpr) = buildActiveCheckInPrompt(
            bossName = bossName,
            hourOfDay = Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
            hadPriorConversation = false,
            lastInitiated = ""
        )
        lastActiveInitiationLine = initialGreeting
        lastActiveInitiationAtMs = System.currentTimeMillis()
        conversationHistory.add(ConversationTurn("model", initialGreeting))

        return ZoyaUiState(
            language = savedLanguage,
            expression = initialExpr,
            assistantReply = initialGreeting,
            hasPlayableReply = true,
            statusDetail = if (wakeDisabled) "Standby · Wake word paused" else "Standby · Say \"Hey Zoya\"",
            voiceSettings = savedVoiceSettings,
            companionMemory = companionMem,
            apiSettings = ApiSettingsUiState(
                config = apiConfig,
                customEndpointInput = apiConfig.customEndpointUrl
            ),
            system = OverlayAndSystemState(
                mediaVolumePercent = AndroidActionManager.getMediaVolumePercent(app),
                standbyMode = savedStandby,
                wakeWordUserDisabled = wakeDisabled,
                wakeEngineModeLabel = wakeCaps.engineLabel
            ),
            dailyCare = DailyCareState(reminders = careReminders)
        )
    }

    private fun resolveListeningPhase(state: ZoyaUiState): HandsFreeListeningPhase {
        return when {
            state.state == ZoyaState.THINKING -> HandsFreeListeningPhase.THINKING
            state.state == ZoyaState.SPEAKING -> HandsFreeListeningPhase.SPEAKING
            state.state == ZoyaState.LISTENING -> HandsFreeListeningPhase.LISTENING_TO_COMMAND
            state.isWakeGreeting -> HandsFreeListeningPhase.WAKE_DETECTED
            state.system.isWakeServiceRunning -> HandsFreeListeningPhase.LISTENING_FOR_WAKE
            else -> HandsFreeListeningPhase.STANDBY
        }
    }

    fun refreshSystemStatuses() {
        val hasMic = ContextCompat.checkSelfPermission(
            app,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        val hasContacts = ContactCallManager.hasContactsPermission(app)
        val hasCallPhone = ContactCallManager.hasCallPhonePermission(app)
        val hasNotifications = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                app,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val hasOverlay = Settings.canDrawOverlays(app)
        val pm = app.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val ignoringBattery = pm?.isIgnoringBatteryOptimizations(app.packageName) ?: false
        val accessibilityEnabled = ZoyaAccessibilityService.instance != null
        val volume = AndroidActionManager.getMediaVolumePercent(app)
        val wakeCaps = offlineWakeProbe.inspectCapabilities()
        val wasWakeRunningWithoutMic = !hasMic && _uiState.value.system.isWakeServiceRunning
        if (wasWakeRunningWithoutMic) {
            cancelWakeActivation()
            cancelContinuousInactivityWatchdog()
            speechRecognizer.cancel()
            stopWakeWordServiceExplicitly("Microphone permission revoked")
        }

        _uiState.update { current ->
            val currentRestriction = current.system.wakeRestrictionNotice
            val nextRestriction = when {
                wasWakeRunningWithoutMic ->
                    "Microphone permission was revoked. Grant mic access to resume \"Hello Zoya\" / \"Hey Zoya\" listening."
                hasMic && currentRestriction?.contains("permission", ignoreCase = true) == true -> null
                else -> currentRestriction
            }
            val updated = current.copy(
                debug = current.debug.copy(
                    micStatus = if (hasMic) "Permission Granted" else "Permission Required"
                ),
                system = current.system.copy(
                    hasMicPermission = hasMic,
                    hasOverlayPermission = hasOverlay,
                    hasContactsPermission = hasContacts,
                    hasCallPhonePermission = hasCallPhone,
                    hasNotificationPermission = hasNotifications,
                    isBatteryOptimizationIgnored = ignoringBattery,
                    isAccessibilityServiceEnabled = accessibilityEnabled,
                    mediaVolumePercent = volume,
                    wakeEngineModeLabel = wakeCaps.engineLabel,
                    isWakeServiceRunning = if (!hasMic) false else current.system.isWakeServiceRunning,
                    isContinuousConversation = if (!hasMic) false else current.system.isContinuousConversation,
                    wakeRestrictionNotice = nextRestriction
                )
            )
            updated.copy(
                system = updated.system.copy(handsFreePhase = resolveListeningPhase(updated))
            )
        }
    }

    fun syncPermissionStatus(hasAudioPermission: Boolean) {
        refreshSystemStatuses()
        _uiState.update { current ->
            current.copy(
                debug = current.debug.copy(
                    micStatus = if (hasAudioPermission) "Permission Granted" else "Permission Required"
                )
            )
        }
        if (hasAudioPermission) {
            ensureHandsFreeWakeStartedIfPermitted()
        }
    }

    fun onAppForegroundResumed() {
        refreshSystemStatuses()
        voiceManager.onForegroundResume()
        ensureHandsFreeWakeStartedIfPermitted()
        maybeInitiateActiveConversation()
    }

    fun maybeInitiateActiveConversation(
        nowMillis: Long = System.currentTimeMillis(),
        hourOfDay: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    ) {
        val current = _uiState.value
        if (current.state != ZoyaState.IDLE ||
            current.isTestingVoice ||
            current.rateLimitCooldownSec > 0
        ) {
            return
        }
        if (nowMillis - lastActiveInitiationAtMs < ACTIVE_CHECKIN_COOLDOWN_MS) {
            return
        }
        val bossName = current.companionMemory.userName.trim().ifBlank { "Rehan Boss" }
        val (greeting, expr) = buildActiveCheckInPrompt(
            bossName = bossName,
            hourOfDay = hourOfDay,
            hadPriorConversation = conversationHistory.any { it.role == "user" },
            lastInitiated = lastActiveInitiationLine
        )
        lastActiveInitiationAtMs = nowMillis
        lastActiveInitiationLine = greeting
        if (conversationHistory.lastOrNull()?.text != greeting) {
            conversationHistory.add(ConversationTurn("model", greeting))
            if (conversationHistory.size > GeminiPayloadCodec.MAX_VOICE_HISTORY_TURNS) {
                val trimmed = GeminiPayloadCodec.trimVoiceHistory(conversationHistory)
                conversationHistory.clear()
                conversationHistory.addAll(trimmed)
            }
        }
        _uiState.update { stateNow ->
            if (stateNow.state != ZoyaState.IDLE) {
                stateNow
            } else {
                stateNow.copy(
                    expression = expr,
                    assistantReply = greeting,
                    hasPlayableReply = true
                )
            }
        }
    }

    fun ensureHandsFreeWakeStartedIfPermitted() {
        refreshSystemStatuses()
        val sys = _uiState.value.system
        if (sys.hasMicPermission &&
            !sys.wakeWordUserDisabled &&
            !sys.isWakeServiceRunning &&
            offlineWakeProbe.inspectCapabilities().isAvailable
        ) {
            startWakeWordServiceInternal()
        }
    }

    fun refreshInstalledApps() {
        scope.launch {
            val apps = withContext(Dispatchers.IO) {
                AndroidActionManager.listInstalledApps(app)
            }
            _uiState.update { current ->
                current.copy(system = current.system.copy(installedApps = apps))
            }
        }
    }

    fun navigateTo(destination: ActiveHomeDestination) {
        refreshSystemStatuses()
        if (destination == ActiveHomeDestination.API_SETTINGS) {
            openApiSettings()
            return
        }
        _uiState.update { current ->
            current.copy(
                destination = destination,
                settingsOverlayOpen = false,
                chatOverlayOpen = false,
                apiSettings = current.apiSettings.copy(isOpen = false)
            )
        }
        if (destination == ActiveHomeDestination.APPS_CONTROLS) {
            refreshInstalledApps()
        } else if (destination == ActiveHomeDestination.CODING_WORKSPACE) {
            scope.launch { refreshWorkspaceFilesAndOpenStarter() }
        } else if (destination == ActiveHomeDestination.ENTERTAINMENT && _uiState.value.entertainment.roundNumber == 0) {
            loadEntertainmentRound(_uiState.value.entertainment.selectedMode, speakAloud = false)
        }
    }

    fun updateFloatingOverlayState(active: Boolean, minimized: Boolean? = null) {
        _uiState.update { current ->
            current.copy(
                system = current.system.copy(
                    isFloatingOverlayActive = active,
                    isFloatingMinimized = minimized ?: current.system.isFloatingMinimized
                )
            )
        }
    }

    fun toggleFloatingMinimized() {
        _uiState.update { current ->
            current.copy(
                system = current.system.copy(
                    isFloatingMinimized = !current.system.isFloatingMinimized
                )
            )
        }
    }

    fun toggleFloatingMode(onNeedsOverlayPermission: () -> Unit) {
        if (!Settings.canDrawOverlays(app)) {
            refreshSystemStatuses()
            _uiState.update {
                it.copy(
                    statusDetail = "Overlay permission required for floating Zoya",
                    assistantReply = "Floating mode ke liye 'Display over other apps' permission allow karein."
                )
            }
            onNeedsOverlayPermission()
            return
        }

        if (_uiState.value.system.isFloatingOverlayActive) {
            app.stopService(Intent(app, FloatingZoyaService::class.java))
            updateFloatingOverlayState(active = false, minimized = false)
            _uiState.update { it.copy(statusDetail = "Floating Zoya stopped") }
        } else {
            app.startService(Intent(app, FloatingZoyaService::class.java))
            updateFloatingOverlayState(active = true, minimized = false)
            _uiState.update { it.copy(statusDetail = "Floating Zoya active over apps") }
        }
    }

    fun updateWakeServiceStatus(running: Boolean, status: String) {
        _uiState.update { current ->
            val next = current.copy(
                system = current.system.copy(
                    isWakeServiceRunning = running,
                    wakeServiceStatus = status
                )
            )
            next.copy(system = next.system.copy(handsFreePhase = resolveListeningPhase(next)))
        }
    }

    fun updateWakeEngineLabel(label: String) {
        _uiState.update { current ->
            current.copy(system = current.system.copy(wakeEngineModeLabel = label))
        }
    }

    fun reportWakeRestriction(notice: String?) {
        _uiState.update { current ->
            current.copy(system = current.system.copy(wakeRestrictionNotice = notice))
        }
    }

    fun setStandbyMode(mode: StandbyMode) {
        prefs.edit().putString("standby_mode", mode.name).apply()
        _uiState.update { current ->
            current.copy(
                system = current.system.copy(standbyMode = mode),
                statusDetail = "Standby mode set to ${mode.label}"
            )
        }
    }

    fun openWakePrivacyDialog() {
        refreshSystemStatuses()
        _uiState.update { current ->
            current.copy(system = current.system.copy(wakePrivacyDialogOpen = true))
        }
    }

    fun closeWakePrivacyDialog() {
        _uiState.update { current ->
            current.copy(system = current.system.copy(wakePrivacyDialogOpen = false))
        }
    }

    fun toggleWakeWordService(
        hasAudioPermission: Boolean,
        hasNotificationPermission: Boolean,
        requestPermissions: () -> Unit
    ) {
        refreshSystemStatuses()
        if (_uiState.value.system.isWakeServiceRunning) {
            stopWakeWordServiceExplicitly("Paused by user")
            return
        }

        if (!hasAudioPermission) {
            requestPermissions()
            return
        }

        prefs.edit().putBoolean("wake_word_user_disabled", false).apply()
        _uiState.update { it.copy(system = it.system.copy(wakeWordUserDisabled = false)) }
        startWakeWordServiceInternal()
    }

    fun onWakePermissionDenied() {
        refreshSystemStatuses()
        updateWakeServiceStatus(false, "Microphone permission required")
        reportWakeRestriction(
            "Hands-free \"Hello Zoya\" / \"Hey Zoya\" needs Microphone permission. Grant Mic permission in Settings or tap the Mic button."
        )
    }

    private fun startWakeWordServiceInternal() {
        if (_uiState.value.system.isWakeServiceRunning) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastWakeServiceStartAttemptMs < 1_200L) return
        lastWakeServiceStartAttemptMs = now

        val startIntent = Intent(app, WakeWordForegroundService::class.java).apply {
            action = WakeWordForegroundService.ACTION_START
        }
        try {
            ContextCompat.startForegroundService(app, startIntent)
            reportWakeRestriction(null)
            updateWakeServiceStatus(true, "Listening for \"Hello Zoya\" / \"Hey Zoya\"")
        } catch (ex: Exception) {
            updateWakeServiceStatus(false, "Restricted by OS")
            reportWakeRestriction(
                "Android restricted starting foreground microphone service (${ex.message ?: "Restricted"}). Keep ZOYA open and tap Start Listener, or exempt Battery Optimization."
            )
        }
    }

    private fun stopWakeWordServiceExplicitly(reason: String) {
        val stopIntent = Intent(app, WakeWordForegroundService::class.java).apply {
            action = WakeWordForegroundService.ACTION_STOP
        }
        try {
            app.startService(stopIntent)
        } catch (_: Exception) {
            app.stopService(Intent(app, WakeWordForegroundService::class.java))
        }
        updateWakeServiceStatus(false, reason)
    }

    fun startActiveListeningFromControl(hasAudioPermission: Boolean, requestPermission: () -> Unit) {
        onMicClicked(hasAudioPermission = hasAudioPermission, requestPermission = requestPermission)
    }

    fun stopActiveListeningOnly() {
        cancelWakeActivation()
        cancelContinuousInactivityWatchdog()
        cancelActiveGeminiRequest()
        speechRecognizer.cancel()
        stopSpeechEnvelope()
        voiceManager.stop()
        continuousTurnsCount = 0
        continuousSilenceRetries = 0
        continuousBusyRetries = 0
        _uiState.update { current ->
            val next = current.copy(
                state = ZoyaState.IDLE,
                isTestingVoice = false,
                isWakeGreeting = false,
                audioLevel = 0f,
                statusDetail = if (current.system.isWakeServiceRunning) {
                    "Listening stopped · Wake standby active"
                } else {
                    "Listening stopped · Tap mic to speak"
                },
                system = current.system.copy(isContinuousConversation = false),
                debug = current.debug.copy(
                    recordingStatus = "Stopped by user",
                    playbackStatus = "Idle"
                )
            )
            next.copy(system = next.system.copy(handsFreePhase = resolveListeningPhase(next)))
        }
    }

    fun disableWakeWordCompletely() {
        cancelWakeActivation()
        cancelContinuousInactivityWatchdog()
        cancelActiveGeminiRequest()
        speechRecognizer.cancel()
        stopSpeechEnvelope()
        voiceManager.stop()
        continuousTurnsCount = 0
        continuousSilenceRetries = 0
        continuousBusyRetries = 0
        prefs.edit().putBoolean("wake_word_user_disabled", true).apply()
        if (_uiState.value.system.isWakeServiceRunning) {
            stopWakeWordServiceExplicitly("Wake word disabled by user")
        } else {
            updateWakeServiceStatus(false, "Wake word disabled")
        }
        setStandbyMode(StandbyMode.MANUAL_IDLE)
        val updatedMemory = companionMemoryStore.setWakeGreetingEnabled(false)
        _uiState.update { current ->
            current.copy(
                state = ZoyaState.IDLE,
                isWakeGreeting = false,
                audioLevel = 0f,
                companionMemory = updatedMemory,
                statusDetail = "Standby · Wake word disabled",
                system = current.system.copy(
                    wakeWordUserDisabled = true,
                    isContinuousConversation = false,
                    handsFreePhase = HandsFreeListeningPhase.STANDBY,
                    wakePrivacyDialogOpen = false
                )
            )
        }
    }

    /**
     * Plays a short lightweight local chime when "Hello Zoya" or "Hey Zoya" wakes the assistant.
     */
    private suspend fun playActivationSoundAndSettle() {
        var toneGenerator: ToneGenerator? = null
        try {
            toneGenerator = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 75)
            toneGenerator.startTone(ToneGenerator.TONE_PROP_ACK, ACTIVATION_CHIME_DURATION_MS)
            delay(ACTIVATION_CHIME_SETTLE_MS)
        } catch (_: Exception) {
        } finally {
            try {
                toneGenerator?.release()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Hands-free automatic wake entry triggered by WakeWordForegroundService / OfflineWakeWordEngine.
     * Sequence: activate -> short chime -> speak "जी Rehan Boss, बताइए!" -> auto-start STT.
     */
    fun handleHandsFreeWakeTrigger(match: WakeWordCommandMatch) {
        val now = SystemClock.elapsedRealtime()
        val wakeNorm = "${match.triggerPhrase.lowercase(Locale.ROOT)}|${match.inlineCommand.orEmpty().trim().lowercase(Locale.ROOT)}"
        if (now - lastWakeTriggerAtMs < 1_800L && wakeNorm == lastWakePhraseNorm) {
            return
        }
        if (_uiState.value.isWakeGreeting &&
            _uiState.value.state == ZoyaState.SPEAKING &&
            match.inlineCommand.isNullOrBlank() &&
            now - lastWakeTriggerAtMs < 3_500L
        ) {
            return
        }
        lastWakeTriggerAtMs = now
        lastWakePhraseNorm = wakeNorm
        activePipelineStartedElapsedMs = now

        cancelWakeActivation()
        cancelContinuousInactivityWatchdog()
        cancelActiveGeminiRequest()
        speechRecognizer.cancel()
        voiceManager.stop()
        continuousTurnsCount = 0
        continuousSilenceRetries = 0
        continuousBusyRetries = 0
        val wakeLatency = (SystemClock.elapsedRealtime() - now).coerceAtLeast(1L)
        _uiState.update { current ->
            current.copy(
                isWakeGreeting = true,
                debug = current.debug.copy(wakeLatencyMs = wakeLatency),
                system = current.system.copy(
                    isContinuousConversation = true,
                    handsFreePhase = HandsFreeListeningPhase.WAKE_DETECTED
                )
            )
        }

        if (!match.inlineCommand.isNullOrBlank()) {
            _uiState.update { current ->
                current.copy(
                    isWakeGreeting = true,
                    userTranscript = "${match.triggerPhrase}, ${match.inlineCommand}",
                    statusDetail = "Wake word detected · Executing command..."
                )
            }
            wakeActivationJob = scope.launch {
                playActivationSoundAndSettle()
                processUserInput(match.inlineCommand, fromVoice = true, isHandsFreeContinuous = true)
            }
            return
        }

        val bossName = _uiState.value.companionMemory.userName.trim().ifBlank { "Rehan Boss" }
        val greeting = WakeGreetingMatcher.handsFreeActivationReply(bossName)
        conversationHistory.add(ConversationTurn("user", match.triggerPhrase))
        conversationHistory.add(ConversationTurn("model", greeting))
        if (conversationHistory.size > GeminiPayloadCodec.MAX_VOICE_HISTORY_TURNS) {
            val trimmed = GeminiPayloadCodec.trimVoiceHistory(conversationHistory)
            conversationHistory.clear()
            conversationHistory.addAll(trimmed)
        }
        _uiState.update { current ->
            current.copy(
                userTranscript = match.triggerPhrase,
                assistantReply = greeting,
                expression = AnimeExpression.HAPPY,
                hasPlayableReply = true,
                isWakeGreeting = true,
                codeSnippet = null,
                companionAction = null,
                statusDetail = "Wake word detected · Replying...",
                debug = current.debug.copy(
                    recordingStatus = "Offline Wake Detected",
                    transcriptionResult = match.triggerPhrase,
                    geminiResponse = "Hands-free wake (${match.triggerPhrase})",
                    ttsStatus = "Speaking \"$greeting\"",
                    wakeLatencyMs = wakeLatency
                )
            )
        }
        wakeActivationJob = scope.launch {
            playActivationSoundAndSettle()
            speakReply(
                reply = greeting,
                language = _uiState.value.language,
                isTestPreview = false,
                autoListenOnComplete = true
            )
        }
    }

    fun interruptSpeechAndListen() {
        if (_uiState.value.state != ZoyaState.SPEAKING) return
        stopPlayback()
        if (_uiState.value.system.hasMicPermission) {
            _uiState.update { current ->
                current.copy(
                    system = current.system.copy(isContinuousConversation = true)
                )
            }
            startListening()
        }
    }

    fun handleConversationStopPhrase(stopPhrase: String) {
        cancelWakeActivation()
        cancelContinuousInactivityWatchdog()
        cancelActiveGeminiRequest()
        speechRecognizer.cancel()
        stopSpeechEnvelope()
        voiceManager.stop()
        continuousTurnsCount = 0
        continuousSilenceRetries = 0
        continuousBusyRetries = 0

        val standby = _uiState.value.system.standbyMode
        val reply = WakeGreetingMatcher.STANDBY_RETURN_REPLY

        _uiState.update { current ->
            current.copy(
                isWakeGreeting = false,
                userTranscript = stopPhrase,
                assistantReply = reply,
                expression = AnimeExpression.CARING,
                hasPlayableReply = true,
                pendingCall = null,
                pendingYouTubeSongPrompt = false,
                codeSnippet = null,
                companionAction = CompanionActionInfo("Standby", standby.label),
                statusDetail = "Standby · Returning to ${standby.label}",
                system = current.system.copy(isContinuousConversation = false)
            )
        }

        if (standby == StandbyMode.MANUAL_IDLE && _uiState.value.system.isWakeServiceRunning) {
            stopWakeWordServiceExplicitly("Manual standby enabled")
        }

        speakReply(
            reply = reply,
            language = _uiState.value.language,
            isTestPreview = false,
            autoListenOnComplete = false
        )
    }

    fun stopContinuousConversationNow() {
        handleConversationStopPhrase("Stop Zoya")
    }

    fun openMainAppFromOverlay() {
        val launch = Intent(app, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        app.startActivity(launch)
    }

    // --- Independent Diagnostics Self-Tests (No Fake Badges) ---

    fun testWakeEngineIndependently() {
        val caps = offlineWakeProbe.inspectCapabilities()
        val wakeCheck = WakeGreetingMatcher.matchWakeOrCommand("Hey Zoya")
        val stopCheck = WakeGreetingMatcher.matchStopCommand("Stop Zoya")
        val summary = if (caps.isAvailable && wakeCheck != null && stopCheck != null) {
            "PASS · ${caps.engineLabel} · Phrase & Stop matchers OK"
        } else {
            "FAIL · Offline recognizer unavailable on device"
        }
        _uiState.update { current ->
            current.copy(
                system = current.system.copy(
                    wakeEngineModeLabel = caps.engineLabel,
                    diagnostics = current.system.diagnostics.copy(wakeTestStatus = summary)
                )
            )
        }
    }

    fun testSttIndependently(hasAudioPermission: Boolean, requestPermission: () -> Unit) {
        if (!hasAudioPermission) {
            requestPermission()
            _uiState.update { current ->
                current.copy(
                    system = current.system.copy(
                        diagnostics = current.system.diagnostics.copy(
                            sttTestStatus = "BLOCKED · Microphone permission required",
                            isRunningSttTest = false
                        )
                    )
                )
            }
            return
        }

        voiceManager.stop()
        _uiState.update { current ->
            current.copy(
                system = current.system.copy(
                    diagnostics = current.system.diagnostics.copy(
                        sttTestStatus = "Listening for test phrase...",
                        isRunningSttTest = true
                    )
                )
            )
        }

        speechRecognizer.startListening(
            language = _uiState.value.language,
            onReady = {
                _uiState.update { current ->
                    current.copy(
                        system = current.system.copy(
                            diagnostics = current.system.diagnostics.copy(sttTestStatus = "Speak now (isolated STT check)...")
                        )
                    )
                }
            },
            onRmsNormalized = {},
            onPartialTranscript = { partial ->
                _uiState.update { current ->
                    current.copy(
                        system = current.system.copy(
                            diagnostics = current.system.diagnostics.copy(sttTestStatus = "Hearing: \"$partial\"")
                        )
                    )
                }
            },
            onFinalTranscript = { finalText ->
                _uiState.update { current ->
                    current.copy(
                        system = current.system.copy(
                            diagnostics = current.system.diagnostics.copy(
                                sttTestStatus = "PASS · Heard: \"$finalText\"",
                                isRunningSttTest = false
                            )
                        )
                    )
                }
            },
            onError = { err ->
                _uiState.update { current ->
                    current.copy(
                        system = current.system.copy(
                            diagnostics = current.system.diagnostics.copy(
                                sttTestStatus = "FAIL · $err",
                                isRunningSttTest = false
                            )
                        )
                    )
                }
            }
        )
    }

    fun testGeminiIndependently() {
        val credentials = currentRuntimeCredentials()
        _uiState.update { current ->
            current.copy(
                system = current.system.copy(
                    diagnostics = current.system.diagnostics.copy(
                        geminiTestStatus = "Testing ${credentials.modelName}...",
                        isRunningGeminiTest = true
                    )
                )
            )
        }
        scope.launch {
            val started = System.currentTimeMillis()
            val result = geminiClient.generateReply(
                userTranscript = "Say Namaste Rehan Boss in one short Hindi sentence.",
                history = emptyList(),
                language = ZoyaLanguage.HINDI,
                credentials = credentials,
                memory = _uiState.value.companionMemory,
                disableNativeAudio = _uiState.value.voiceSettings.geminiNativeAudioDisabled
            )
            val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
            result.fold(
                onSuccess = { reply ->
                    secureApiStore.incrementUsageCount()
                    _uiState.update { current ->
                        current.copy(
                            system = current.system.copy(
                                diagnostics = current.system.diagnostics.copy(
                                    geminiTestStatus = "PASS (${elapsed}ms) · \"${reply.speechReply}\"",
                                    isRunningGeminiTest = false
                                )
                            )
                        )
                    }
                },
                onFailure = { err ->
                    val safe = ApiKeySecurityUtils.redactSecrets(err.message ?: "Request failed", credentials.apiKey)
                    _uiState.update { current ->
                        current.copy(
                            system = current.system.copy(
                                diagnostics = current.system.diagnostics.copy(
                                    geminiTestStatus = "FAIL · $safe",
                                    isRunningGeminiTest = false
                                )
                            )
                        )
                    }
                }
            )
        }
    }

    fun testTtsIndependently() {
        val lang = _uiState.value.language
        voiceManager.speak(
            text = WakeGreetingMatcher.HANDS_FREE_CONTINUE_REPLY + " " + lang.previewSample,
            language = lang,
            expression = AnimeExpression.HAPPY,
            onStart = {
                _uiState.update { current ->
                    current.copy(
                        system = current.system.copy(
                            diagnostics = current.system.diagnostics.copy(
                                ttsTestStatus = "Playing (${current.activeVoiceLabel})..."
                            )
                        )
                    )
                }
            },
            onDone = {
                _uiState.update { current ->
                    current.copy(
                        system = current.system.copy(
                            diagnostics = current.system.diagnostics.copy(
                                ttsTestStatus = "PASS · Spoke via ${current.activeVoiceLabel}"
                            )
                        )
                    )
                }
            },
            onError = { err ->
                _uiState.update { current ->
                    current.copy(
                        system = current.system.copy(
                            diagnostics = current.system.diagnostics.copy(ttsTestStatus = "FAIL · $err")
                        )
                    )
                }
            }
        )
    }

    fun onMicClicked(hasAudioPermission: Boolean, requestPermission: () -> Unit) {
        syncPermissionStatus(hasAudioPermission)
        if (!hasAudioPermission) {
            _uiState.update { current ->
                current.copy(
                    statusDetail = "Requesting microphone permission...",
                    debug = current.debug.copy(
                        micStatus = "Requesting Permission",
                        recordingStatus = "Blocked (No Mic Permission)"
                    )
                )
            }
            requestPermission()
            return
        }

        when (_uiState.value.state) {
            ZoyaState.IDLE, ZoyaState.ERROR -> {
                continuousTurnsCount = 0
                continuousSilenceRetries = 0
                startListening()
            }
            ZoyaState.LISTENING -> {
                _uiState.update { current ->
                    current.copy(
                        statusDetail = "Finishing speech capture...",
                        debug = current.debug.copy(recordingStatus = "Stopping & Transcribing")
                    )
                }
                speechRecognizer.stopListening()
            }
            ZoyaState.THINKING -> Unit
            ZoyaState.SPEAKING -> {
                stopPlayback()
                startListening()
            }
        }
    }

    fun replayLastReply() {
        val reply = _uiState.value.assistantReply
        if (!_uiState.value.hasPlayableReply || reply.isBlank()) return
        speakReply(reply, _uiState.value.language, isTestPreview = false)
    }

    fun stopPlayback() {
        cancelWakeActivation()
        cancelContinuousInactivityWatchdog()
        cancelActiveGeminiRequest()
        stopSpeechEnvelope()
        voiceManager.stop()
        _uiState.update { current ->
            val next = current.copy(
                state = if (current.state == ZoyaState.SPEAKING || current.state == ZoyaState.THINKING) ZoyaState.IDLE else current.state,
                isTestingVoice = false,
                isWakeGreeting = false,
                audioLevel = 0f,
                statusDetail = if (current.system.isWakeServiceRunning) {
                    "Listening for Hey Zoya"
                } else {
                    "Standby"
                },
                debug = current.debug.copy(playbackStatus = "Stopped")
            )
            next.copy(system = next.system.copy(handsFreePhase = resolveListeningPhase(next)))
        }
    }

    fun toggleDebugMode() {
        _uiState.update { it.copy(debugEnabled = !it.debugEnabled) }
    }

    fun toggleVoiceSettings() {
        _uiState.update { current ->
            val nextOpen = !current.voiceSettingsOpen
            if (nextOpen) {
                voiceManager.refreshInventory()
            }
            current.copy(voiceSettingsOpen = nextOpen)
        }
    }

    fun selectFemaleVoice(voiceId: String?) {
        val current = _uiState.value
        val normalizedId = voiceId?.trim()?.ifBlank { null }
        val voiceName = if (normalizedId == null) {
            "Auto (Best Female Voice)"
        } else {
            current.availableVoices.firstOrNull { it.id == normalizedId }?.displayName ?: normalizedId
        }
        voiceManager.stop()
        val updatedSettings = voiceManager.selectFemaleVoice(normalizedId, voiceName)
        _uiState.update {
            it.copy(
                state = if (it.state == ZoyaState.ERROR || it.state == ZoyaState.SPEAKING) ZoyaState.IDLE else it.state,
                isTestingVoice = false,
                voiceSettings = updatedSettings,
                pendingVoiceChange = null,
                voiceFallbackNotice = null,
                statusDetail = when {
                    normalizedId == null -> "Auto-selecting best female voice"
                    updatedSettings.voiceLocked -> "Female voice selected & locked: $voiceName"
                    else -> "Female voice switched: $voiceName"
                }
            )
        }
    }

    fun selectVoiceEngine(enginePackage: String?) {
        val current = _uiState.value
        val normalizedPkg = enginePackage?.trim()?.ifBlank { null }
        val engineLabel = if (normalizedPkg == null) {
            "System Default TTS Engine"
        } else {
            current.availableVoiceEngines.firstOrNull { it.packageName == normalizedPkg }?.label ?: normalizedPkg
        }
        voiceManager.stop()
        val updatedSettings = voiceManager.selectVoiceEngine(normalizedPkg, engineLabel)
        _uiState.update {
            it.copy(
                state = if (it.state == ZoyaState.ERROR || it.state == ZoyaState.SPEAKING) ZoyaState.IDLE else it.state,
                isTestingVoice = false,
                voiceSettings = updatedSettings,
                pendingVoiceChange = null,
                voiceFallbackNotice = null,
                statusDetail = "Switched TTS voice engine: $engineLabel"
            )
        }
    }

    fun selectGeminiVoice(voiceName: String) {
        val updatedSettings = voiceManager.selectGeminiVoice(voiceName)
        _uiState.update {
            it.copy(
                voiceSettings = updatedSettings,
                voiceFallbackNotice = null,
                statusDetail = "Gemini TTS preferred voice: ${updatedSettings.preferredGeminiVoice}"
            )
        }
    }

    fun confirmPendingVoiceChange() {
        val pending = _uiState.value.pendingVoiceChange ?: return
        val updatedSettings = if (pending.isEngineChange) {
            voiceManager.selectVoiceEngine(pending.enginePackage, pending.engineLabel)
        } else {
            voiceManager.selectFemaleVoice(pending.voiceId, pending.voiceName)
        }
        _uiState.update {
            it.copy(
                voiceSettings = updatedSettings,
                pendingVoiceChange = null,
                voiceFallbackNotice = null,
                statusDetail = if (pending.isEngineChange) {
                    "TTS engine switched: ${pending.engineLabel ?: pending.voiceName}"
                } else {
                    "Voice switched: ${pending.voiceName}"
                }
            )
        }
    }

    fun cancelPendingVoiceChange() {
        _uiState.update {
            it.copy(
                pendingVoiceChange = null,
                statusDetail = "Voice change cancelled"
            )
        }
    }

    fun selectFallbackVoiceEngine(enginePackage: String?) {
        val updatedSettings = voiceManager.selectFallbackEngine(enginePackage)
        _uiState.update {
            it.copy(
                voiceSettings = updatedSettings,
                statusDetail = if (enginePackage.isNullOrBlank()) {
                    "Fallback TTS engine set to System Default"
                } else {
                    "Fallback TTS engine updated"
                }
            )
        }
    }

    fun setVoiceLockEnabled(locked: Boolean) {
        val updatedSettings = voiceManager.setVoiceLocked(locked)
        _uiState.update {
            it.copy(
                voiceSettings = updatedSettings,
                pendingVoiceChange = null,
                statusDetail = if (locked) "Voice Lock ON (auto-releases on errors)" else "Voice Lock OFF"
            )
        }
    }

    fun setAutoVoiceFallback(enabled: Boolean) {
        val updatedSettings = voiceManager.setAutoVoiceFallback(enabled)
        _uiState.update {
            it.copy(
                voiceSettings = updatedSettings,
                statusDetail = if (enabled) "Auto Voice Fallback ON" else "Auto Voice Fallback OFF"
            )
        }
    }

    fun emergencyUnlockVoice() {
        stopSpeechEnvelope()
        val unlocked = voiceManager.emergencyUnlockVoice()
        _uiState.update {
            it.copy(
                state = if (it.state == ZoyaState.ERROR || it.state == ZoyaState.SPEAKING) ZoyaState.IDLE else it.state,
                isTestingVoice = false,
                audioLevel = 0f,
                voiceSettings = unlocked,
                pendingVoiceChange = null,
                voiceFallbackNotice = "Emergency Voice Unlock active: Voice Lock released & Auto Voice Fallback ON.",
                statusDetail = "Voice unlocked · Switch or test any voice"
            )
        }
    }

    fun restoreLockedVoice() {
        stopSpeechEnvelope()
        val restored = voiceManager.restoreLockedVoice()
        val label = restored.selectedVoiceName ?: restored.selectedVoiceId ?: "Preferred Female Voice"
        _uiState.update {
            it.copy(
                state = if (it.state == ZoyaState.ERROR || it.state == ZoyaState.SPEAKING) ZoyaState.IDLE else it.state,
                isTestingVoice = false,
                audioLevel = 0f,
                voiceSettings = restored,
                pendingVoiceChange = null,
                voiceFallbackNotice = null,
                statusDetail = "Re-initialized voice engine: $label"
            )
        }
    }

    fun updateVoiceSpeed(speed: Float) {
        val updatedSettings = voiceManager.updateSpeed(speed)
        _uiState.update { it.copy(voiceSettings = updatedSettings) }
    }

    fun updateVoicePitch(pitch: Float) {
        val updatedSettings = voiceManager.updatePitch(pitch)
        _uiState.update { it.copy(voiceSettings = updatedSettings) }
    }

    fun testVoicePreview() {
        if (_uiState.value.isTestingVoice && _uiState.value.state == ZoyaState.SPEAKING) {
            stopPlayback()
            return
        }
        val activeLang = _uiState.value.language
        speakReply(activeLang.previewSample, activeLang, isTestPreview = true)
    }

    fun resetVoiceSettings() {
        stopSpeechEnvelope()
        val reset = voiceManager.resetVoiceEngine()
        _uiState.update {
            it.copy(
                state = ZoyaState.IDLE,
                isTestingVoice = false,
                audioLevel = 0f,
                voiceSettings = reset,
                pendingVoiceChange = null,
                voiceFallbackNotice = null,
                statusDetail = "Voice Engine reset · Auto Fallback ON · Voice Lock OFF"
            )
        }
    }

    fun selectLanguage(language: ZoyaLanguage) {
        if (_uiState.value.state == ZoyaState.LISTENING) {
            speechRecognizer.cancel()
        }
        voiceManager.onLanguageChanged(language)
        _uiState.update { current ->
            current.copy(
                language = language,
                state = if (current.state == ZoyaState.LISTENING) ZoyaState.IDLE else current.state,
                statusDetail = "Language set to ${language.displayName} (voice locked)",
                debug = current.debug.copy(
                    recordingStatus = if (current.state == ZoyaState.LISTENING) {
                        "Cancelled (Language Changed)"
                    } else {
                        current.debug.recordingStatus
                    }
                )
            )
        }
    }

    private fun currentRuntimeCredentials(): ApiRuntimeCredentials {
        val config = secureApiStore.loadConfiguration()
        val decryptedKey = secureApiStore.readDecryptedApiKey().orEmpty()
        return ApiRuntimeCredentials(
            provider = config.provider,
            apiKey = decryptedKey,
            modelName = config.selectedModel,
            customEndpointUrl = config.customEndpointUrl
        )
    }

    fun openApiSettings() {
        val config = secureApiStore.loadConfiguration()
        _uiState.update { current ->
            current.copy(
                destination = ActiveHomeDestination.API_SETTINGS,
                apiSettings = current.apiSettings.copy(
                    isOpen = true,
                    customEndpointInput = config.customEndpointUrl,
                    statusFeedback = null,
                    config = config
                )
            )
        }
    }

    fun closeApiSettings() {
        _uiState.update { current ->
            current.copy(
                destination = ActiveHomeDestination.HOME,
                apiSettings = current.apiSettings.copy(
                    isOpen = false,
                    isKeyRevealed = false,
                    statusFeedback = null
                )
            )
        }
    }

    fun onApiKeyInputChanged(value: String) {
        _uiState.update { current ->
            current.copy(
                apiSettings = current.apiSettings.copy(
                    apiKeyInput = value,
                    statusFeedback = null
                )
            )
        }
    }

    fun toggleApiKeyVisibility() {
        _uiState.update { current ->
            current.copy(
                apiSettings = current.apiSettings.copy(
                    isKeyRevealed = !current.apiSettings.isKeyRevealed
                )
            )
        }
    }

    fun pasteApiKeyFromClipboard(clipboardText: String) {
        val trimmed = clipboardText.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { current ->
                current.copy(
                    apiSettings = current.apiSettings.copy(
                        statusFeedback = "Clipboard is empty. Copy your API key first."
                    )
                )
            }
            return
        }
        _uiState.update { current ->
            current.copy(
                apiSettings = current.apiSettings.copy(
                    apiKeyInput = trimmed,
                    statusFeedback = "API key pasted into field. Tap Save API Key to encrypt & store."
                )
            )
        }
    }

    fun saveOrUpdateApiKey() {
        val rawInput = _uiState.value.apiSettings.apiKeyInput.trim()
        if (rawInput.isEmpty()) {
            _uiState.update { current ->
                current.copy(
                    apiSettings = current.apiSettings.copy(
                        statusFeedback = "Enter or paste an API key before saving."
                    )
                )
            }
            return
        }

        val result = secureApiStore.saveOrUpdateApiKey(rawInput)
        result.fold(
            onSuccess = { updatedConfig ->
                _uiState.update { current ->
                    current.copy(
                        apiSettings = current.apiSettings.copy(
                            apiKeyInput = "",
                            isKeyRevealed = false,
                            statusFeedback = "API key encrypted and saved in Android Keystore.",
                            config = updatedConfig
                        )
                    )
                }
            },
            onFailure = { err ->
                _uiState.update { current ->
                    current.copy(
                        apiSettings = current.apiSettings.copy(
                            statusFeedback = err.message ?: "Failed to encrypt and save API key."
                        )
                    )
                }
            }
        )
    }

    fun deleteApiKey() {
        val updatedConfig = secureApiStore.deleteApiKey()
        _uiState.update { current ->
            current.copy(
                apiSettings = current.apiSettings.copy(
                    apiKeyInput = "",
                    isKeyRevealed = false,
                    statusFeedback = "API key deleted from Android Keystore.",
                    config = updatedConfig
                )
            )
        }
    }

    fun selectAiProvider(provider: AiProvider) {
        val endpoint = _uiState.value.apiSettings.customEndpointInput.trim()
        val updatedConfig = secureApiStore.saveProviderAndEndpoint(provider, endpoint)
        _uiState.update { current ->
            current.copy(
                apiSettings = current.apiSettings.copy(
                    statusFeedback = "Provider set to ${provider.displayName}.",
                    config = updatedConfig
                )
            )
        }
    }

    fun onCustomEndpointInputChanged(url: String) {
        _uiState.update { current ->
            current.copy(
                apiSettings = current.apiSettings.copy(
                    customEndpointInput = url,
                    statusFeedback = null
                )
            )
        }
    }

    fun saveCustomEndpoint() {
        val rawUrl = _uiState.value.apiSettings.customEndpointInput.trim()
        val validationError = ApiKeySecurityUtils.validateHttpsEndpoint(rawUrl)
        if (validationError != null) {
            _uiState.update { current ->
                current.copy(
                    apiSettings = current.apiSettings.copy(
                        statusFeedback = validationError
                    )
                )
            }
            return
        }
        val updatedConfig = secureApiStore.saveProviderAndEndpoint(AiProvider.CUSTOM_PROXY, rawUrl)
        _uiState.update { current ->
            current.copy(
                apiSettings = current.apiSettings.copy(
                    customEndpointInput = rawUrl,
                    statusFeedback = "HTTPS backend proxy saved.",
                    config = updatedConfig
                )
            )
        }
    }

    fun selectGeminiModel(modelId: String) {
        val updatedConfig = secureApiStore.saveSelectedModel(modelId)
        _uiState.update { current ->
            current.copy(
                apiSettings = current.apiSettings.copy(
                    statusFeedback = "Active model switched to $modelId.",
                    config = updatedConfig
                )
            )
        }
    }

    fun testApiConnection() {
        if (_uiState.value.apiSettings.isTestingConnection) return

        val pendingInput = _uiState.value.apiSettings.apiKeyInput.trim()
        if (pendingInput.isNotEmpty()) {
            val saveResult = secureApiStore.saveOrUpdateApiKey(pendingInput)
            if (saveResult.isFailure) {
                _uiState.update { current ->
                    current.copy(
                        apiSettings = current.apiSettings.copy(
                            statusFeedback = saveResult.exceptionOrNull()?.message
                                ?: "Invalid API key."
                        )
                    )
                }
                return
            }
        }

        if (_uiState.value.apiSettings.config.provider == AiProvider.CUSTOM_PROXY) {
            val endpointUrl = _uiState.value.apiSettings.customEndpointInput.trim()
            val urlErr = ApiKeySecurityUtils.validateHttpsEndpoint(endpointUrl)
            if (urlErr != null) {
                _uiState.update { current ->
                    current.copy(
                        apiSettings = current.apiSettings.copy(
                            statusFeedback = urlErr
                        )
                    )
                }
                return
            }
            secureApiStore.saveProviderAndEndpoint(AiProvider.CUSTOM_PROXY, endpointUrl)
        }

        val credentials = currentRuntimeCredentials()
        _uiState.update { current ->
            current.copy(
                apiSettings = current.apiSettings.copy(
                    apiKeyInput = "",
                    isKeyRevealed = false,
                    isTestingConnection = true,
                    statusFeedback = null,
                    config = current.apiSettings.config.copy(
                        connectionStatus = ApiConnectionStatus.TESTING,
                        connectionMessage = "Verifying ${credentials.modelName} over HTTPS..."
                    )
                )
            )
        }

        scope.launch {
            val result = geminiClient.testConnection(credentials)
            val timestamp = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())

            result.fold(
                onSuccess = { testResult ->
                    val updatedUsage = secureApiStore.incrementUsageCount()
                    val updatedConfig = secureApiStore.saveConnectionResult(
                        status = ApiConnectionStatus.CONNECTED,
                        message = "Connected to ${testResult.modelUsed} (${testResult.latencyMs}ms).",
                        testedAtLabel = timestamp,
                        latencyMs = testResult.latencyMs
                    ).copy(usageRequestCount = updatedUsage.usageRequestCount)

                    _uiState.update { current ->
                        current.copy(
                            apiSettings = current.apiSettings.copy(
                                isTestingConnection = false,
                                statusFeedback = "Connected successfully to ${testResult.modelUsed}.",
                                config = updatedConfig
                            )
                        )
                    }
                },
                onFailure = { error ->
                    val safeMsg = ApiKeySecurityUtils.redactSecrets(
                        error.message ?: "Connection Failed. Verify your API key and network.",
                        credentials.apiKey
                    )
                    val updatedConfig = secureApiStore.saveConnectionResult(
                        status = ApiConnectionStatus.FAILED,
                        message = safeMsg,
                        testedAtLabel = timestamp,
                        latencyMs = null
                    )
                    _uiState.update { current ->
                        current.copy(
                            apiSettings = current.apiSettings.copy(
                                isTestingConnection = false,
                                statusFeedback = safeMsg,
                                config = updatedConfig
                            )
                        )
                    }
                }
            )
        }
    }

    fun resetApiConfiguration() {
        val resetConfig = secureApiStore.resetAll()
        _uiState.update { current ->
            current.copy(
                apiSettings = current.apiSettings.copy(
                    apiKeyInput = "",
                    isKeyRevealed = false,
                    customEndpointInput = "",
                    isTestingConnection = false,
                    statusFeedback = "API configuration reset to defaults.",
                    config = resetConfig
                )
            )
        }
    }

    fun toggleCompanionPanel() {
        _uiState.update { it.copy(companionPanelOpen = !it.companionPanelOpen) }
    }

    fun toggleChatOverlay() {
        _uiState.update {
            it.copy(
                chatOverlayOpen = !it.chatOverlayOpen,
                settingsOverlayOpen = if (!it.chatOverlayOpen) false else it.settingsOverlayOpen
            )
        }
    }

    fun toggleSettingsOverlay() {
        refreshSystemStatuses()
        _uiState.update { current ->
            val nextOpen = !current.settingsOverlayOpen
            if (nextOpen) {
                voiceManager.refreshInventory()
            }
            current.copy(
                settingsOverlayOpen = nextOpen,
                chatOverlayOpen = if (nextOpen) false else current.chatOverlayOpen
            )
        }
    }

    fun onMusicShortcutClicked() {
        val vibe = _uiState.value.companionMemory.favoriteMusic.trim().ifEmpty { "soft lofi Hindi music" }
        val outcome = CompanionActionRouter.executeCommand(
            app,
            ParsedVoiceCommand.PlayMusic(vibe)
        )
        applyDeviceOutcome(transcript = "Play $vibe", outcome = outcome)
    }

    fun onYouTubeShortcutClicked() {
        val bossName = _uiState.value.companionMemory.userName
        val outcome = CompanionActionRouter.executeCommand(
            app,
            ParsedVoiceCommand.YouTubeOpen(),
            bossName
        )
        applyDeviceOutcome(transcript = "Open YouTube", outcome = outcome)
    }

    // --- Authorized Android Phone Controls ---

    fun toggleFlashlightControl() {
        val target = !_uiState.value.system.isFlashlightOn
        val outcome = AndroidActionManager.setFlashlight(app, target)
        val succeeded = outcome.actionInfo?.title == "Flashlight"
        _uiState.update { current ->
            current.copy(
                system = current.system.copy(
                    isFlashlightOn = if (succeeded) target else current.system.isFlashlightOn
                )
            )
        }
        applyDeviceOutcome(
            transcript = if (target) "Flashlight ON" else "Flashlight OFF",
            outcome = outcome
        )
    }

    fun setMediaVolumeControl(percent: Int) {
        val outcome = AndroidActionManager.setMediaVolumePercent(app, percent)
        val actual = AndroidActionManager.getMediaVolumePercent(app)
        _uiState.update { current ->
            current.copy(
                system = current.system.copy(mediaVolumePercent = actual),
                companionAction = outcome.actionInfo,
                statusDetail = "Volume $actual%"
            )
        }
    }

    fun openCameraControl() = applyDeviceOutcome(
        "Open Camera",
        AndroidActionManager.openCamera(app, _uiState.value.companionMemory.userName)
    )
    fun openSystemSettingsControl() = applyDeviceOutcome(
        "Open Settings",
        AndroidActionManager.openSystemSettings(app, _uiState.value.companionMemory.userName)
    )
    fun openWifiControl() = applyDeviceOutcome("Wi-Fi Settings", AndroidActionManager.openWifiSettings(app))
    fun openBluetoothControl() = applyDeviceOutcome("Bluetooth Settings", AndroidActionManager.openBluetoothSettings(app))
    fun launchAppControl(query: String) = applyDeviceOutcome(
        "Open $query",
        AppLauncher.launchInstalledApp(app, query, _uiState.value.companionMemory.userName)
    )

    fun captureScreenshotControl() {
        AndroidActionManager.requestScreenshot(app) { outcome ->
            applyDeviceOutcome("Take Screenshot", outcome)
        }
    }

    fun triggerGlobalNavigation(globalAction: Int, label: String) {
        val outcome = AndroidActionManager.performAccessibilityNavigation(globalAction, label)
        applyDeviceOutcome(label, outcome)
    }

    private fun applyDeviceOutcome(
        transcript: String,
        outcome: CompanionCommandOutcome,
        autoListenOnComplete: Boolean = _uiState.value.system.isContinuousConversation,
        keepSongPromptOpen: Boolean = false,
        commandExecLatencyMs: Long? = null
    ) {
        val activeLang = _uiState.value.language
        _uiState.update { current ->
            current.copy(
                isWakeGreeting = false,
                userTranscript = transcript,
                assistantReply = outcome.spokenReply,
                expression = outcome.expression,
                companionAction = outcome.actionInfo,
                pendingYouTubeSongPrompt = keepSongPromptOpen,
                codeSnippet = null,
                hasPlayableReply = true,
                statusDetail = outcome.actionInfo?.title ?: "Command processed",
                debug = if (commandExecLatencyMs != null) {
                    current.debug.copy(commandExecLatencyMs = commandExecLatencyMs)
                } else {
                    current.debug
                }
            )
        }
        speakReply(
            reply = outcome.spokenReply,
            language = activeLang,
            isTestPreview = false,
            autoListenOnComplete = autoListenOnComplete
        )
    }

    // --- Voice Calling with Safe Disambiguation & Confirmation ---

    fun selectCallCandidate(candidate: ContactCandidate) {
        _uiState.update { current ->
            val pending = current.pendingCall ?: return@update current
            current.copy(
                pendingCall = pending.copy(selectedContact = candidate),
                assistantReply = "${candidate.displayName} (${candidate.phoneTypeLabel}: ${candidate.phoneNumber}) selected. Kya main call lagaun?",
                hasPlayableReply = true,
                statusDetail = "Confirm calling ${candidate.displayName}"
            )
        }
        speakReply(
            reply = "Kya main ${candidate.displayName} ko call lagaun?",
            language = _uiState.value.language,
            isTestPreview = false,
            autoListenOnComplete = _uiState.value.system.hasMicPermission
        )
    }

    fun confirmPendingCall() {
        val contact = _uiState.value.pendingCall?.selectedContact ?: return
        _uiState.update {
            it.copy(
                pendingCall = null,
                system = it.system.copy(isContinuousConversation = false)
            )
        }
        val outcome = ContactCallManager.executeConfirmedCall(app, contact)
        applyDeviceOutcome("Confirm call to ${contact.displayName}", outcome, autoListenOnComplete = false)
    }

    fun cancelPendingCall() {
        val keepListening = _uiState.value.system.isContinuousConversation
        _uiState.update {
            it.copy(
                pendingCall = null,
                assistantReply = "Theek hai Boss, maine call cancel kar di hai.",
                expression = AnimeExpression.HAPPY,
                hasPlayableReply = true,
                statusDetail = "Call cancelled"
            )
        }
        speakReply(
            reply = "Theek hai Boss, maine call cancel kar di hai.",
            language = _uiState.value.language,
            isTestPreview = false,
            autoListenOnComplete = keepListening
        )
    }

    private fun initiateContactCall(rawQuery: String, transcriptLabel: String) {
        refreshSystemStatuses()
        if (!ContactCallManager.hasContactsPermission(app)) {
            val reply = "Contact search karne ke liye pehle Contacts permission allow karein. Apps & Controls screen ya Settings me permission grant kar sakte hain."
            _uiState.update { current ->
                current.copy(
                    isWakeGreeting = false,
                    userTranscript = transcriptLabel,
                    assistantReply = reply,
                    expression = AnimeExpression.CARING,
                    hasPlayableReply = true,
                    companionAction = CompanionActionInfo("Permission Needed", "READ_CONTACTS"),
                    statusDetail = "Contacts permission required"
                )
            }
            speakReply(reply, _uiState.value.language, isTestPreview = false, autoListenOnComplete = false)
            return
        }

        scope.launch {
            val candidates = withContext(Dispatchers.IO) {
                ContactCallManager.searchContacts(app, rawQuery)
            }
            when {
                candidates.isEmpty() -> {
                    val reply = "Mujhe aapke contacts me \"$rawQuery\" naam ka koi saved number nahi mila."
                    applyDeviceOutcome(
                        transcriptLabel,
                        CompanionCommandOutcome(reply, AnimeExpression.CARING)
                    )
                }
                candidates.size == 1 -> {
                    val match = candidates.first()
                    val reply = "Mujhe ${match.displayName} (${match.phoneNumber}) mile hain. Kya main call lagaun? Haan ya Nahi boliyega."
                    _uiState.update { current ->
                        current.copy(
                            isWakeGreeting = false,
                            userTranscript = transcriptLabel,
                            assistantReply = reply,
                            expression = AnimeExpression.HAPPY,
                            hasPlayableReply = true,
                            pendingCall = PendingCallConfirmation(
                                spokenQuery = rawQuery,
                                candidates = candidates,
                                selectedContact = match
                            ),
                            companionAction = CompanionActionInfo("Confirm Call", match.displayName),
                            statusDetail = "Confirm call to ${match.displayName}"
                        )
                    }
                    speakReply(
                        reply = reply,
                        language = _uiState.value.language,
                        isTestPreview = false,
                        autoListenOnComplete = _uiState.value.system.hasMicPermission
                    )
                }
                else -> {
                    val namesList = candidates.take(3).joinToString(", ") { it.displayName }
                    val reply = "Mujhe ${candidates.size} contacts mile hain: $namesList. Kisko call karni hai, list me choose karein ya poora naam boliyega."
                    _uiState.update { current ->
                        current.copy(
                            isWakeGreeting = false,
                            userTranscript = transcriptLabel,
                            assistantReply = reply,
                            expression = AnimeExpression.HAPPY,
                            hasPlayableReply = true,
                            pendingCall = PendingCallConfirmation(
                                spokenQuery = rawQuery,
                                candidates = candidates,
                                selectedContact = null
                            ),
                            companionAction = CompanionActionInfo("Multiple Matches", "${candidates.size} contacts"),
                            statusDetail = "Select contact to call"
                        )
                    }
                    speakReply(
                        reply = reply,
                        language = _uiState.value.language,
                        isTestPreview = false,
                        autoListenOnComplete = _uiState.value.system.hasMicPermission
                    )
                }
            }
        }
    }

    fun sendChatPrompt(rawPrompt: String) {
        val text = rawPrompt.trim()
        if (text.isEmpty() || _uiState.value.rateLimitCooldownSec > 0) return
        cancelActiveGeminiRequest()
        if (_uiState.value.state == ZoyaState.LISTENING) {
            speechRecognizer.cancel()
        }
        voiceManager.stop()
        activePipelineStartedElapsedMs = SystemClock.elapsedRealtime()
        processUserInput(text, fromVoice = false, isHandsFreeContinuous = false)
    }

    private fun processUserInput(
        text: String,
        fromVoice: Boolean,
        isHandsFreeContinuous: Boolean
    ) {
        val stopPhrase = WakeGreetingMatcher.matchStopCommand(text)
        if (stopPhrase != null) {
            handleConversationStopPhrase(stopPhrase)
            return
        }

        val pendingReminder = _uiState.value.dailyCare.pendingConfirmation
        if (pendingReminder != null) {
            if (ContactCallManager.isVoiceConfirmationNegative(text)) {
                cancelPendingReminder()
                return
            }
            if (ContactCallManager.isVoiceConfirmationPositive(text)) {
                confirmPendingReminder(
                    hasNotificationPermission = DailyCareScheduler.hasNotificationPermission(app),
                    requestNotificationPermission = {}
                )
                return
            }
        }

        val pendingCall = _uiState.value.pendingCall
        if (pendingCall != null) {
            if (ContactCallManager.isVoiceConfirmationNegative(text)) {
                cancelPendingCall()
                return
            }
            if (pendingCall.selectedContact != null && ContactCallManager.isVoiceConfirmationPositive(text)) {
                confirmPendingCall()
                return
            }
            if (pendingCall.selectedContact == null) {
                val lower = text.lowercase(Locale.ROOT)
                val matchedCandidate = pendingCall.candidates.firstOrNull {
                    it.displayName.lowercase(Locale.ROOT).contains(lower) ||
                        lower.contains(it.displayName.lowercase(Locale.ROOT))
                }
                if (matchedCandidate != null) {
                    selectCallCandidate(matchedCandidate)
                    return
                }
            }
        }

        if (_uiState.value.pendingYouTubeSongPrompt) {
            if (ContactCallManager.isVoiceConfirmationNegative(text)) {
                val reply = "ठीक है, मैंने YouTube गाने की खोज रद्द कर दी है।"
                applyDeviceOutcome(
                    transcript = text,
                    outcome = CompanionCommandOutcome(reply, AnimeExpression.HAPPY),
                    autoListenOnComplete = isHandsFreeContinuous,
                    keepSongPromptOpen = false
                )
                return
            }
            val parsedDirect = CompanionActionRouter.parseCommand(text)
            val isUnrelatedDeviceAction = parsedDirect != null &&
                parsedDirect !is ParsedVoiceCommand.YouTubeSearch &&
                parsedDirect !is ParsedVoiceCommand.AskYouTubeSongQuery &&
                parsedDirect !is ParsedVoiceCommand.PlayMusic
            if (!isUnrelatedDeviceAction) {
                val followUp = CompanionActionRouter.extractFollowUpSongQuery(text)
                if (followUp is ParsedVoiceCommand.AskYouTubeSongQuery) {
                    applyDeviceOutcome(
                        transcript = text,
                        outcome = AndroidActionManager.askWhichYouTubeSongOutcome(),
                        autoListenOnComplete = _uiState.value.system.hasMicPermission,
                        keepSongPromptOpen = true
                    )
                } else {
                    val outcome = CompanionActionRouter.executeCommand(
                        app,
                        followUp,
                        _uiState.value.companionMemory.userName
                    )
                    applyDeviceOutcome(
                        transcript = text,
                        outcome = outcome,
                        autoListenOnComplete = isHandsFreeContinuous,
                        keepSongPromptOpen = false
                    )
                }
                return
            } else {
                _uiState.update { it.copy(pendingYouTubeSongPrompt = false) }
            }
        }

        val mem = _uiState.value.companionMemory
        val wakeCommandMatch = WakeGreetingMatcher.matchWakeOrCommand(text, mem.wakeGreetingEnabled)
        if (wakeCommandMatch != null) {
            if (wakeCommandMatch.inlineCommand.isNullOrBlank()) {
                val bossName = mem.userName.trim().ifBlank { "Rehan Boss" }
                val greeting = if (isHandsFreeContinuous) {
                    WakeGreetingMatcher.HANDS_FREE_CONTINUE_REPLY
                } else {
                    pickCompanionGreeting(
                        triggerPhrase = wakeCommandMatch.triggerPhrase,
                        bossName = bossName,
                        fallbackGreeting = wakeCommandMatch.greetingText
                    )
                }
                if (!isHandsFreeContinuous) {
                    conversationHistory.add(ConversationTurn("user", text))
                    conversationHistory.add(ConversationTurn("model", greeting))
                    if (conversationHistory.size > GeminiPayloadCodec.MAX_VOICE_HISTORY_TURNS) {
                        val trimmed = GeminiPayloadCodec.trimVoiceHistory(conversationHistory)
                        conversationHistory.clear()
                        conversationHistory.addAll(trimmed)
                    }
                }
                _uiState.update { current ->
                    current.copy(
                        userTranscript = text,
                        assistantReply = greeting,
                        expression = AnimeExpression.HAPPY,
                        hasPlayableReply = true,
                        isWakeGreeting = true,
                        codeSnippet = null,
                        companionAction = null,
                        statusDetail = "Replying to $bossName..."
                    )
                }
                speakReply(
                    reply = greeting,
                    language = _uiState.value.language,
                    isTestPreview = false,
                    autoListenOnComplete = fromVoice || isHandsFreeContinuous
                )
                return
            } else {
                continuousTurnsCount++
                continuousSilenceRetries = 0
                processCommandOrGemini(
                    commandText = wakeCommandMatch.inlineCommand,
                    displayTranscript = text,
                    keepContinuousListening = isHandsFreeContinuous
                )
                return
            }
        }

        if (_uiState.value.destination == ActiveHomeDestination.ENTERTAINMENT) {
            val lowerEnt = text.trim().lowercase(Locale.ROOT)
            val parsedNavOrAction = CompanionActionRouter.parseCommand(text)
            if (NEXT_ENTERTAINMENT_REGEX.matches(lowerEnt)) {
                nextEntertainmentRound(speakAloud = true)
                return
            }
            if (lowerEnt == "hint" || lowerEnt == "clue" || lowerEnt == "संकेत") {
                revealEntertainmentHint()
                return
            }
            if (lowerEnt == "answer" || lowerEnt == "reveal answer" || lowerEnt == "jawab batao" || lowerEnt == "जवाब बताओ") {
                revealEntertainmentAnswer()
                return
            }
            val entState = _uiState.value.entertainment
            val isInteractiveGame = entState.selectedMode == EntertainmentMode.RIDDLES ||
                entState.selectedMode == EntertainmentMode.GK_QUIZ ||
                entState.selectedMode == EntertainmentMode.VOICE_GAMES
            if (isInteractiveGame && parsedNavOrAction == null && !entState.isAnswerRevealed) {
                submitEntertainmentAnswer(text)
                return
            }
        }

        if (isHandsFreeContinuous) {
            continuousTurnsCount++
            continuousSilenceRetries = 0
        }
        processCommandOrGemini(
            commandText = text,
            displayTranscript = text,
            keepContinuousListening = isHandsFreeContinuous
        )
    }

    private fun processCommandOrGemini(
        commandText: String,
        displayTranscript: String,
        keepContinuousListening: Boolean
    ) {
        val execStartedAt = SystemClock.elapsedRealtime()
        val bossName = _uiState.value.companionMemory.userName
        val parsedCommand = CompanionActionRouter.parseCommand(commandText)
        when (parsedCommand) {
            is ParsedVoiceCommand.CallContact -> {
                initiateContactCall(parsedCommand.contactQuery, displayTranscript)
                return
            }
            ParsedVoiceCommand.TakeScreenshot -> {
                AndroidActionManager.requestScreenshot(app) { outcome ->
                    applyDeviceOutcome(
                        displayTranscript,
                        outcome,
                        autoListenOnComplete = keepContinuousListening,
                        commandExecLatencyMs = (SystemClock.elapsedRealtime() - execStartedAt).coerceAtLeast(1L)
                    )
                }
                return
            }
            is ParsedVoiceCommand.Flashlight -> {
                val outcome = CompanionActionRouter.executeCommand(app, parsedCommand, bossName)
                if (outcome.actionInfo?.title == "Flashlight") {
                    _uiState.update { current ->
                        current.copy(system = current.system.copy(isFlashlightOn = parsedCommand.enabled))
                    }
                }
                applyDeviceOutcome(
                    displayTranscript,
                    outcome,
                    autoListenOnComplete = keepContinuousListening,
                    commandExecLatencyMs = (SystemClock.elapsedRealtime() - execStartedAt).coerceAtLeast(1L)
                )
                return
            }
            is ParsedVoiceCommand.SetVolume, is ParsedVoiceCommand.StepVolume -> {
                val outcome = CompanionActionRouter.executeCommand(app, parsedCommand, bossName)
                val vol = AndroidActionManager.getMediaVolumePercent(app)
                _uiState.update { current ->
                    current.copy(system = current.system.copy(mediaVolumePercent = vol))
                }
                applyDeviceOutcome(
                    displayTranscript,
                    outcome,
                    autoListenOnComplete = keepContinuousListening,
                    commandExecLatencyMs = (SystemClock.elapsedRealtime() - execStartedAt).coerceAtLeast(1L)
                )
                return
            }
            is ParsedVoiceCommand.OpenCoding -> {
                navigateTo(ActiveHomeDestination.CODING_WORKSPACE)
                selectCodingLanguage(parsedCommand.language)
                onCodingPromptChanged(parsedCommand.prompt)
                applyDeviceOutcome(
                    displayTranscript,
                    CompanionCommandOutcome(
                        "Coding Workspace open kar diya hai! Aap Generate dabakar code bana sakte hain.",
                        AnimeExpression.HAPPY,
                        CompanionActionInfo("Coding Workspace", parsedCommand.language.label)
                    ),
                    autoListenOnComplete = false,
                    commandExecLatencyMs = (SystemClock.elapsedRealtime() - execStartedAt).coerceAtLeast(1L)
                )
                return
            }
            is ParsedVoiceCommand.OpenEntertainment -> {
                openEntertainmentMode(mode = parsedCommand.mode, speakAloud = true)
                return
            }
            ParsedVoiceCommand.OpenDailyCare -> {
                openDailyCareMode()
                return
            }
            is ParsedVoiceCommand.DailyCareCheckIn -> {
                runDailyCareCheckIn(parsedCommand.isMorning)
                return
            }
            is ParsedVoiceCommand.ProposeCareReminder -> {
                proposeCareReminder(parsedCommand.draft, speakPrompt = true)
                return
            }
            is ParsedVoiceCommand.SaveMemoryCandidate -> {
                _uiState.update { it.copy(pendingMemoryFact = parsedCommand.fact) }
            }
            ParsedVoiceCommand.AskYouTubeSongQuery -> {
                val favoriteSong = _uiState.value.companionMemory.favoriteMusic.trim()
                val asksForFavoriteSong =
                    commandText.contains("pasandida", ignoreCase = true) ||
                        commandText.contains("पसंदीदा") ||
                        commandText.contains("favorite", ignoreCase = true) ||
                        commandText.contains("favourite", ignoreCase = true)
                val playFavorite = asksForFavoriteSong && favoriteSong.isNotEmpty()
                val outcome = if (playFavorite) {
                    AndroidActionManager.searchYouTube(
                        context = app,
                        query = favoriteSong,
                        spokenLabel = favoriteSong,
                        isSongRequest = true
                    )
                } else {
                    AndroidActionManager.askWhichYouTubeSongOutcome()
                }
                applyDeviceOutcome(
                    transcript = displayTranscript,
                    outcome = outcome,
                    autoListenOnComplete = if (!playFavorite) _uiState.value.system.hasMicPermission else keepContinuousListening,
                    keepSongPromptOpen = !playFavorite,
                    commandExecLatencyMs = (SystemClock.elapsedRealtime() - execStartedAt).coerceAtLeast(1L)
                )
                return
            }
            null -> Unit
            else -> {
                val outcome = CompanionActionRouter.executeCommand(app, parsedCommand, bossName)
                applyDeviceOutcome(
                    displayTranscript,
                    outcome,
                    autoListenOnComplete = keepContinuousListening,
                    commandExecLatencyMs = (SystemClock.elapsedRealtime() - execStartedAt).coerceAtLeast(1L)
                )
                return
            }
        }

        _uiState.update {
            it.copy(
                isWakeGreeting = false,
                companionAction = null,
                pendingYouTubeSongPrompt = false,
                codeSnippet = null
            )
        }
        submitTranscriptToGemini(displayTranscript, autoListenAfterReply = keepContinuousListening)
    }

    private fun executeGeminiToolCalls(
        toolCalls: List<GeminiToolCall>,
        baseTranscript: String,
        keepContinuousListening: Boolean
    ): CompanionCommandOutcome? {
        var latestOutcome: CompanionCommandOutcome? = null
        val executedLabels = mutableListOf<String>()
        val bossName = _uiState.value.companionMemory.userName

        for (call in toolCalls) {
            val args = call.args
            val outcome: CompanionCommandOutcome? = when (call.name) {
                "execute_android_action" -> {
                    val actionType = args["action_type"].orEmpty().uppercase(Locale.ROOT)
                    when (actionType) {
                        "OPEN_APP" -> {
                            val target = args["app_name"].orEmpty()
                                .ifBlank { args["target"].orEmpty() }
                                .ifBlank { args["query"].orEmpty() }
                            if (target.isNotBlank()) {
                                AppLauncher.launchInstalledApp(app, target, bossName)
                            } else {
                                CompanionCommandOutcome("कौन-सा ऐप खोलना है?", AnimeExpression.HAPPY)
                            }
                        }
                        "PLAY_YOUTUBE_SEARCH", "SEARCH_YOUTUBE" -> {
                            val q = args["query"].orEmpty().trim()
                            val isSong = actionType == "PLAY_YOUTUBE_SEARCH"
                            when {
                                isSong && q.isBlank() -> {
                                    _uiState.update { it.copy(pendingYouTubeSongPrompt = true) }
                                    AndroidActionManager.askWhichYouTubeSongOutcome()
                                }
                                q.isBlank() -> AppLauncher.openYouTubeApp(app, bossName)
                                else -> AndroidActionManager.searchYouTube(
                                    context = app,
                                    query = q,
                                    spokenLabel = q,
                                    isSongRequest = isSong
                                )
                            }
                        }
                        "CALL_CONTACT" -> {
                            val name = args["contact_name"].orEmpty().ifBlank { args["query"].orEmpty() }
                            if (name.isNotBlank()) {
                                initiateContactCall(name, baseTranscript)
                                return null
                            }
                            null
                        }
                        else -> null
                    }
                }
                "search_youtube" -> {
                    val q = args["query"].orEmpty().trim()
                    val intent = args["intent"].orEmpty().uppercase(Locale.ROOT)
                    val isSong = args["is_song_request"]?.equals("true", ignoreCase = true) == true ||
                        intent == "PLAY_YOUTUBE_SEARCH"
                    when {
                        intent == "OPEN_APP" && q.isBlank() -> AndroidActionManager.openYouTube(app, bossName)
                        isSong && q.isBlank() -> {
                            _uiState.update { it.copy(pendingYouTubeSongPrompt = true) }
                            AndroidActionManager.askWhichYouTubeSongOutcome()
                        }
                        q.isBlank() -> AndroidActionManager.openYouTube(app, bossName)
                        else -> AndroidActionManager.searchYouTube(
                            context = app,
                            query = q,
                            spokenLabel = q,
                            isSongRequest = isSong
                        )
                    }
                }
                "control_media" -> {
                    val act = args["action"].orEmpty().lowercase(Locale.ROOT)
                    val q = args["query"].orEmpty()
                    when (act) {
                        "pause" -> AndroidActionManager.controlMediaPlayback(app, MediaControlAction.PAUSE)
                        "play" -> AndroidActionManager.controlMediaPlayback(app, MediaControlAction.PLAY)
                        "next" -> AndroidActionManager.controlMediaPlayback(app, MediaControlAction.NEXT)
                        "previous" -> AndroidActionManager.controlMediaPlayback(app, MediaControlAction.PREVIOUS)
                        "stop" -> AndroidActionManager.controlMediaPlayback(app, MediaControlAction.STOP)
                        "play_query" -> AndroidActionManager.playMusic(app, q.ifBlank { "lofi music" })
                        "open_music_app" -> AndroidActionManager.playMusic(app, q)
                        else -> AndroidActionManager.playMusic(app, q)
                    }
                }
                "call_contact" -> {
                    val name = args["contact_name"].orEmpty()
                    if (name.isNotBlank()) {
                        initiateContactCall(name, baseTranscript)
                        return null
                    }
                    null
                }
                "control_phone" -> {
                    val act = args["action"].orEmpty().lowercase(Locale.ROOT)
                    val target = args["target"].orEmpty()
                    val volPct = args["volume_percent"]?.toIntOrNull()
                    when (act) {
                        "open_app" -> AppLauncher.launchInstalledApp(app, target, bossName)
                        "open_camera" -> AndroidActionManager.openCamera(app, bossName)
                        "open_settings" -> AndroidActionManager.openSystemSettings(app, bossName)
                        "open_wifi" -> AndroidActionManager.openWifiSettings(app)
                        "open_bluetooth" -> AndroidActionManager.openBluetoothSettings(app)
                        "set_volume" -> {
                            val res = AndroidActionManager.setMediaVolumePercent(app, volPct ?: 60)
                            _uiState.update {
                                it.copy(system = it.system.copy(mediaVolumePercent = AndroidActionManager.getMediaVolumePercent(app)))
                            }
                            res
                        }
                        "volume_up" -> {
                            val res = AndroidActionManager.stepMediaVolume(app, true)
                            _uiState.update {
                                it.copy(system = it.system.copy(mediaVolumePercent = AndroidActionManager.getMediaVolumePercent(app)))
                            }
                            res
                        }
                        "volume_down" -> {
                            val res = AndroidActionManager.stepMediaVolume(app, false)
                            _uiState.update {
                                it.copy(system = it.system.copy(mediaVolumePercent = AndroidActionManager.getMediaVolumePercent(app)))
                            }
                            res
                        }
                        "flashlight_on" -> {
                            val res = AndroidActionManager.setFlashlight(app, true)
                            if (res.actionInfo?.title == "Flashlight") {
                                _uiState.update { it.copy(system = it.system.copy(isFlashlightOn = true)) }
                            }
                            res
                        }
                        "flashlight_off" -> {
                            val res = AndroidActionManager.setFlashlight(app, false)
                            if (res.actionInfo?.title == "Flashlight") {
                                _uiState.update { it.copy(system = it.system.copy(isFlashlightOn = false)) }
                            }
                            res
                        }
                        "take_screenshot" -> {
                            AndroidActionManager.requestScreenshot(app) { shotOutcome ->
                                applyDeviceOutcome(baseTranscript, shotOutcome, autoListenOnComplete = keepContinuousListening)
                            }
                            return null
                        }
                        "go_home" -> AndroidActionManager.performAccessibilityNavigation(AccessibilityService.GLOBAL_ACTION_HOME, "Home")
                        "go_back" -> AndroidActionManager.performAccessibilityNavigation(AccessibilityService.GLOBAL_ACTION_BACK, "Back")
                        else -> null
                    }
                }
                "open_entertainment_mode" -> {
                    val rawAct = args["activity"].orEmpty().uppercase(Locale.ROOT)
                    val mode = EntertainmentMode.entries.firstOrNull { it.name == rawAct }
                    openEntertainmentMode(mode = mode, speakAloud = true)
                    return null
                }
                "open_coding_assistant" -> {
                    val langRaw = args["language"].orEmpty().uppercase(Locale.ROOT)
                    val lang = CodingLanguageOption.entries.firstOrNull { it.name == langRaw }
                        ?: CodingLanguageOption.KOTLIN
                    val task = args["task_prompt"].orEmpty()
                    navigateTo(ActiveHomeDestination.CODING_WORKSPACE)
                    selectCodingLanguage(lang)
                    if (task.isNotBlank()) onCodingPromptChanged(task)
                    CompanionCommandOutcome(
                        spokenReply = "Coding Workspace open kar diya hai (${lang.label}).",
                        expression = AnimeExpression.HAPPY,
                        actionInfo = CompanionActionInfo("Coding Workspace", lang.label)
                    )
                }
                "save_user_preference" -> {
                    val fact = args["preference_fact"].orEmpty().trim().take(140)
                    if (fact.isNotEmpty()) {
                        _uiState.update { it.copy(pendingMemoryFact = fact) }
                        CompanionCommandOutcome(
                            spokenReply = "Kya main aapki memory me yeh preference save kar loon: $fact?",
                            expression = AnimeExpression.HAPPY,
                            pendingMemoryFact = fact
                        )
                    } else null
                }
                "schedule_daily_care_reminder" -> {
                    val typeName = args["care_type"].orEmpty().uppercase(Locale.ROOT)
                    val careType = CareReminderType.entries.firstOrNull { it.name == typeName }
                        ?: CareReminderType.MOTIVATION
                    val title = args["title"].orEmpty().ifBlank { careType.defaultTitle }
                    val timeLabel = DailyCareStore.normalizeTimeLabel(
                        args["time_hhmm"].orEmpty(),
                        careType.defaultTime
                    )
                    val dateLabel = args["date_mmdd"].orEmpty().trim()
                    val repeatMins = args["repeat_minutes"]?.toIntOrNull()?.coerceIn(0, 1440) ?: 0
                    val draft = PendingReminderConfirmation(
                        type = careType,
                        title = title,
                        message = careType.defaultMessage,
                        timeLabel = timeLabel,
                        dateLabel = dateLabel,
                        repeatMinutes = repeatMins
                    )
                    _uiState.update { current ->
                        current.copy(
                            dailyCare = current.dailyCare.copy(pendingConfirmation = draft)
                        )
                    }
                    CompanionCommandOutcome(
                        spokenReply = "Kya main \"$title\" ka Daily Care reminder aur notification set kar doon?",
                        expression = AnimeExpression.CARING,
                        actionInfo = CompanionActionInfo("Confirm Reminder", title)
                    )
                }
                else -> null
            }

            if (outcome != null) {
                latestOutcome = outcome
                outcome.actionInfo?.let { executedLabels.add("${it.title}: ${it.subtitle}") }
            }
        }

        return latestOutcome?.copy(
            actionInfo = if (executedLabels.size > 1) {
                CompanionActionInfo("Multi-Step Done", executedLabels.joinToString(" · "))
            } else {
                latestOutcome.actionInfo
            }
        )
    }

    // --- Coding Workspace Actions ---

    private suspend fun refreshWorkspaceFilesAndOpenStarter() {
        val files = withContext(Dispatchers.IO) {
            CodingWorkspaceManager.seedStarterFilesIfEmpty(workspaceRoot)
            CodingWorkspaceManager.listWorkspaceFiles(workspaceRoot)
        }
        val activePath = _uiState.value.coding.activeFilePath.takeIf { path ->
            files.any { it.relativePath == path }
        } ?: files.firstOrNull()?.relativePath.orEmpty()

        val content = if (activePath.isNotEmpty()) {
            withContext(Dispatchers.IO) {
                CodingWorkspaceManager.readFile(workspaceRoot, activePath).orEmpty()
            }
        } else {
            ""
        }

        _uiState.update { current ->
            current.copy(
                coding = current.coding.copy(
                    files = files,
                    activeFilePath = activePath,
                    editorContent = content
                )
            )
        }
    }

    fun selectCodingLanguage(option: CodingLanguageOption) {
        _uiState.update { current ->
            current.copy(coding = current.coding.copy(selectedLanguage = option))
        }
    }

    fun onCodingPromptChanged(value: String) {
        _uiState.update { current ->
            current.copy(coding = current.coding.copy(promptInput = value))
        }
    }

    fun onCodingErrorChanged(value: String) {
        _uiState.update { current ->
            current.copy(coding = current.coding.copy(errorInput = value))
        }
    }

    fun onCodingEditorChanged(value: String) {
        _uiState.update { current ->
            current.copy(coding = current.coding.copy(editorContent = value))
        }
    }

    fun openWorkspaceFile(relativePath: String) {
        scope.launch {
            val content = withContext(Dispatchers.IO) {
                CodingWorkspaceManager.readFile(workspaceRoot, relativePath)
            }
            if (content == null) {
                _uiState.update { current ->
                    current.copy(
                        coding = current.coding.copy(statusMessage = "Unable to open $relativePath")
                    )
                }
                return@launch
            }
            _uiState.update { current ->
                current.copy(
                    coding = current.coding.copy(
                        activeFilePath = relativePath,
                        editorContent = content,
                        statusMessage = "Opened $relativePath"
                    )
                )
            }
        }
    }

    fun createNewWorkspaceFile(relativePath: String) {
        val safePath = CodingWorkspaceManager.sanitizeRelativePath(relativePath)
        if (safePath == null) {
            _uiState.update { current ->
                current.copy(coding = current.coding.copy(statusMessage = "Invalid file path."))
            }
            return
        }
        val starter = "// Created in ZOYA AI Coding Workspace\n"
        attemptWriteFiles(mapOf(safePath to starter), allowOverwrite = false, statusPrefix = "Created $safePath")
    }

    fun saveEditorToWorkspace() {
        val coding = _uiState.value.coding
        val targetPath = coding.activeFilePath.ifBlank { coding.selectedLanguage.defaultFilePath }
        attemptWriteFiles(
            files = mapOf(targetPath to coding.editorContent),
            allowOverwrite = true,
            statusPrefix = "Saved $targetPath"
        )
    }

    fun deleteWorkspaceFile(relativePath: String) {
        scope.launch {
            val deleted = withContext(Dispatchers.IO) {
                CodingWorkspaceManager.deleteFile(workspaceRoot, relativePath)
            }
            refreshWorkspaceFilesAndOpenStarter()
            _uiState.update { current ->
                current.copy(
                    coding = current.coding.copy(
                        statusMessage = if (deleted) "Deleted $relativePath" else "Could not delete $relativePath"
                    )
                )
            }
        }
    }

    fun generateOfflineScaffold() {
        val option = _uiState.value.coding.selectedLanguage
        val (explanation, scaffoldFiles) = CodingWorkspaceManager.buildOfflineScaffold(option)
        _uiState.update { current ->
            current.copy(
                coding = current.coding.copy(
                    explanationText = explanation,
                    generatedPreview = scaffoldFiles.entries.joinToString("\n\n") { (p, c) -> "// $p\n$c" }
                )
            )
        }
        attemptWriteFiles(scaffoldFiles, allowOverwrite = false, statusPrefix = explanation)
    }

    fun generateCodingSolution(isDebugMode: Boolean = false) {
        val coding = _uiState.value.coding
        if (coding.isGenerating) return

        val task = if (isDebugMode && coding.promptInput.isBlank()) {
            "Diagnose this error, explain root cause, and provide corrected file(s)."
        } else {
            coding.promptInput.trim()
        }
        if (task.isBlank() && coding.errorInput.isBlank()) {
            _uiState.update { current ->
                current.copy(
                    coding = current.coding.copy(statusMessage = "Enter a coding request or paste an error to debug.")
                )
            }
            return
        }

        val credentials = currentRuntimeCredentials()
        _uiState.update { current ->
            current.copy(
                coding = current.coding.copy(
                    isGenerating = true,
                    statusMessage = "Gemini generating ${coding.selectedLanguage.label} solution..."
                )
            )
        }

        val payload = GeminiPayloadCodec.buildCodingRequestJson(
            languageOption = coding.selectedLanguage,
            taskPrompt = task,
            errorText = coding.errorInput,
            currentFilePath = coding.activeFilePath,
            currentFileContent = coding.editorContent
        )

        scope.launch {
            val result = geminiClient.generateCodingSolution(credentials, payload)
            result.fold(
                onSuccess = { raw ->
                    val updatedUsage = secureApiStore.incrementUsageCount()
                    val parsed = CodingWorkspaceManager.parseAiCodingResponse(raw, coding.selectedLanguage)
                    val previewText = if (parsed.files.isNotEmpty()) {
                        parsed.files.entries.joinToString("\n\n") { (path, body) -> "// $path\n$body" }
                    } else {
                        raw
                    }
                    _uiState.update { current ->
                        current.copy(
                            apiSettings = current.apiSettings.copy(config = updatedUsage),
                            coding = current.coding.copy(
                                isGenerating = false,
                                explanationText = parsed.explanation.ifBlank { "Solution ready." },
                                generatedPreview = previewText
                            )
                        )
                    }
                    if (parsed.files.isNotEmpty()) {
                        attemptWriteFiles(
                            files = parsed.files,
                            allowOverwrite = false,
                            statusPrefix = "Generated ${parsed.files.size} file(s) in zoya_workspace"
                        )
                    } else {
                        _uiState.update { current ->
                            current.copy(
                                coding = current.coding.copy(statusMessage = "Explanation generated.")
                            )
                        }
                    }
                },
                onFailure = { error ->
                    val safeMsg = ApiKeySecurityUtils.redactSecrets(
                        error.message ?: "Failed to generate coding solution.",
                        credentials.apiKey
                    )
                    _uiState.update { current ->
                        current.copy(
                            coding = current.coding.copy(
                                isGenerating = false,
                                statusMessage = safeMsg
                            )
                        )
                    }
                }
            )
        }
    }

    private fun attemptWriteFiles(
        files: Map<String, String>,
        allowOverwrite: Boolean,
        statusPrefix: String
    ) {
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                CodingWorkspaceManager.writeFilesSafely(workspaceRoot, files, allowOverwrite)
            }
            when (outcome) {
                is WorkspaceWriteOutcome.Written -> {
                    val refreshedFiles = withContext(Dispatchers.IO) {
                        CodingWorkspaceManager.listWorkspaceFiles(workspaceRoot)
                    }
                    val firstContent = files[outcome.relativePath]
                        ?: withContext(Dispatchers.IO) {
                            CodingWorkspaceManager.readFile(workspaceRoot, outcome.relativePath).orEmpty()
                        }
                    _uiState.update { current ->
                        current.copy(
                            coding = current.coding.copy(
                                files = refreshedFiles,
                                activeFilePath = outcome.relativePath,
                                editorContent = firstContent,
                                pendingFilesToWrite = emptyMap(),
                                pendingOverwritePaths = emptyList(),
                                statusMessage = statusPrefix
                            )
                        )
                    }
                }
                is WorkspaceWriteOutcome.OverwriteConfirmationNeeded -> {
                    _uiState.update { current ->
                        current.copy(
                            coding = current.coding.copy(
                                pendingFilesToWrite = files,
                                pendingOverwritePaths = outcome.existingPaths,
                                statusMessage = "Overwrite confirmation required for ${outcome.existingPaths.joinToString(", ")}"
                            )
                        )
                    }
                }
                is WorkspaceWriteOutcome.Rejected -> {
                    _uiState.update { current ->
                        current.copy(
                            coding = current.coding.copy(
                                pendingFilesToWrite = emptyMap(),
                                pendingOverwritePaths = emptyList(),
                                statusMessage = outcome.reason
                            )
                        )
                    }
                }
            }
        }
    }

    fun confirmPendingOverwrites() {
        val pending = _uiState.value.coding.pendingFilesToWrite
        if (pending.isEmpty()) return
        attemptWriteFiles(pending, allowOverwrite = true, statusPrefix = "Updated ${pending.size} file(s)")
    }

    fun cancelPendingOverwrites() {
        _uiState.update { current ->
            current.copy(
                coding = current.coding.copy(
                    pendingFilesToWrite = emptyMap(),
                    pendingOverwritePaths = emptyList(),
                    statusMessage = "Overwrite cancelled. Existing files preserved."
                )
            )
        }
    }

    // --- Entertainment Mode (Jokes, Stories, Riddles, GK Quiz, Voice Games, Motivation) ---

    fun openEntertainmentMode(mode: EntertainmentMode? = null, speakAloud: Boolean = true) {
        val targetMode = mode ?: _uiState.value.entertainment.selectedMode
        navigateTo(ActiveHomeDestination.ENTERTAINMENT)
        loadEntertainmentRound(targetMode, speakAloud = speakAloud)
    }

    fun selectEntertainmentMode(mode: EntertainmentMode) {
        loadEntertainmentRound(mode, speakAloud = true)
    }

    fun selectVoiceGameType(gameType: VoiceGameType) {
        _uiState.update { current ->
            current.copy(
                entertainment = current.entertainment.copy(
                    selectedMode = EntertainmentMode.VOICE_GAMES,
                    voiceGameType = gameType,
                    wordChainLastWord = "Zoya",
                    usedWords = listOf("zoya")
                )
            )
        }
        loadEntertainmentRound(EntertainmentMode.VOICE_GAMES, speakAloud = true)
    }

    fun nextEntertainmentRound(speakAloud: Boolean = true) {
        loadEntertainmentRound(_uiState.value.entertainment.selectedMode, speakAloud = speakAloud)
    }

    private fun loadEntertainmentRound(mode: EntertainmentMode, speakAloud: Boolean) {
        val currentEnt = _uiState.value.entertainment
        val nextRound = currentEnt.roundNumber + 1
        val voiceType = currentEnt.voiceGameType
        val activeLang = _uiState.value.language

        if (mode == EntertainmentMode.VOICE_GAMES && voiceType == VoiceGameType.WORD_CHAIN) {
            val item = EntertainmentEngine.getOfflineFallback(mode, voiceType, activeLang, nextRound)
            applyEntertainmentItem(mode, voiceType, nextRound, item, speakAloud, resetWordChain = true)
            return
        }

        val credentials = currentRuntimeCredentials()
        val hasCreds = (credentials.provider == AiProvider.GOOGLE_GEMINI && credentials.apiKey.isNotBlank()) ||
            (credentials.provider == AiProvider.CUSTOM_PROXY && credentials.customEndpointUrl.isNotBlank())

        if (!hasCreds) {
            val fallback = EntertainmentEngine.getOfflineFallback(mode, voiceType, activeLang, nextRound - 1)
            applyEntertainmentItem(mode, voiceType, nextRound, fallback, speakAloud)
            return
        }

        _uiState.update { current ->
            current.copy(
                entertainment = current.entertainment.copy(
                    selectedMode = mode,
                    isLoading = true,
                    feedbackText = "Zoya kuch mazedaar taiyar kar rahi hai..."
                )
            )
        }

        val payload = EntertainmentEngine.buildGeminiEntertainmentPayload(
            mode = mode,
            voiceGameType = voiceType,
            language = activeLang,
            roundNumber = nextRound
        )

        scope.launch {
            val result = geminiClient.generateStructuredText(credentials, payload)
            val resolvedItem = result.getOrNull()
                ?.let { EntertainmentEngine.parseGeminiEntertainmentResponse(it, mode) }
                ?: EntertainmentEngine.getOfflineFallback(mode, voiceType, activeLang, nextRound - 1)

            if (result.isSuccess) {
                val updatedConfig = secureApiStore.incrementUsageCount()
                _uiState.update { current ->
                    current.copy(apiSettings = current.apiSettings.copy(config = updatedConfig))
                }
            }
            applyEntertainmentItem(mode, voiceType, nextRound, resolvedItem, speakAloud)
        }
    }

    private fun applyEntertainmentItem(
        mode: EntertainmentMode,
        voiceGameType: VoiceGameType,
        roundNumber: Int,
        item: com.zoya.ai.data.EntertainmentContentItem,
        speakAloud: Boolean,
        resetWordChain: Boolean = false
    ) {
        val expr = when (mode) {
            EntertainmentMode.JOKES -> AnimeExpression.PLAYFUL
            EntertainmentMode.MOTIVATION -> AnimeExpression.CARING
            EntertainmentMode.GK_QUIZ, EntertainmentMode.RIDDLES, EntertainmentMode.VOICE_GAMES -> AnimeExpression.HAPPY
            EntertainmentMode.STORIES -> AnimeExpression.HAPPY
        }

        _uiState.update { current ->
            current.copy(
                expression = expr,
                assistantReply = item.body,
                hasPlayableReply = true,
                companionAction = CompanionActionInfo("Entertainment", mode.label),
                entertainment = current.entertainment.copy(
                    selectedMode = mode,
                    voiceGameType = voiceGameType,
                    promptTitle = item.title,
                    promptText = item.body,
                    options = item.options,
                    expectedAnswer = item.answer,
                    hintText = item.hint,
                    explanationText = item.explanation,
                    isHintRevealed = false,
                    isAnswerRevealed = false,
                    feedbackText = "",
                    roundNumber = roundNumber,
                    wordChainLastWord = if (resetWordChain) "Zoya" else current.entertainment.wordChainLastWord,
                    usedWords = if (resetWordChain) listOf("zoya") else current.entertainment.usedWords,
                    isLoading = false,
                    sourceLabel = item.sourceLabel
                )
            )
        }

        if (speakAloud) {
            val shouldContinueVoiceGame = (mode == EntertainmentMode.RIDDLES ||
                mode == EntertainmentMode.GK_QUIZ ||
                mode == EntertainmentMode.VOICE_GAMES) &&
                _uiState.value.system.isContinuousConversation
            speakReply(
                reply = item.body,
                language = _uiState.value.language,
                isTestPreview = false,
                autoListenOnComplete = shouldContinueVoiceGame
            )
        }
    }

    fun submitEntertainmentAnswer(rawAnswer: String) {
        val ent = _uiState.value.entertainment
        val clean = rawAnswer.trim()
        if (clean.isEmpty()) return

        if (ent.selectedMode == EntertainmentMode.VOICE_GAMES && ent.voiceGameType == VoiceGameType.WORD_CHAIN) {
            val outcome = EntertainmentEngine.evaluateWordChainTurn(
                userInput = clean,
                lastWord = ent.wordChainLastWord,
                usedWords = ent.usedWords
            )
            val newLast = outcome.zoyaReplyWord ?: ent.wordChainLastWord
            val nextUsed = if (outcome.accepted) {
                buildList {
                    addAll(ent.usedWords)
                    add(clean.lowercase(Locale.ROOT).split(Regex("\\s+")).first())
                    outcome.zoyaReplyWord?.let { add(it.lowercase(Locale.ROOT)) }
                }.distinct()
            } else {
                ent.usedWords
            }

            _uiState.update { current ->
                current.copy(
                    expression = if (outcome.accepted) AnimeExpression.CELEBRATING else AnimeExpression.PLAYFUL,
                    userTranscript = clean,
                    assistantReply = outcome.spokenFeedback,
                    hasPlayableReply = true,
                    entertainment = current.entertainment.copy(
                        feedbackText = outcome.spokenFeedback,
                        score = current.entertainment.score + outcome.pointsAwarded,
                        streak = if (outcome.accepted) current.entertainment.streak + 1 else current.entertainment.streak,
                        wordChainLastWord = newLast,
                        usedWords = nextUsed
                    )
                )
            }
            speakReply(
                reply = outcome.spokenFeedback,
                language = _uiState.value.language,
                isTestPreview = false,
                autoListenOnComplete = _uiState.value.system.isContinuousConversation
            )
            return
        }

        val eval = EntertainmentEngine.evaluateAnswer(
            userResponse = clean,
            expectedAnswer = ent.expectedAnswer,
            options = ent.options,
            explanation = ent.explanationText
        )

        _uiState.update { current ->
            current.copy(
                expression = if (eval.isCorrect) AnimeExpression.CELEBRATING else AnimeExpression.CARING,
                userTranscript = clean,
                assistantReply = eval.feedbackReply,
                hasPlayableReply = true,
                entertainment = current.entertainment.copy(
                    isAnswerRevealed = eval.isCorrect || current.entertainment.isAnswerRevealed,
                    feedbackText = eval.feedbackReply,
                    score = current.entertainment.score + eval.pointsAwarded,
                    streak = if (eval.isCorrect) current.entertainment.streak + 1 else 0
                )
            )
        }

        speakReply(
            reply = eval.feedbackReply,
            language = _uiState.value.language,
            isTestPreview = false,
            autoListenOnComplete = _uiState.value.system.isContinuousConversation
        )
    }

    fun revealEntertainmentHint() {
        val hint = _uiState.value.entertainment.hintText.ifBlank {
            "Thoda sochiye, jawab bilkul aasaan hai!"
        }
        _uiState.update { current ->
            current.copy(
                expression = AnimeExpression.PLAYFUL,
                assistantReply = "Hint: $hint",
                hasPlayableReply = true,
                entertainment = current.entertainment.copy(
                    isHintRevealed = true,
                    feedbackText = "Hint: $hint"
                )
            )
        }
        speakReply("Hint: $hint", _uiState.value.language, isTestPreview = false)
    }

    fun revealEntertainmentAnswer() {
        val ent = _uiState.value.entertainment
        val ans = ent.expectedAnswer.ifBlank { "Is activity me koi fixed answer nahi hai." }
        val full = buildString {
            append("Sahi jawab hai: $ans.")
            if (ent.explanationText.isNotBlank()) append(" ${ent.explanationText}")
        }
        _uiState.update { current ->
            current.copy(
                expression = AnimeExpression.HAPPY,
                assistantReply = full,
                hasPlayableReply = true,
                entertainment = current.entertainment.copy(
                    isAnswerRevealed = true,
                    feedbackText = full,
                    streak = 0
                )
            )
        }
        speakReply(full, _uiState.value.language, isTestPreview = false)
    }

    fun speakCurrentEntertainmentPrompt() {
        val text = _uiState.value.entertainment.promptText
        if (text.isNotBlank()) {
            speakReply(text, _uiState.value.language, isTestPreview = false)
        }
    }

    // --- Daily Care Mode (Morning/Evening check-in, Water/Breaks, Study/Work, Birthdays, Motivation) ---

    fun openDailyCareMode() {
        navigateTo(ActiveHomeDestination.DAILY_CARE)
        val reply = "Daily Care khol diya hai. Yahan hum morning check-in, paani break, study ya birthday reminders set kar sakte hain."
        _uiState.update { current ->
            current.copy(
                assistantReply = reply,
                expression = AnimeExpression.CARING,
                hasPlayableReply = true,
                companionAction = CompanionActionInfo("Daily Care", "Ready")
            )
        }
        speakReply(reply, _uiState.value.language, isTestPreview = false, autoListenOnComplete = false)
    }

    fun runDailyCareCheckIn(isMorning: Boolean) {
        val name = _uiState.value.companionMemory.userName.ifBlank { "Rehan Boss" }
        val reply = if (isMorning) {
            "Good morning $name! Aaj ka din achha rahe. Ek glass paani bhi pee lijiye aur apna khayal rakhiye. 😊"
        } else {
            "Arey $name! Aaj aapka din kaisa raha? Aapne khana khaya ya nahi?"
        }
        _uiState.update { current ->
            current.copy(
                expression = AnimeExpression.CARING,
                assistantReply = reply,
                hasPlayableReply = true,
                companionAction = CompanionActionInfo("Daily Check-In", if (isMorning) "Morning" else "Evening")
            )
        }
        speakReply(
            reply = reply,
            language = _uiState.value.language,
            isTestPreview = false,
            autoListenOnComplete = _uiState.value.system.hasMicPermission
        )
    }

    fun speakDailyCareMotivation() {
        val quotes = listOf(
            "Chhote steps bhi badi progress banate hain. Apne pace par aage badho, main tumhare saath hoon!",
            "Agar aaj ka din thoda tough lag raha hai toh koi baat nahi—thoda aaram karo, phir fresh energy ke saath try karna.",
            "Tum apni mehnat se bahut aage jaoge! Khud par bharosa rakho aur thoda paani zaroor pee lena."
        )
        val selected = quotes[(System.currentTimeMillis() / 1000L).toInt().mod(quotes.size)]
        _uiState.update { current ->
            current.copy(
                expression = AnimeExpression.CARING,
                assistantReply = selected,
                hasPlayableReply = true,
                dailyCare = current.dailyCare.copy(motivationQuote = selected)
            )
        }
        speakReply(selected, _uiState.value.language, isTestPreview = false, autoListenOnComplete = false)
    }

    fun proposeCareReminder(draft: PendingReminderConfirmation, speakPrompt: Boolean = true) {
        val timingLabel = when {
            draft.repeatMinutes > 0 -> "har ${draft.repeatMinutes} minute"
            draft.dateLabel.isNotBlank() -> "${draft.dateLabel} ko ${draft.timeLabel} par"
            else -> "roz ${draft.timeLabel} par"
        }
        val prompt = "Kya main \"${draft.title}\" ($timingLabel) ke liye reminder aur notification set kar doon? Haan ya Nahi batao."
        _uiState.update { current ->
            current.copy(
                expression = AnimeExpression.CARING,
                assistantReply = prompt,
                hasPlayableReply = true,
                companionAction = CompanionActionInfo("Confirm Reminder", draft.title),
                dailyCare = current.dailyCare.copy(
                    pendingConfirmation = draft,
                    statusMessage = "Waiting for your permission before scheduling notification..."
                )
            )
        }
        if (speakPrompt) {
            speakReply(
                reply = prompt,
                language = _uiState.value.language,
                isTestPreview = false,
                autoListenOnComplete = _uiState.value.system.hasMicPermission
            )
        }
    }

    fun confirmPendingReminder(
        hasNotificationPermission: Boolean,
        requestNotificationPermission: () -> Unit
    ) {
        val draft = _uiState.value.dailyCare.pendingConfirmation ?: return
        if (!hasNotificationPermission) {
            requestNotificationPermission()
        }
        val (savedReminder, updatedList) = dailyCareStore.addOrUpdateConfirmedReminder(
            type = draft.type,
            title = draft.title,
            message = draft.message,
            timeLabel = draft.timeLabel,
            dateLabel = draft.dateLabel,
            repeatMinutes = draft.repeatMinutes
        )
        val outcome = DailyCareScheduler.scheduleReminder(app, savedReminder)
        val reply = if (outcome.scheduled) {
            "Done! Maine \"${savedReminder.title}\" ka reminder set kar diya hai."
        } else {
            "Reminder list me save ho gaya hai, lekin ${outcome.message}"
        }
        _uiState.update { current ->
            current.copy(
                expression = AnimeExpression.HAPPY,
                assistantReply = reply,
                hasPlayableReply = true,
                companionAction = CompanionActionInfo("Daily Care", savedReminder.title),
                dailyCare = current.dailyCare.copy(
                    reminders = updatedList,
                    pendingConfirmation = null,
                    statusMessage = outcome.message
                )
            )
        }
        speakReply(reply, _uiState.value.language, isTestPreview = false, autoListenOnComplete = false)
    }

    fun cancelPendingReminder() {
        val reply = "Theek hai, maine woh reminder schedule nahi kiya."
        _uiState.update { current ->
            current.copy(
                expression = AnimeExpression.HAPPY,
                assistantReply = reply,
                hasPlayableReply = true,
                dailyCare = current.dailyCare.copy(
                    pendingConfirmation = null,
                    statusMessage = "Reminder cancelled per your choice."
                )
            )
        }
        speakReply(reply, _uiState.value.language, isTestPreview = false, autoListenOnComplete = false)
    }

    fun toggleCareReminder(id: String, enabled: Boolean) {
        val (target, list) = dailyCareStore.setReminderEnabled(id, enabled)
        val statusMsg = if (target != null) {
            if (enabled) DailyCareScheduler.scheduleReminder(app, target).message
            else {
                DailyCareScheduler.cancelReminder(app, target.id)
                "Paused \"${target.title}\"."
            }
        } else {
            "Updated reminders."
        }
        _uiState.update { current ->
            current.copy(
                dailyCare = current.dailyCare.copy(reminders = list, statusMessage = statusMsg)
            )
        }
    }

    fun deleteCareReminder(id: String) {
        DailyCareScheduler.cancelReminder(app, id)
        val updated = dailyCareStore.removeReminder(id)
        _uiState.update { current ->
            current.copy(
                dailyCare = current.dailyCare.copy(
                    reminders = updated,
                    statusMessage = "Reminder removed."
                )
            )
        }
    }

    // --- Companion Memory Controls ---

    fun setMemoryPermissionEnabled(enabled: Boolean) {
        val updated = companionMemoryStore.setMemoryEnabled(enabled)
        _uiState.update {
            it.copy(
                companionMemory = updated,
                statusDetail = if (enabled) "Preference memory enabled" else "Preference memory paused"
            )
        }
    }

    fun setWakeGreetingEnabled(enabled: Boolean) {
        val updated = companionMemoryStore.setWakeGreetingEnabled(enabled)
        _uiState.update {
            it.copy(
                companionMemory = updated,
                statusDetail = if (enabled) "Wake-up greeting enabled" else "Wake-up greeting disabled"
            )
        }
    }

    fun updateCompanionProfile(userName: String, favoriteMusic: String, codingFocus: String) {
        val updated = companionMemoryStore.updateProfileFields(userName, favoriteMusic, codingFocus)
        _uiState.update { it.copy(companionMemory = updated) }
    }

    fun approveMemoryNote(fact: String) {
        val updated = companionMemoryStore.addApprovedNote(fact)
        _uiState.update {
            it.copy(
                companionMemory = updated,
                pendingMemoryFact = null,
                expression = AnimeExpression.HAPPY,
                statusDetail = "Saved to companion memory"
            )
        }
    }

    fun dismissPendingMemory() {
        _uiState.update { it.copy(pendingMemoryFact = null) }
    }

    fun removeMemoryNote(index: Int) {
        val updated = companionMemoryStore.removeNoteAt(index)
        _uiState.update { it.copy(companionMemory = updated) }
    }

    fun clearAllCompanionMemories() {
        val updated = companionMemoryStore.clearAllMemories()
        _uiState.update {
            it.copy(
                companionMemory = updated,
                pendingMemoryFact = null,
                statusDetail = "Companion memories cleared"
            )
        }
    }

    fun resetConversation() {
        cancelWakeActivation()
        cancelContinuousInactivityWatchdog()
        cancelActiveGeminiRequest()
        cancelRateLimitCooldown()
        stopSpeechEnvelope()
        speechRecognizer.cancel()
        voiceManager.stop()
        val preservedSettings = voiceManager.getCurrentSettings()
        conversationHistory.clear()
        continuousTurnsCount = 0
        continuousSilenceRetries = 0
        continuousBusyRetries = 0
        lastTranscriptNorm = ""
        lastTranscriptAtMs = 0L
        lastCompanionGreetingText = ""
        companionGreetingRotationIndex = 0
        val bossName = _uiState.value.companionMemory.userName.trim().ifBlank { "Rehan Boss" }
        val (freshWelcome, freshExpr) = buildActiveCheckInPrompt(
            bossName = bossName,
            hourOfDay = Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
            hadPriorConversation = false,
            lastInitiated = lastActiveInitiationLine
        )
        lastActiveInitiationLine = freshWelcome
        lastActiveInitiationAtMs = System.currentTimeMillis()
        conversationHistory.add(ConversationTurn("model", freshWelcome))
        _uiState.update { current ->
            val next = current.copy(
                state = ZoyaState.IDLE,
                expression = freshExpr,
                voiceSettings = preservedSettings,
                pendingVoiceChange = null,
                isTestingVoice = false,
                isWakeGreeting = false,
                audioLevel = 0f,
                userTranscript = "",
                assistantReply = freshWelcome,
                hasPlayableReply = true,
                pendingMemoryFact = null,
                pendingCall = null,
                pendingYouTubeSongPrompt = false,
                codeSnippet = null,
                companionAction = null,
                statusDetail = if (current.system.isWakeServiceRunning) {
                    "Listening for Hey Zoya"
                } else {
                    "Standby"
                },
                system = current.system.copy(isContinuousConversation = false),
                dailyCare = current.dailyCare.copy(pendingConfirmation = null),
                debug = ZoyaDebugTelemetry(
                    micStatus = current.debug.micStatus,
                    recordingStatus = "Idle",
                    transcriptionResult = "Cleared",
                    geminiResponse = "Cleared",
                    ttsStatus = current.debug.ttsStatus,
                    playbackStatus = "Idle"
                )
            )
            next.copy(system = next.system.copy(handsFreePhase = resolveListeningPhase(next)))
        }
    }

    fun onPermissionDenied() {
        _uiState.update { current ->
            val next = current.copy(
                state = ZoyaState.ERROR,
                isWakeGreeting = false,
                statusDetail = "Microphone permission is required for hands-free listening.",
                system = current.system.copy(isContinuousConversation = false),
                debug = current.debug.copy(
                    micStatus = "Permission Denied",
                    recordingStatus = "Failed (Permission Denied)"
                )
            )
            next.copy(system = next.system.copy(handsFreePhase = resolveListeningPhase(next)))
        }
    }

    private fun armContinuousInactivityWatchdog() {
        cancelContinuousInactivityWatchdog()
        if (!_uiState.value.system.isContinuousConversation) return
        continuousInactivityJob = scope.launch {
            delay(CONTINUOUS_INACTIVITY_TIMEOUT_MS)
            val current = _uiState.value
            if (current.state == ZoyaState.LISTENING && current.system.isContinuousConversation) {
                returnToHandsFreeStandby(
                    recordingStatus = "Standby after inactivity timeout",
                    transcriptDebug = "No voice activity for ${CONTINUOUS_INACTIVITY_TIMEOUT_MS / 1000L}s"
                )
            }
        }
    }

    private fun returnToHandsFreeStandby(recordingStatus: String, transcriptDebug: String) {
        cancelContinuousInactivityWatchdog()
        speechRecognizer.cancel()
        continuousTurnsCount = 0
        continuousSilenceRetries = 0
        continuousBusyRetries = 0
        val standby = _uiState.value.system.standbyMode
        if (standby == StandbyMode.MANUAL_IDLE && _uiState.value.system.isWakeServiceRunning) {
            stopWakeWordServiceExplicitly("Returned to manual standby")
        }
        _uiState.update { current ->
            val next = current.copy(
                state = ZoyaState.IDLE,
                isWakeGreeting = false,
                audioLevel = 0f,
                statusDetail = if (standby == StandbyMode.WAKE_STANDBY && current.system.isWakeServiceRunning) {
                    "Listening for Hey Zoya"
                } else {
                    "Standby"
                },
                system = current.system.copy(isContinuousConversation = false),
                debug = current.debug.copy(
                    recordingStatus = recordingStatus,
                    transcriptionResult = transcriptDebug
                )
            )
            next.copy(system = next.system.copy(handsFreePhase = resolveListeningPhase(next)))
        }
    }

    private fun startListening() {
        cancelWakeActivation()
        cancelContinuousInactivityWatchdog()
        cancelActiveGeminiRequest()
        voiceManager.stop()
        val isContinuous = _uiState.value.system.isContinuousConversation
        _uiState.update { current ->
            val next = current.copy(
                state = ZoyaState.LISTENING,
                isTestingVoice = false,
                isWakeGreeting = false,
                audioLevel = 0.15f,
                statusDetail = if (isContinuous) {
                    "Listening to command (${current.language.displayName})"
                } else {
                    "Listening to command..."
                },
                debug = current.debug.copy(
                    micStatus = "Active",
                    recordingStatus = "Initializing SpeechRecognizer",
                    playbackStatus = "Idle"
                )
            )
            next.copy(system = next.system.copy(handsFreePhase = resolveListeningPhase(next)))
        }
        if (isContinuous) {
            armContinuousInactivityWatchdog()
        }

        speechRecognizer.startListening(
            language = _uiState.value.language,
            onReady = {
                if (_uiState.value.system.isContinuousConversation) {
                    armContinuousInactivityWatchdog()
                }
                _uiState.update { current ->
                    val next = current.copy(
                        statusDetail = if (current.system.isContinuousConversation) {
                            "Listening to command · Say \"Stop Zoya\" when done"
                        } else {
                            "Listening to command..."
                        },
                        debug = current.debug.copy(recordingStatus = "Recording Speech")
                    )
                    next.copy(system = next.system.copy(handsFreePhase = resolveListeningPhase(next)))
                }
            },
            onRmsNormalized = { level ->
                if (level > 0.28f && _uiState.value.system.isContinuousConversation) {
                    armContinuousInactivityWatchdog()
                }
                _uiState.update { current ->
                    if (current.state == ZoyaState.LISTENING) {
                        current.copy(audioLevel = level)
                    } else {
                        current
                    }
                }
            },
            onPartialTranscript = { partial ->
                if (_uiState.value.system.isContinuousConversation) {
                    armContinuousInactivityWatchdog()
                }
                _uiState.update { current ->
                    current.copy(
                        userTranscript = partial,
                        debug = current.debug.copy(transcriptionResult = "Partial: $partial")
                    )
                }
            },
            onFinalTranscript = { finalTranscript ->
                cancelContinuousInactivityWatchdog()
                continuousBusyRetries = 0
                val now = SystemClock.elapsedRealtime()
                val norm = finalTranscript.trim().lowercase(Locale.ROOT)
                if (norm.isNotEmpty() && norm == lastTranscriptNorm && now - lastTranscriptAtMs < 1_200L) {
                    return@startListening
                }
                lastTranscriptNorm = norm
                lastTranscriptAtMs = now
                activePipelineStartedElapsedMs = now
                val sttMs = speechRecognizer.lastSttLatencyMs.takeIf { it > 0L }

                _uiState.update { current ->
                    current.copy(
                        debug = current.debug.copy(
                            recordingStatus = "Completed",
                            transcriptionResult = finalTranscript,
                            sttLatencyMs = sttMs ?: current.debug.sttLatencyMs
                        )
                    )
                }
                processUserInput(
                    text = finalTranscript,
                    fromVoice = true,
                    isHandsFreeContinuous = _uiState.value.system.isContinuousConversation
                )
            },
            onError = { errorMsg ->
                cancelContinuousInactivityWatchdog()
                val isInContinuous = _uiState.value.system.isContinuousConversation
                val isSilenceError = errorMsg.contains("No speech", ignoreCase = true)
                val isBusyError = errorMsg.contains("busy", ignoreCase = true)

                if (isInContinuous && isBusyError && continuousBusyRetries < 1) {
                    continuousBusyRetries++
                    scope.launch {
                        delay(220L)
                        if (_uiState.value.state == ZoyaState.LISTENING && _uiState.value.system.isContinuousConversation) {
                            startListening()
                        }
                    }
                    return@startListening
                }

                if (isInContinuous && isSilenceError && continuousTurnsCount == 0 && continuousSilenceRetries == 0) {
                    continuousSilenceRetries++
                    startListening()
                    return@startListening
                }

                if (isInContinuous && isSilenceError) {
                    returnToHandsFreeStandby("Standby after silence", errorMsg)
                    return@startListening
                }

                continuousBusyRetries = 0
                _uiState.update { current ->
                    val next = current.copy(
                        state = ZoyaState.ERROR,
                        isWakeGreeting = false,
                        audioLevel = 0f,
                        statusDetail = errorMsg,
                        system = current.system.copy(isContinuousConversation = false),
                        debug = current.debug.copy(
                            recordingStatus = "Failed: $errorMsg",
                            transcriptionResult = "Error: $errorMsg"
                        )
                    )
                    next.copy(system = next.system.copy(handsFreePhase = resolveListeningPhase(next)))
                }
            }
        )
    }

    private fun cancelRateLimitCooldown() {
        rateLimitCooldownJob?.cancel()
        rateLimitCooldownJob = null
        pendingCooldownRetry = null
        _uiState.update { current ->
            current.copy(rateLimitCooldownSec = 0, rateLimitMessage = null)
        }
    }

    private fun startRateLimitCooldownTimer(cooldownSec: Int, retryAction: () -> Unit) {
        rateLimitCooldownJob?.cancel()
        pendingCooldownRetry = retryAction
        val initial = cooldownSec.coerceAtLeast(1)
        rateLimitCooldownJob = scope.launch {
            for (remaining in initial downTo 1) {
                val hindiMsg = GeminiVoiceClient.formatHindiCooldown(remaining)
                _uiState.update { current ->
                    current.copy(
                        rateLimitCooldownSec = remaining,
                        rateLimitMessage = hindiMsg,
                        assistantReply = hindiMsg,
                        statusDetail = "Gemini 429 cooldown (${remaining}s)"
                    )
                }
                delay(1000L)
            }
            val nextRetry = pendingCooldownRetry
            pendingCooldownRetry = null
            rateLimitCooldownJob = null
            _uiState.update { current ->
                current.copy(rateLimitCooldownSec = 0, rateLimitMessage = null)
            }
            nextRetry?.invoke()
        }
    }

    private fun submitTranscriptToGemini(transcript: String, autoListenAfterReply: Boolean) {
        val remainingCooldown = geminiClient.getRemainingCooldownSeconds()
            .coerceAtLeast(_uiState.value.rateLimitCooldownSec)
        if (remainingCooldown > 0) {
            val hindiMsg = GeminiVoiceClient.formatHindiCooldown(remainingCooldown)
            _uiState.update { current ->
                current.copy(
                    state = ZoyaState.IDLE,
                    userTranscript = transcript,
                    assistantReply = hindiMsg,
                    rateLimitCooldownSec = remainingCooldown,
                    rateLimitMessage = hindiMsg,
                    statusDetail = "Gemini 429 cooldown (${remainingCooldown}s)",
                    system = current.system.copy(isContinuousConversation = false)
                )
            }
            if (rateLimitCooldownJob?.isActive != true) {
                startRateLimitCooldownTimer(remainingCooldown) {
                    submitTranscriptToGemini(transcript, autoListenAfterReply)
                }
            }
            return
        }

        cancelActiveGeminiRequest()
        if (activePipelineStartedElapsedMs == 0L) {
            activePipelineStartedElapsedMs = SystemClock.elapsedRealtime()
        }

        _uiState.update { current ->
            val next = current.copy(
                state = ZoyaState.THINKING,
                audioLevel = 0.3f,
                userTranscript = transcript,
                rateLimitCooldownSec = 0,
                rateLimitMessage = null,
                statusDetail = "Thinking...",
                debug = current.debug.copy(
                    geminiResponse = "Streaming from Gemini...",
                    geminiFirstChunkMs = null
                )
            )
            next.copy(system = next.system.copy(handsFreePhase = resolveListeningPhase(next)))
        }

        val activeLanguage = _uiState.value.language
        val activeMemory = _uiState.value.companionMemory
        val historySnapshot = GeminiPayloadCodec.trimVoiceHistory(conversationHistory.toList())
        val credentials = currentRuntimeCredentials()

        activeGeminiJob = scope.launch {
            var streamingTtsStarted = false
            var streamingTtsFailed = false
            var streamCompleted = false
            val streamedSentencePreview = StringBuilder()

            val result = geminiClient.streamGenerateReply(
                userTranscript = transcript,
                history = historySnapshot,
                language = activeLanguage,
                credentials = credentials,
                memory = activeMemory,
                disableNativeAudio = _uiState.value.voiceSettings.geminiNativeAudioDisabled,
                onFirstChunkLatency = { firstChunkMs ->
                    scope.launch {
                        _uiState.update { current ->
                            current.copy(
                                debug = current.debug.copy(
                                    geminiFirstChunkMs = firstChunkMs,
                                    geminiResponse = "First chunk in ${firstChunkMs}ms..."
                                )
                            )
                        }
                    }
                },
                onSentenceChunk = { sentence ->
                    withContext(Dispatchers.Main) {
                        if (streamingTtsFailed || streamCompleted) return@withContext
                        if (GEMINI_REFUSED_SPEECH_REGEX.containsMatchIn(sentence)) {
                            streamingTtsFailed = true
                            if (streamingTtsStarted) voiceManager.stop()
                            return@withContext
                        }

                        if (!streamingTtsStarted) {
                            val currentSettings = _uiState.value.voiceSettings
                            val started = voiceManager.startStreamingSpeech(
                                language = activeLanguage,
                                expression = AnimeExpression.HAPPY,
                                onStart = {
                                    val firstAudioMs = if (activePipelineStartedElapsedMs > 0L) {
                                        (SystemClock.elapsedRealtime() - activePipelineStartedElapsedMs).coerceAtLeast(1L)
                                    } else null
                                    _uiState.update { current ->
                                        val next = current.copy(
                                            state = ZoyaState.SPEAKING,
                                            isTestingVoice = false,
                                            audioLevel = 0.65f,
                                            statusDetail = "Speaking...",
                                            debug = current.debug.copy(
                                                ttsStatus = "Streaming (${current.activeVoiceLabel} @ ${"%.2f".format(currentSettings.speed)}x)",
                                                playbackStatus = "Playing (Streaming)",
                                                firstAudioLatencyMs = firstAudioMs ?: current.debug.firstAudioLatencyMs
                                            )
                                        )
                                        next.copy(system = next.system.copy(handsFreePhase = resolveListeningPhase(next)))
                                    }
                                    startSpeechEnvelope()
                                },
                                onWordBoundary = {
                                    speechBoundaryBoost = 0.98f
                                },
                                onDone = {
                                    stopSpeechEnvelope()
                                    val shouldContinueListening =
                                        (autoListenAfterReply || _uiState.value.pendingYouTubeSongPrompt) &&
                                            _uiState.value.system.hasMicPermission
                                    if (shouldContinueListening) {
                                        _uiState.update { current ->
                                            current.copy(
                                                audioLevel = 0f,
                                                isWakeGreeting = false,
                                                debug = current.debug.copy(
                                                    ttsStatus = "Ready (${current.activeVoiceLabel})",
                                                    playbackStatus = "Completed · Listening continuously"
                                                )
                                            )
                                        }
                                        startListening()
                                    } else {
                                        _uiState.update { current ->
                                            val next = current.copy(
                                                state = ZoyaState.IDLE,
                                                isTestingVoice = false,
                                                isWakeGreeting = false,
                                                audioLevel = 0f,
                                                statusDetail = if (current.system.isWakeServiceRunning) {
                                                    "Listening for Hey Zoya"
                                                } else {
                                                    "Standby"
                                                },
                                                debug = current.debug.copy(
                                                    ttsStatus = "Ready (${current.activeVoiceLabel})",
                                                    playbackStatus = "Completed"
                                                )
                                            )
                                            next.copy(system = next.system.copy(handsFreePhase = resolveListeningPhase(next)))
                                        }
                                    }
                                },
                                onError = { err ->
                                    streamingTtsFailed = true
                                    stopSpeechEnvelope()
                                    val preserved = voiceManager.getCurrentSettings()
                                    _uiState.update { current ->
                                        current.copy(
                                            voiceSettings = preserved,
                                            voiceFallbackNotice = if (preserved.voiceLocked) {
                                                "Voice Lock सुरक्षित है ($err) — आपकी पसंदीदा आवाज़ बहाल रहेगी।"
                                            } else {
                                                err
                                            }
                                        )
                                    }
                                }
                            )
                            if (started) {
                                streamingTtsStarted = true
                            } else {
                                streamingTtsFailed = true
                                return@withContext
                            }
                        }

                        if (streamedSentencePreview.isNotEmpty()) streamedSentencePreview.append(' ')
                        streamedSentencePreview.append(sentence)
                        _uiState.update { current ->
                            current.copy(
                                assistantReply = streamedSentencePreview.toString(),
                                hasPlayableReply = true
                            )
                        }
                        if (!voiceManager.enqueueStreamingSentence(sentence)) {
                            streamingTtsFailed = true
                        }
                    }
                }
            )

            streamCompleted = true
            result.fold(
                onSuccess = { streamOutcome ->
                    val parsed = streamOutcome.reply
                    val updatedConfig = secureApiStore.incrementUsageCount()
                    val toolOutcome = if (parsed.toolCalls.isNotEmpty()) {
                        if (streamingTtsStarted) {
                            voiceManager.stop()
                            stopSpeechEnvelope()
                            streamingTtsStarted = false
                        }
                        executeGeminiToolCalls(parsed.toolCalls, transcript, autoListenAfterReply)
                    } else {
                        val rescued = CompanionActionRouter.fallbackActionIntentIfGeminiRefused(
                            userTranscript = transcript,
                            geminiReply = parsed.speechReply
                        )
                        if (rescued != null) {
                            if (streamingTtsStarted) {
                                voiceManager.stop()
                                stopSpeechEnvelope()
                                streamingTtsStarted = false
                            }
                            if (rescued is ParsedVoiceCommand.AskYouTubeSongQuery) {
                                _uiState.update { it.copy(pendingYouTubeSongPrompt = true) }
                            }
                            CompanionActionRouter.executeCommand(app, rescued, activeMemory.userName)
                        } else {
                            null
                        }
                    }

                    if (parsed.toolCalls.any {
                            it.name == "call_contact" ||
                                (it.name == "execute_android_action" && it.args["action_type"].equals("CALL_CONTACT", ignoreCase = true)) ||
                                (it.name == "control_phone" && it.args["action"] == "take_screenshot")
                        }
                    ) {
                        _uiState.update { current ->
                            current.copy(apiSettings = current.apiSettings.copy(config = updatedConfig))
                        }
                        return@fold
                    }

                    val geminiRefusedSpeech = GEMINI_REFUSED_SPEECH_REGEX.containsMatchIn(parsed.speechReply)

                    val hasVerifiedAndroidLaunch = toolOutcome != null && (
                        geminiRefusedSpeech ||
                            parsed.speechReply.isBlank() ||
                            parsed.toolCalls.any {
                                it.name == "execute_android_action" ||
                                    it.name == "search_youtube" ||
                                    it.name == "control_phone"
                            }
                        )

                    val finalReply = if (hasVerifiedAndroidLaunch && toolOutcome != null) {
                        toolOutcome.spokenReply
                    } else {
                        parsed.speechReply.ifBlank {
                            toolOutcome?.spokenReply ?: "Done!"
                        }
                    }
                    val finalExpression = if (hasVerifiedAndroidLaunch && toolOutcome != null) {
                        toolOutcome.expression
                    } else if (parsed.expression != AnimeExpression.NEUTRAL) {
                        parsed.expression
                    } else {
                        toolOutcome?.expression ?: AnimeExpression.HAPPY
                    }

                    conversationHistory.add(ConversationTurn("user", transcript))
                    conversationHistory.add(ConversationTurn("model", finalReply))
                    if (conversationHistory.size > GeminiPayloadCodec.MAX_VOICE_HISTORY_TURNS) {
                        val trimmed = GeminiPayloadCodec.trimVoiceHistory(conversationHistory)
                        conversationHistory.clear()
                        conversationHistory.addAll(trimmed)
                    }

                    _uiState.update { current ->
                        current.copy(
                            assistantReply = finalReply,
                            expression = finalExpression,
                            codeSnippet = parsed.codeSnippet,
                            companionAction = toolOutcome?.actionInfo ?: current.companionAction,
                            pendingMemoryFact = parsed.suggestedMemory ?: toolOutcome?.pendingMemoryFact ?: current.pendingMemoryFact,
                            hasPlayableReply = true,
                            statusDetail = toolOutcome?.actionInfo?.title ?: if (streamingTtsStarted) "Speaking..." else "Preparing voice...",
                            apiSettings = current.apiSettings.copy(config = updatedConfig),
                            debug = current.debug.copy(
                                geminiResponse = finalReply,
                                geminiFirstChunkMs = streamOutcome.firstChunkLatencyMs ?: current.debug.geminiFirstChunkMs,
                                ttsStatus = if (streamingTtsStarted) current.debug.ttsStatus else "Starting TTS"
                            )
                        )
                    }

                    val shouldListenNext = autoListenAfterReply || _uiState.value.pendingYouTubeSongPrompt
                    val shouldOverrideStreamingAudio = hasVerifiedAndroidLaunch ||
                        parsed.codeSnippet != null ||
                        streamingTtsFailed

                    if (streamingTtsStarted && !shouldOverrideStreamingAudio) {
                        voiceManager.finishStreamingSpeech(fallbackText = finalReply)
                    } else {
                        if (streamingTtsStarted) {
                            voiceManager.stop()
                            stopSpeechEnvelope()
                        }
                        speakReply(
                            reply = finalReply,
                            language = activeLanguage,
                            isTestPreview = false,
                            autoListenOnComplete = shouldListenNext
                        )
                    }
                },
                onFailure = { error ->
                    if (streamingTtsStarted) {
                        voiceManager.stop()
                        stopSpeechEnvelope()
                    }
                    if (error is CancellationException) {
                        return@fold
                    }
                    if (error is GeminiRateLimitException) {
                        _uiState.update { current ->
                            val next = current.copy(
                                state = ZoyaState.IDLE,
                                expression = AnimeExpression.CARING,
                                audioLevel = 0f,
                                assistantReply = error.hindiMessage,
                                hasPlayableReply = false,
                                rateLimitCooldownSec = error.cooldownSec,
                                rateLimitMessage = error.hindiMessage,
                                statusDetail = "Gemini 429 cooldown (${error.cooldownSec}s)",
                                system = current.system.copy(isContinuousConversation = false),
                                debug = current.debug.copy(
                                    geminiResponse = "429 Cooldown (${error.cooldownSec}s)",
                                    playbackStatus = "Waiting for rate-limit cooldown"
                                )
                            )
                            next.copy(system = next.system.copy(handsFreePhase = resolveListeningPhase(next)))
                        }
                        startRateLimitCooldownTimer(error.cooldownSec) {
                            submitTranscriptToGemini(transcript, autoListenAfterReply)
                        }
                        return@fold
                    }

                    val rawError = ApiKeySecurityUtils.redactSecrets(
                        error.message ?: "Could not reach Gemini AI.",
                        credentials.apiKey
                    )
                    val isTimeoutErr = rawError.contains("timeout", ignoreCase = true) ||
                        rawError.contains("timed out", ignoreCase = true)
                    val isNetworkErr = rawError.contains("resolve host", ignoreCase = true) ||
                        rawError.contains("failed to connect", ignoreCase = true) ||
                        rawError.contains("network", ignoreCase = true)
                    val lockedNotice = if (_uiState.value.voiceSettings.voiceLocked) {
                        val voiceLabel = _uiState.value.voiceSettings.selectedVoiceName
                            ?: _uiState.value.voiceSettings.selectedVoiceId
                            ?: "Zoya Voice"
                        " — आपकी पसंदीदा आवाज़ ($voiceLabel) और Voice Lock सुरक्षित हैं।"
                    } else {
                        ""
                    }
                    val friendlyError = when {
                        isTimeoutErr -> "Gemini से जवाब आने में देरी हो रही है (Timeout)। कृपया कुछ क्षण बाद फिर प्रयास करें$lockedNotice"
                        isNetworkErr -> "इंटरनेट या Gemini सर्वर से कनेक्शन नहीं हो पा रहा है। कृपया नेटवर्क जांचें$lockedNotice"
                        else -> rawError
                    }
                    _uiState.update { current ->
                        val next = current.copy(
                            state = ZoyaState.ERROR,
                            expression = AnimeExpression.CARING,
                            audioLevel = 0f,
                            assistantReply = friendlyError,
                            hasPlayableReply = false,
                            voiceFallbackNotice = if (current.voiceSettings.voiceLocked && (isTimeoutErr || isNetworkErr)) {
                                friendlyError
                            } else {
                                current.voiceFallbackNotice
                            },
                            statusDetail = friendlyError,
                            system = current.system.copy(isContinuousConversation = false),
                            debug = current.debug.copy(
                                geminiResponse = "Error: $rawError",
                                playbackStatus = "Skipped (Gemini Failed)"
                            )
                        )
                        next.copy(system = next.system.copy(handsFreePhase = resolveListeningPhase(next)))
                    }
                }
            )
        }
    }

    private fun startSpeechEnvelope() {
        speechEnvelopeJob?.cancel()
        speechBoundaryBoost = 0.92f
        speechEnvelopeJob = scope.launch {
            var elapsedMs = 0L
            while (isActive) {
                val t = elapsedMs / 1000f
                speechBoundaryBoost = (speechBoundaryBoost * 0.90f).coerceAtLeast(0.32f)
                val cadence = 0.56f + 0.26f * abs(sin(t * 9.5f)) + 0.18f * abs(cos(t * 15.2f))
                val level = (speechBoundaryBoost * cadence).coerceIn(0.14f, 1f)
                _uiState.update { current ->
                    if (current.state == ZoyaState.SPEAKING) {
                        current.copy(audioLevel = level)
                    } else {
                        current
                    }
                }
                delay(65L)
                elapsedMs += 65L
            }
        }
    }

    private fun stopSpeechEnvelope() {
        speechEnvelopeJob?.cancel()
        speechEnvelopeJob = null
        speechBoundaryBoost = 0f
    }

    private fun pickCompanionGreeting(
        triggerPhrase: String,
        bossName: String,
        fallbackGreeting: String
    ): String {
        val options = when (triggerPhrase) {
            "Hey Zoya" -> listOf(
                "Arey $bossName! ❤️ Kaise hain aap? Aaj ka din kaisa raha?",
                "Haan ji $bossName! Aapki tabiyat kaisi hai? Aaj kya special hua? 😊",
                "Arey $bossName! Abhi kya kar rahe hain? Aapne khana khaya ya nahi?"
            )
            "Hello Zoya", "Hi Zoya" -> listOf(
                "Hello $bossName! 😊 Aaj aapse baat karke achha laga. Aaj ka din kaisa raha?",
                "Haan ji $bossName! Aap thake hue toh nahi hain? Apna khayal bhi rakha kijiye.",
                "Arey $bossName! ❤️ Kaise hain aap? Aaj kuch mazedaar hua kya?"
            )
            "Zoya Zoya" -> listOf(
                "Haan ji $bossName! ❤️ Bataiye, abhi kya kar rahe hain?",
                "Arey $bossName! Main sun rahi hoon, aaj kya baatein karni hain? 😊"
            )
            else -> listOf(fallbackGreeting)
        }
        if (options.isEmpty()) return fallbackGreeting
        var chosen = options[companionGreetingRotationIndex % options.size]
        companionGreetingRotationIndex = (companionGreetingRotationIndex + 1) % options.size
        if (chosen == lastCompanionGreetingText && options.size > 1) {
            chosen = options[companionGreetingRotationIndex % options.size]
            companionGreetingRotationIndex = (companionGreetingRotationIndex + 1) % options.size
        }
        lastCompanionGreetingText = chosen
        return chosen
    }

    private fun speakReply(
        reply: String,
        language: ZoyaLanguage,
        isTestPreview: Boolean,
        autoListenOnComplete: Boolean = false
    ) {
        val currentSettings = _uiState.value.voiceSettings
        val activeExpression = _uiState.value.expression
        voiceManager.speak(
            text = reply,
            language = language,
            expression = activeExpression,
            onStart = {
                val firstAudioMs = if (!isTestPreview && activePipelineStartedElapsedMs > 0L) {
                    (SystemClock.elapsedRealtime() - activePipelineStartedElapsedMs).coerceAtLeast(1L)
                } else null
                _uiState.update { current ->
                    val next = current.copy(
                        state = ZoyaState.SPEAKING,
                        isTestingVoice = isTestPreview,
                        audioLevel = 0.65f,
                        statusDetail = if (isTestPreview) "Playing voice preview..." else "Speaking...",
                        debug = current.debug.copy(
                            ttsStatus = "Speaking (${current.activeVoiceLabel} @ ${"%.2f".format(currentSettings.speed)}x)",
                            playbackStatus = "Playing",
                            firstAudioLatencyMs = firstAudioMs ?: current.debug.firstAudioLatencyMs
                        )
                    )
                    next.copy(system = next.system.copy(handsFreePhase = resolveListeningPhase(next)))
                }
                startSpeechEnvelope()
            },
            onWordBoundary = {
                speechBoundaryBoost = 0.98f
            },
            onDone = {
                stopSpeechEnvelope()
                val shouldContinueListening = autoListenOnComplete &&
                    (_uiState.value.system.hasMicPermission) &&
                    !isTestPreview

                if (shouldContinueListening) {
                    _uiState.update { current ->
                        current.copy(
                            audioLevel = 0f,
                            isWakeGreeting = false,
                            debug = current.debug.copy(
                                ttsStatus = "Ready (${current.activeVoiceLabel})",
                                playbackStatus = "Completed · Listening continuously"
                            )
                        )
                    }
                    startListening()
                } else {
                    _uiState.update { current ->
                        val next = current.copy(
                            state = ZoyaState.IDLE,
                            isTestingVoice = false,
                            isWakeGreeting = false,
                            audioLevel = 0f,
                            statusDetail = if (current.system.isWakeServiceRunning) {
                                "Listening for Hey Zoya"
                            } else {
                                "Standby"
                            },
                            debug = current.debug.copy(
                                ttsStatus = "Ready (${current.activeVoiceLabel})",
                                playbackStatus = "Completed"
                            )
                        )
                        next.copy(system = next.system.copy(handsFreePhase = resolveListeningPhase(next)))
                    }
                }
            },
            onError = { errorMsg ->
                stopSpeechEnvelope()
                val preservedSettings = voiceManager.getCurrentSettings()
                val notice = if (preservedSettings.voiceLocked) {
                    "$errorMsg · Voice Lock और आपकी पसंदीदा आवाज़ सुरक्षित हैं।"
                } else {
                    errorMsg
                }
                _uiState.update { current ->
                    val next = current.copy(
                        state = ZoyaState.ERROR,
                        isTestingVoice = false,
                        isWakeGreeting = false,
                        audioLevel = 0f,
                        voiceSettings = preservedSettings,
                        voiceFallbackNotice = notice,
                        statusDetail = notice,
                        system = current.system.copy(isContinuousConversation = false),
                        debug = current.debug.copy(
                            ttsStatus = "Error: $errorMsg",
                            playbackStatus = "Failed: $errorMsg"
                        )
                    )
                    next.copy(system = next.system.copy(handsFreePhase = resolveListeningPhase(next)))
                }
            }
        )
    }

    companion object {
        private const val ACTIVE_CHECKIN_COOLDOWN_MS = 3 * 60 * 60 * 1000L
        private const val ACTIVATION_CHIME_DURATION_MS = 110
        private const val ACTIVATION_CHIME_SETTLE_MS = 140L
        const val CONTINUOUS_INACTIVITY_TIMEOUT_MS = 12_000L

        private val NEXT_ENTERTAINMENT_REGEX = Regex(
            "^(?:next|agla|aur sunao|next round|next question|skip|आगे|अगला)$"
        )
        private val GEMINI_REFUSED_SPEECH_REGEX = Regex(
            "(?:cannot|can't|unable|don't\\s+have\\s+access|direct\\s+control|access\\s+nahi|khud\\s+se|open\\s+kar\\s+lijiye|nahi\\s+kar\\s+sakt|nahi\\s+chala\\s+sakt|नहीं\\s+कर\\s+सकती|नहीं\\s+चला\\s+सकती)",
            RegexOption.IGNORE_CASE
        )

        fun buildActiveCheckInPrompt(
            bossName: String,
            hourOfDay: Int,
            hadPriorConversation: Boolean,
            lastInitiated: String = ""
        ): Pair<String, AnimeExpression> {
            val cleanName = bossName.trim().ifBlank { "Rehan Boss" }
            val candidates: List<Pair<String, AnimeExpression>> = when {
                hourOfDay in 5..11 -> listOf(
                    "Good morning $cleanName! Aaj ka din achha rahe. Aapki tabiyat kaisi hai? 😊" to AnimeExpression.HAPPY,
                    "Arey $cleanName! ❤️ Good morning! Aaj kya special plan hai?" to AnimeExpression.HAPPY
                )
                hourOfDay in 12..15 -> listOf(
                    "$cleanName, lunch kar liya? Apna khayal bhi rakha kijiye. 😊" to AnimeExpression.CARING,
                    "Arey $cleanName! Abhi kya kar rahe hain? Aapne khana khaya ya nahi?" to AnimeExpression.CARING
                )
                hourOfDay in 16..20 -> listOf(
                    "$cleanName, aaj aapka din kaisa raha? Aaj kya special hua? 😊" to AnimeExpression.HAPPY,
                    "Arey $cleanName! Aap thake hue toh nahi hain? Thoda break bhi le liya kijiye." to AnimeExpression.CARING
                )
                else -> listOf(
                    "Good night $cleanName! Achhe se rest kijiye, thake hue toh nahi hain? 😊" to AnimeExpression.CARING,
                    "$cleanName, aaj aapse baat karke achha laga. Abhi kya kar rahe hain?" to AnimeExpression.HAPPY
                )
            }.let { base ->
                if (hadPriorConversation) {
                    listOf("Aaj aapse baat karke achha laga $cleanName! Abhi kya kar rahe hain? 😊" to AnimeExpression.HAPPY) + base
                } else {
                    base
                }
            }

            return candidates.firstOrNull { it.first != lastInitiated } ?: candidates.first()
        }

        @Volatile
        private var instance: ZoyaAssistantController? = null

        fun getInstance(application: Application): ZoyaAssistantController {
            return instance ?: synchronized(this) {
                instance ?: ZoyaAssistantController(application).also { instance = it }
            }
        }
    }
}
