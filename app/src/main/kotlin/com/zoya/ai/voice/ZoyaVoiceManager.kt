package com.zoya.ai.voice

import android.content.Context
import com.zoya.ai.model.AnimeExpression
import com.zoya.ai.model.VoiceSettings
import com.zoya.ai.model.ZoyaLanguage

/**
 * Centralized single audio output controller for ZOYA AI.
 *
 * Responsibilities:
 * 1. Owns the single FemaleTtsManager / Android TextToSpeech engine across the entire app.
 * 2. Persists and locks the chosen female voice ID, voice name, TTS engine, language, speed,
 *    and pitch in Jetpack DataStore across app restarts, service restarts, and conversation resets.
 * 3. Blocks Gemini native audio generation whenever Android TTS Voice Lock is active so two
 *    speech engines can never overlap or swap voices mid-conversation.
 * 4. Never silently switches to another voice when Voice Lock is enabled; surfaces clear errors
 *    and saves changes only after explicit user confirmation.
 */
class ZoyaVoiceManager private constructor(
    context: Context
) {
    private val appContext = context.applicationContext
    private val dataStore = VoicePreferencesDataStore(appContext)
    private val initialConfig = dataStore.loadSync()

    @Volatile
    private var currentLanguage: ZoyaLanguage = initialConfig.language

    @Volatile
    private var currentSettings: VoiceSettings = initialConfig.settings

    @Volatile
    private var latestSnapshot: TtsInventorySnapshot? = null

    @Volatile
    private var onStateListener: ((VoiceSettings, TtsInventorySnapshot) -> Unit)? = null

    @Volatile
    private var onFocusInterruptedListener: (() -> Unit)? = null

    private data class PendingFallbackUtterance(
        val text: String,
        val language: ZoyaLanguage,
        val expression: AnimeExpression,
        val tempSettings: VoiceSettings,
        val onStart: () -> Unit,
        val onWordBoundary: () -> Unit,
        val onDone: () -> Unit,
        val onError: (String) -> Unit
    )

    @Volatile
    private var pendingFallbackUtterance: PendingFallbackUtterance? = null

    // Initialized in an init block so callbacks can safely reference this manager.
    private lateinit var ttsManager: FemaleTtsManager

    init {
        ttsManager = FemaleTtsManager(
        context = appContext,
        initialEnginePackage = currentSettings.selectedEnginePackage,
        onInventorySnapshot = { snapshot ->
            val pending = pendingFallbackUtterance
            if (pending != null && snapshot.activeEnginePackage == pending.tempSettings.selectedEnginePackage) {
                if (snapshot.ready) {
                    // The engine can publish an initial not-ready inventory before initialization
                    // completes. Keep the utterance pending until a ready snapshot arrives.
                    pendingFallbackUtterance = null
                    val readySnapshot = snapshot.copy(
                        fallbackNotice = "Temporary fallback TTS engine active. Your preferred voice stays preserved."
                    )
                    latestSnapshot = readySnapshot
                    onStateListener?.invoke(currentSettings, readySnapshot)
                    ttsManager.speak(
                        text = pending.text,
                        language = pending.language,
                        settings = pending.tempSettings,
                        expression = pending.expression,
                        onStart = pending.onStart,
                        onWordBoundary = pending.onWordBoundary,
                        onDone = pending.onDone,
                        onError = pending.onError
                    )
                    return@FemaleTtsManager
                }

                // Do not fail the utterance just because the fallback engine is still starting.
                // A later inventory callback will retry this branch once the engine is ready.
                latestSnapshot = snapshot
                onStateListener?.invoke(currentSettings, snapshot)
                return@FemaleTtsManager
            }

            if (snapshot.ready) {
                var updatedSettings = applyAutoLockIfNeeded(
                    current = currentSettings,
                    autoLockedVoiceId = snapshot.autoLockedVoiceId,
                    autoLockedVoiceName = snapshot.autoLockedVoiceName,
                    activeEngineLabel = snapshot.activeEngineLabel
                )
                // Backfill friendly voice/engine names if missing on migrated records without altering IDs.
                if (!updatedSettings.selectedVoiceId.isNullOrBlank() && updatedSettings.selectedVoiceName.isNullOrBlank()) {
                    val matchedVoice = snapshot.voices.firstOrNull { it.id == updatedSettings.selectedVoiceId }
                    if (matchedVoice != null) {
                        updatedSettings = updatedSettings.copy(selectedVoiceName = matchedVoice.displayName)
                    }
                }
                if (updatedSettings.selectedEngineLabel.isNullOrBlank() && snapshot.activeEngineLabel.isNotBlank()) {
                    updatedSettings = updatedSettings.copy(selectedEngineLabel = snapshot.activeEngineLabel)
                }
                if (updatedSettings != currentSettings) {
                    currentSettings = updatedSettings
                    persistVoiceSettings(updatedSettings)
                }
            }
            latestSnapshot = snapshot
            onStateListener?.invoke(currentSettings, snapshot)
        },
        onAudioFocusInterrupted = {
            onFocusInterruptedListener?.invoke()
        }
        )
    }

    fun attachListeners(
        onStateUpdated: (VoiceSettings, TtsInventorySnapshot) -> Unit,
        onAudioFocusInterrupted: () -> Unit
    ) {
        onStateListener = onStateUpdated
        onFocusInterruptedListener = onAudioFocusInterrupted
        latestSnapshot?.let { snapshot ->
            onStateUpdated(currentSettings, snapshot)
        }
    }

    fun getCurrentLanguage(): ZoyaLanguage = currentLanguage

    fun getCurrentSettings(): VoiceSettings = currentSettings

    fun isGeminiNativeAudioDisabled(): Boolean = isAudioModalityBlocked(currentSettings)

    fun refreshInventory() {
        ttsManager.ensureEngineReady(currentLanguage, currentSettings)
    }

    fun onForegroundResume() {
        // Re-verify persisted DataStore config & TTS binding without altering the locked voice.
        val reloaded = dataStore.loadSync()
        currentSettings = reloaded.settings
        currentLanguage = reloaded.language
        ttsManager.ensureEngineReady(currentLanguage, currentSettings)
    }

    fun startStreamingSpeech(
        language: ZoyaLanguage = currentLanguage,
        expression: AnimeExpression = AnimeExpression.NEUTRAL,
        onStart: () -> Unit,
        onWordBoundary: () -> Unit = {},
        onDone: () -> Unit,
        onError: (String) -> Unit
    ): Boolean {
        pendingFallbackUtterance = null
        ttsManager.stop()
        val settingsAtStart = currentSettings
        ttsManager.ensureEngineReady(language, settingsAtStart)
        return ttsManager.startStreamingSpeechSession(
            language = language,
            settings = settingsAtStart,
            expression = expression,
            onStart = onStart,
            onWordBoundary = onWordBoundary,
            onDone = onDone,
            onError = { err ->
                // Permanent Voice Lock: preserve voiceLocked & selectedVoiceId on streaming TTS errors.
                onError(err)
            }
        )
    }

    fun enqueueStreamingSentence(sentence: String): Boolean {
        return ttsManager.enqueueStreamingSentence(sentence)
    }

    fun finishStreamingSpeech(fallbackText: String? = null) {
        ttsManager.finishStreamingSpeechSession(fallbackText)
    }

    fun speak(
        text: String,
        language: ZoyaLanguage = currentLanguage,
        expression: AnimeExpression = AnimeExpression.NEUTRAL,
        onStart: () -> Unit,
        onWordBoundary: () -> Unit = {},
        onDone: () -> Unit,
        onError: (String) -> Unit
    ) {
        pendingFallbackUtterance = null
        // Prevent duplicate or overlapping speech by stopping any prior utterance first.
        ttsManager.stop()
        val settingsAtStart = currentSettings
        ttsManager.ensureEngineReady(language, settingsAtStart)
        ttsManager.speak(
            text = text,
            language = language,
            settings = settingsAtStart,
            expression = expression,
            onStart = onStart,
            onWordBoundary = onWordBoundary,
            onDone = onDone,
            onError = { primaryErr ->
                // Permanent Voice Lock: never disable voiceLocked or overwrite selectedVoiceId on TTS errors/timeouts.
                if (!settingsAtStart.autoVoiceFallback) {
                    onError(primaryErr)
                    return@speak
                }

                // Do not switch randomly between voices on the same engine when Voice Lock is enabled;
                // only try an explicitly configured fallback engine transiently without mutating persisted settings.
                val triedVoiceId = settingsAtStart.selectedVoiceId
                val fallbackEngine = settingsAtStart.fallbackEnginePackage?.trim()?.ifBlank { null }
                val canTryBackupVoiceOnSameEngine =
                    !settingsAtStart.voiceLocked &&
                        !triedVoiceId.isNullOrBlank() &&
                        (latestSnapshot?.voices?.size ?: 0) > 1

                if (canTryBackupVoiceOnSameEngine) {
                    val tempUnlockedSettings = settingsAtStart.copy(voiceLocked = false)
                    ttsManager.speak(
                        text = text,
                        language = language,
                        settings = tempUnlockedSettings,
                        expression = expression,
                        excludeVoiceIds = setOf(triedVoiceId!!),
                        onStart = onStart,
                        onWordBoundary = onWordBoundary,
                        onDone = onDone,
                        onError = { secondaryErr ->
                            tryFallbackEngineOrFail(
                                text = text,
                                language = language,
                                expression = expression,
                                settingsAtStart = settingsAtStart,
                                fallbackEngine = fallbackEngine,
                                errorMsg = secondaryErr,
                                onStart = onStart,
                                onWordBoundary = onWordBoundary,
                                onDone = onDone,
                                onError = onError
                            )
                        }
                    )
                } else {
                    tryFallbackEngineOrFail(
                        text = text,
                        language = language,
                        expression = expression,
                        settingsAtStart = settingsAtStart,
                        fallbackEngine = fallbackEngine,
                        errorMsg = primaryErr,
                        onStart = onStart,
                        onWordBoundary = onWordBoundary,
                        onDone = onDone,
                        onError = onError
                    )
                }
            }
        )
    }

    private fun tryFallbackEngineOrFail(
        text: String,
        language: ZoyaLanguage,
        expression: AnimeExpression,
        settingsAtStart: VoiceSettings,
        fallbackEngine: String?,
        errorMsg: String,
        onStart: () -> Unit,
        onWordBoundary: () -> Unit,
        onDone: () -> Unit,
        onError: (String) -> Unit
    ) {
        if (settingsAtStart.autoVoiceFallback &&
            fallbackEngine != null &&
            fallbackEngine != settingsAtStart.selectedEnginePackage
        ) {
            val tempSettings = settingsAtStart.copy(
                selectedEnginePackage = fallbackEngine,
                selectedVoiceId = null,
                voiceLocked = false
            )
            pendingFallbackUtterance = PendingFallbackUtterance(
                text = text,
                language = language,
                expression = expression,
                tempSettings = tempSettings,
                onStart = onStart,
                onWordBoundary = onWordBoundary,
                onDone = onDone,
                onError = onError
            )
            ttsManager.switchEngine(fallbackEngine, language, tempSettings)
            return
        }
        onError(errorMsg)
    }

    fun autoReleaseVoiceLock(): VoiceSettings {
        val released = releaseLockOnError(currentSettings)
        if (released != currentSettings) {
            currentSettings = released
            persistVoiceSettings(released)
            latestSnapshot?.let { snapshot ->
                onStateListener?.invoke(released, snapshot)
            }
        }
        return released
    }

    fun stop() {
        pendingFallbackUtterance = null
        ttsManager.stop()
    }

    fun interrupt() {
        pendingFallbackUtterance = null
        ttsManager.stop()
    }

    fun selectFemaleVoice(voiceId: String?, voiceName: String? = null): VoiceSettings {
        val normalizedId = voiceId?.trim()?.ifBlank { null }
        val resolvedName = voiceName?.trim()?.ifBlank { null }
            ?: latestSnapshot?.voices?.firstOrNull { it.id == normalizedId }?.displayName
        val updated = currentSettings.copy(
            selectedVoiceId = normalizedId,
            selectedVoiceName = resolvedName,
            geminiNativeAudioDisabled = if (currentSettings.voiceLocked) true else currentSettings.geminiNativeAudioDisabled
        )
        currentSettings = updated
        persistVoiceSettings(updated)
        ttsManager.ensureEngineReady(currentLanguage, updated)
        return updated
    }

    fun selectVoiceEngine(enginePackage: String?, engineLabel: String? = null): VoiceSettings {
        pendingFallbackUtterance = null
        val updated = prepareSettingsForEngineChange(currentSettings, enginePackage, engineLabel)
        currentSettings = updated
        persistVoiceSettings(updated)
        ttsManager.switchEngine(updated.selectedEnginePackage, currentLanguage, updated)
        return updated
    }

    fun selectFallbackEngine(enginePackage: String?): VoiceSettings {
        val normalizedPkg = enginePackage?.trim()?.ifBlank { null }
        val updated = currentSettings.copy(fallbackEnginePackage = normalizedPkg)
        currentSettings = updated
        persistVoiceSettings(updated)
        return updated
    }

    fun selectGeminiVoice(voiceName: String): VoiceSettings {
        val normalized = if (voiceName.equals("Zephyr", ignoreCase = true)) "Zephyr" else "Kore"
        val updated = currentSettings.copy(preferredGeminiVoice = normalized)
        currentSettings = updated
        persistVoiceSettings(updated)
        return updated
    }

    fun setVoiceLocked(locked: Boolean): VoiceSettings {
        val updated = currentSettings.copy(
            voiceLocked = locked,
            geminiNativeAudioDisabled = if (locked) true else currentSettings.geminiNativeAudioDisabled
        )
        currentSettings = updated
        persistVoiceSettings(updated)
        ttsManager.refreshVoiceInventory(currentLanguage, updated)
        return updated
    }

    fun setAutoVoiceFallback(enabled: Boolean): VoiceSettings {
        val updated = currentSettings.copy(autoVoiceFallback = enabled)
        currentSettings = updated
        persistVoiceSettings(updated)
        ttsManager.refreshVoiceInventory(currentLanguage, updated)
        return updated
    }

    fun emergencyUnlockVoice(): VoiceSettings {
        pendingFallbackUtterance = null
        ttsManager.stop()
        val updated = emergencyUnlockSettings(currentSettings)
        currentSettings = updated
        persistVoiceSettings(updated)
        ttsManager.ensureEngineReady(currentLanguage, updated)
        return updated
    }

    /**
     * Reloads the persisted female voice from DataStore and re-binds the
     * Android TextToSpeech engine cleanly without replacing the user's preferred voice.
     */
    fun restoreLockedVoice(): VoiceSettings {
        pendingFallbackUtterance = null
        ttsManager.stop()
        val persisted = dataStore.loadSync()
        val restored = persisted.settings.copy(
            geminiNativeAudioDisabled = true
        )
        currentLanguage = persisted.language
        currentSettings = restored
        dataStore.saveAllSync(currentLanguage, restored)
        ttsManager.resetEngine(currentLanguage, restored)
        return restored
    }

    fun resetVoiceEngine(): VoiceSettings {
        pendingFallbackUtterance = null
        ttsManager.stop()
        val resetDefaults = restoreDefaultSettings()
        currentSettings = resetDefaults
        dataStore.saveAllSync(currentLanguage, resetDefaults)
        ttsManager.resetEngine(currentLanguage, resetDefaults)
        return resetDefaults
    }

    fun setGeminiNativeAudioDisabled(disabled: Boolean): VoiceSettings {
        val effective = if (currentSettings.voiceLocked) true else disabled
        val updated = currentSettings.copy(geminiNativeAudioDisabled = effective)
        currentSettings = updated
        persistVoiceSettings(updated)
        return updated
    }

    fun updateSpeed(speed: Float): VoiceSettings {
        val clamped = speed.coerceIn(VoiceSettings.MIN_SPEED, VoiceSettings.MAX_SPEED)
        val updated = currentSettings.copy(speed = clamped)
        currentSettings = updated
        persistVoiceSettings(updated)
        return updated
    }

    fun updatePitch(pitch: Float): VoiceSettings {
        val clamped = pitch.coerceIn(VoiceSettings.MIN_PITCH, VoiceSettings.MAX_PITCH)
        val updated = currentSettings.copy(pitch = clamped)
        currentSettings = updated
        persistVoiceSettings(updated)
        return updated
    }

    fun onLanguageChanged(language: ZoyaLanguage) {
        currentLanguage = language
        dataStore.saveLanguageAsync(language)
        // Never overwrite selectedVoiceId or selectedVoiceName when the conversation language changes.
        ttsManager.refreshVoiceInventory(language, currentSettings)
    }

    fun restoreDefaultZoyaVoice(): VoiceSettings {
        pendingFallbackUtterance = null
        val defaults = restoreDefaultSettings()
        currentSettings = defaults
        persistVoiceSettings(defaults)
        ttsManager.resetEngine(currentLanguage, defaults)
        return defaults
    }

    fun shutdown() {
        pendingFallbackUtterance = null
        ttsManager.shutdown()
    }

    private fun persistVoiceSettings(settings: VoiceSettings) {
        dataStore.saveSettingsAsync(settings)
    }

    companion object {
        @Volatile
        private var instance: ZoyaVoiceManager? = null

        fun getInstance(context: Context): ZoyaVoiceManager {
            return instance ?: synchronized(this) {
                instance ?: ZoyaVoiceManager(context).also { instance = it }
            }
        }

        fun applyAutoLockIfNeeded(
            current: VoiceSettings,
            autoLockedVoiceId: String?,
            autoLockedVoiceName: String? = null,
            activeEngineLabel: String? = null
        ): VoiceSettings {
            if (!current.voiceLocked) return current
            if (!current.selectedVoiceId.isNullOrBlank()) return current
            val locked = autoLockedVoiceId?.trim()?.ifBlank { null } ?: return current
            return current.copy(
                selectedVoiceId = locked,
                selectedVoiceName = autoLockedVoiceName?.trim()?.ifBlank { null } ?: current.selectedVoiceName,
                selectedEngineLabel = activeEngineLabel?.trim()?.ifBlank { null } ?: current.selectedEngineLabel
            )
        }

        fun releaseLockOnError(current: VoiceSettings): VoiceSettings {
            // Permanent Voice Lock: errors, rate limits, and Gemini timeouts never auto-disable Voice Lock
            // or alter the user's saved voice preference.
            return current
        }

        fun emergencyUnlockSettings(current: VoiceSettings): VoiceSettings {
            return current.copy(
                voiceLocked = false,
                autoVoiceFallback = true
            )
        }

        fun prepareSettingsForEngineChange(
            current: VoiceSettings,
            newEnginePackage: String?,
            newEngineLabel: String? = null
        ): VoiceSettings {
            val normalizedPkg = newEnginePackage?.trim()?.ifBlank { null }
            val engineChanged = normalizedPkg != current.selectedEnginePackage
            return current.copy(
                selectedEnginePackage = normalizedPkg,
                selectedEngineLabel = newEngineLabel?.trim()?.ifBlank { null }
                    ?: if (normalizedPkg == null) "System Default TTS" else current.selectedEngineLabel,
                selectedVoiceId = if (engineChanged) null else current.selectedVoiceId,
                selectedVoiceName = if (engineChanged) null else current.selectedVoiceName,
                voiceLocked = current.voiceLocked
            )
        }

        fun restoreDefaultSettings(): VoiceSettings = VoiceSettings(
            voiceLocked = false,
            autoVoiceFallback = true,
            geminiNativeAudioDisabled = true
        )

        fun isAudioModalityBlocked(settings: VoiceSettings): Boolean =
            settings.voiceLocked || settings.geminiNativeAudioDisabled
    }
}
