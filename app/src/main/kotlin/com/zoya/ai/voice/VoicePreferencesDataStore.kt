package com.zoya.ai.voice

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.zoya.ai.model.VoiceSettings
import com.zoya.ai.model.ZoyaLanguage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val Context.voiceLockDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "zoya_voice_lock_datastore"
)

data class PersistedVoiceConfig(
    val language: ZoyaLanguage = ZoyaLanguage.HINGLISH,
    val settings: VoiceSettings = VoiceSettings()
)

/**
 * Persistent Jetpack DataStore repository for ZOYA's Permanent Voice Lock system.
 * Stores exact Voice ID, voice name, TTS engine package/label, language, speed, pitch,
 * and lock flags across app restarts, background services, and conversation resets.
 */
class VoicePreferencesDataStore(context: Context) {

    private val appContext = context.applicationContext
    private val dataStore = appContext.voiceLockDataStore
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeMutex = Mutex()

    fun loadSync(): PersistedVoiceConfig {
        return runBlocking(Dispatchers.IO) {
            migrateLegacyPrefsIfNeeded()
            val prefs = dataStore.data.first()
            mapPreferences(prefs)
        }
    }

    fun saveSettingsAsync(settings: VoiceSettings) {
        ioScope.launch {
            writeMutex.withLock {
                dataStore.edit { prefs ->
                    writeSettingsToMutablePrefs(prefs, settings)
                }
            }
        }
    }

    fun saveLanguageAsync(language: ZoyaLanguage) {
        ioScope.launch {
            writeMutex.withLock {
                dataStore.edit { prefs ->
                    prefs[KEY_LANGUAGE] = language.name
                }
            }
        }
    }

    fun saveAllSync(language: ZoyaLanguage, settings: VoiceSettings) {
        runBlocking(Dispatchers.IO) {
            writeMutex.withLock {
                dataStore.edit { prefs ->
                    prefs[KEY_LANGUAGE] = language.name
                    writeSettingsToMutablePrefs(prefs, settings)
                }
            }
        }
    }

    private suspend fun migrateLegacyPrefsIfNeeded() {
        val current = dataStore.data.first()
        if (current[KEY_LEGACY_MIGRATED] == true) return

        val legacy = appContext.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
        val hasLegacy = legacy.contains(LEGACY_SELECTED_VOICE_ID) ||
            legacy.contains(LEGACY_SELECTED_TTS_ENGINE) ||
            legacy.contains(LEGACY_LANGUAGE)

        dataStore.edit { prefs ->
            if (hasLegacy) {
                val legacyVoiceId = legacy.getString(LEGACY_SELECTED_VOICE_ID, null)?.trim()?.ifBlank { null }
                val legacyEngine = legacy.getString(LEGACY_SELECTED_TTS_ENGINE, null)?.trim()?.ifBlank { null }
                val legacyLangName = legacy.getString(LEGACY_LANGUAGE, ZoyaLanguage.HINGLISH.name)
                val legacySpeed = legacy.getFloat(LEGACY_SPEED, VoiceSettings.DEFAULT_SPEED)
                    .coerceIn(VoiceSettings.MIN_SPEED, VoiceSettings.MAX_SPEED)
                val legacyPitch = legacy.getFloat(LEGACY_PITCH, VoiceSettings.DEFAULT_PITCH)
                    .coerceIn(VoiceSettings.MIN_PITCH, VoiceSettings.MAX_PITCH)

                if (legacyVoiceId != null) prefs[KEY_SELECTED_VOICE_ID] = legacyVoiceId
                if (legacyEngine != null) prefs[KEY_SELECTED_TTS_ENGINE] = legacyEngine
                if (!legacyLangName.isNullOrBlank()) prefs[KEY_LANGUAGE] = legacyLangName
                prefs[KEY_VOICE_LOCKED] = legacy.getBoolean(LEGACY_VOICE_LOCKED, false)
                prefs[KEY_AUTO_VOICE_FALLBACK] = true
                prefs[KEY_GEMINI_NATIVE_AUDIO_DISABLED] = true
                prefs[KEY_PREFERRED_GEMINI_VOICE] = VoiceSettings.DEFAULT_GEMINI_VOICE
                prefs[KEY_SPEED] = legacySpeed
                prefs[KEY_PITCH] = legacyPitch
            } else {
                prefs[KEY_VOICE_LOCKED] = false
                prefs[KEY_AUTO_VOICE_FALLBACK] = true
                prefs[KEY_GEMINI_NATIVE_AUDIO_DISABLED] = true
                prefs[KEY_PREFERRED_GEMINI_VOICE] = VoiceSettings.DEFAULT_GEMINI_VOICE
            }
            prefs[KEY_LEGACY_MIGRATED] = true
        }
    }

    private fun writeSettingsToMutablePrefs(
        prefs: androidx.datastore.preferences.core.MutablePreferences,
        settings: VoiceSettings
    ) {
        val cleanVoiceId = settings.selectedVoiceId?.trim()?.ifBlank { null }
        val cleanVoiceName = settings.selectedVoiceName?.trim()?.ifBlank { null }
        val cleanEngine = settings.selectedEnginePackage?.trim()?.ifBlank { null }
        val cleanEngineLabel = settings.selectedEngineLabel?.trim()?.ifBlank { null }
        val cleanFallback = settings.fallbackEnginePackage?.trim()?.ifBlank { null }
        val cleanGeminiVoice = settings.preferredGeminiVoice.trim().ifBlank { VoiceSettings.DEFAULT_GEMINI_VOICE }

        if (cleanVoiceId != null) prefs[KEY_SELECTED_VOICE_ID] = cleanVoiceId else prefs.remove(KEY_SELECTED_VOICE_ID)
        if (cleanVoiceName != null) prefs[KEY_SELECTED_VOICE_NAME] = cleanVoiceName else prefs.remove(KEY_SELECTED_VOICE_NAME)
        if (cleanEngine != null) prefs[KEY_SELECTED_TTS_ENGINE] = cleanEngine else prefs.remove(KEY_SELECTED_TTS_ENGINE)
        if (cleanEngineLabel != null) prefs[KEY_SELECTED_ENGINE_LABEL] = cleanEngineLabel else prefs.remove(KEY_SELECTED_ENGINE_LABEL)
        if (cleanFallback != null) prefs[KEY_FALLBACK_TTS_ENGINE] = cleanFallback else prefs.remove(KEY_FALLBACK_TTS_ENGINE)

        prefs[KEY_VOICE_LOCKED] = settings.voiceLocked
        prefs[KEY_AUTO_VOICE_FALLBACK] = settings.autoVoiceFallback
        prefs[KEY_GEMINI_NATIVE_AUDIO_DISABLED] = settings.geminiNativeAudioDisabled
        prefs[KEY_PREFERRED_GEMINI_VOICE] = cleanGeminiVoice
        prefs[KEY_SPEED] = settings.speed.coerceIn(VoiceSettings.MIN_SPEED, VoiceSettings.MAX_SPEED)
        prefs[KEY_PITCH] = settings.pitch.coerceIn(VoiceSettings.MIN_PITCH, VoiceSettings.MAX_PITCH)
        prefs[KEY_LEGACY_MIGRATED] = true
    }

    private fun mapPreferences(prefs: Preferences): PersistedVoiceConfig {
        val langName = prefs[KEY_LANGUAGE]
        val language = ZoyaLanguage.entries.firstOrNull { it.name == langName } ?: ZoyaLanguage.HINGLISH
        val settings = VoiceSettings(
            selectedVoiceId = prefs[KEY_SELECTED_VOICE_ID]?.trim()?.ifBlank { null },
            selectedVoiceName = prefs[KEY_SELECTED_VOICE_NAME]?.trim()?.ifBlank { null },
            selectedEnginePackage = prefs[KEY_SELECTED_TTS_ENGINE]?.trim()?.ifBlank { null },
            selectedEngineLabel = prefs[KEY_SELECTED_ENGINE_LABEL]?.trim()?.ifBlank { null },
            fallbackEnginePackage = prefs[KEY_FALLBACK_TTS_ENGINE]?.trim()?.ifBlank { null },
            voiceLocked = prefs[KEY_VOICE_LOCKED] ?: false,
            autoVoiceFallback = prefs[KEY_AUTO_VOICE_FALLBACK] ?: true,
            geminiNativeAudioDisabled = prefs[KEY_GEMINI_NATIVE_AUDIO_DISABLED] ?: true,
            speed = (prefs[KEY_SPEED] ?: VoiceSettings.DEFAULT_SPEED)
                .coerceIn(VoiceSettings.MIN_SPEED, VoiceSettings.MAX_SPEED),
            pitch = (prefs[KEY_PITCH] ?: VoiceSettings.DEFAULT_PITCH)
                .coerceIn(VoiceSettings.MIN_PITCH, VoiceSettings.MAX_PITCH),
            preferredGeminiVoice = prefs[KEY_PREFERRED_GEMINI_VOICE]?.trim()?.ifBlank { null }
                ?: VoiceSettings.DEFAULT_GEMINI_VOICE
        )
        return PersistedVoiceConfig(language = language, settings = settings)
    }

    companion object {
        private const val LEGACY_PREFS_NAME = "zoya_voice_prefs"
        private const val LEGACY_LANGUAGE = "language"
        private const val LEGACY_SELECTED_VOICE_ID = "selected_voice_id"
        private const val LEGACY_SELECTED_TTS_ENGINE = "selected_tts_engine"
        private const val LEGACY_VOICE_LOCKED = "voice_locked"
        private const val LEGACY_SPEED = "speed"
        private const val LEGACY_PITCH = "pitch"

        private val KEY_LANGUAGE = stringPreferencesKey("language")
        private val KEY_SELECTED_VOICE_ID = stringPreferencesKey("selected_voice_id")
        private val KEY_SELECTED_VOICE_NAME = stringPreferencesKey("selected_voice_name")
        private val KEY_SELECTED_TTS_ENGINE = stringPreferencesKey("selected_tts_engine")
        private val KEY_SELECTED_ENGINE_LABEL = stringPreferencesKey("selected_engine_label")
        private val KEY_FALLBACK_TTS_ENGINE = stringPreferencesKey("fallback_tts_engine")
        private val KEY_VOICE_LOCKED = booleanPreferencesKey("voice_locked")
        private val KEY_AUTO_VOICE_FALLBACK = booleanPreferencesKey("auto_voice_fallback")
        private val KEY_GEMINI_NATIVE_AUDIO_DISABLED = booleanPreferencesKey("gemini_native_audio_disabled")
        private val KEY_PREFERRED_GEMINI_VOICE = stringPreferencesKey("preferred_gemini_voice")
        private val KEY_SPEED = floatPreferencesKey("speed")
        private val KEY_PITCH = floatPreferencesKey("pitch")
        private val KEY_LEGACY_MIGRATED = booleanPreferencesKey("legacy_prefs_migrated")
    }
}
