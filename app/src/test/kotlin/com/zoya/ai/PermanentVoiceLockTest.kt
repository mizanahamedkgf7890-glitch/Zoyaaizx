package com.zoya.ai

import com.zoya.ai.data.GeminiPayloadCodec
import com.zoya.ai.data.GeminiVoiceClient
import com.zoya.ai.data.WakeGreetingMatcher
import com.zoya.ai.model.ConversationTurn
import com.zoya.ai.model.VoiceSettings
import com.zoya.ai.model.ZoyaLanguage
import com.zoya.ai.voice.FemaleTtsManager
import com.zoya.ai.voice.VoiceCandidate
import com.zoya.ai.voice.ZoyaVoiceManager
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PermanentVoiceLockTest {

    private val deviceVoices = listOf(
        VoiceCandidate("hi-in-x-hia-local", "hi-IN", isNetworkRequired = false, quality = 400),
        VoiceCandidate("hi-in-x-hie-local", "hi-IN", isNetworkRequired = false, quality = 400),
        VoiceCandidate("en-in-x-ena-local", "en-IN", isNetworkRequired = false, quality = 400),
        VoiceCandidate("en-in-x-enb-local", "en-IN", isNetworkRequired = false, quality = 400)
    )

    @Test
    fun multipleConsecutiveHindiResponsesReuseSameLockedFemaleVoice() {
        val initial = FemaleTtsManager.resolveLockedVoiceSelection(
            candidates = deviceVoices,
            preferredLocaleTag = ZoyaLanguage.HINDI.ttsLocaleTag,
            selectedVoiceId = null,
            voiceLocked = true
        )
        assertEquals("hi-in-x-hia-local", initial.resolvedVoiceId)
        assertEquals("hi-in-x-hia-local", initial.autoLockedVoiceId)

        val persisted = ZoyaVoiceManager.applyAutoLockIfNeeded(
            current = VoiceSettings(voiceLocked = true),
            autoLockedVoiceId = initial.autoLockedVoiceId,
            autoLockedVoiceName = initial.resolvedVoiceName,
            activeEngineLabel = "Google Speech Services"
        )
        assertEquals("hi-in-x-hia-local", persisted.selectedVoiceId)
        assertNotNull(persisted.selectedVoiceName)
        assertEquals("Google Speech Services", persisted.selectedEngineLabel)

        repeat(10) {
            val nextTurn = FemaleTtsManager.resolveLockedVoiceSelection(
                candidates = deviceVoices,
                preferredLocaleTag = ZoyaLanguage.HINDI.ttsLocaleTag,
                selectedVoiceId = persisted.selectedVoiceId,
                voiceLocked = persisted.voiceLocked
            )
            assertEquals("hi-in-x-hia-local", nextTurn.resolvedVoiceId)
            assertFalse(nextTurn.voiceUnavailable)
            assertNull(nextTurn.fallbackNotice)
            assertTrue(nextTurn.languageSupported)
        }
    }

    @Test
    fun languageSwitchKeepsLockedVoiceAndShowsClearFallbackMessageInsteadOfSwitching() {
        val lockedSettings = VoiceSettings(
            selectedVoiceId = "hi-in-x-hie-local",
            voiceLocked = true
        )

        val hindiTurn = FemaleTtsManager.resolveLockedVoiceSelection(
            candidates = deviceVoices,
            preferredLocaleTag = ZoyaLanguage.HINDI.ttsLocaleTag,
            selectedVoiceId = lockedSettings.selectedVoiceId,
            voiceLocked = lockedSettings.voiceLocked
        )
        assertEquals("hi-in-x-hie-local", hindiTurn.resolvedVoiceId)
        assertNull(hindiTurn.fallbackNotice)

        val englishTurn = FemaleTtsManager.resolveLockedVoiceSelection(
            candidates = deviceVoices,
            preferredLocaleTag = ZoyaLanguage.ENGLISH.ttsLocaleTag,
            selectedVoiceId = lockedSettings.selectedVoiceId,
            voiceLocked = lockedSettings.voiceLocked
        )
        assertEquals("hi-in-x-hie-local", englishTurn.resolvedVoiceId)
        assertFalse(englishTurn.languageSupported)
        assertNotNull(englishTurn.fallbackNotice)
        assertTrue(englishTurn.fallbackNotice!!.contains("Keeping your locked female voice active"))
    }

    @Test
    fun longMultiTurnConversationPreservesLockedVoiceAcrossWakeAndChatTurns() {
        val wakeMatch = WakeGreetingMatcher.matchWakeOrCommand("Hey Zoya", enabled = true)
        assertNotNull(wakeMatch)

        val settings = VoiceSettings(
            selectedVoiceId = "en-in-x-ena-local",
            selectedVoiceName = "Ananya Soft · English (India)",
            selectedEnginePackage = "com.google.android.tts",
            selectedEngineLabel = "Google Speech Services",
            voiceLocked = true,
            autoVoiceFallback = false,
            geminiNativeAudioDisabled = true,
            speed = 0.92f,
            pitch = 1.06f
        )

        val languages = listOf(ZoyaLanguage.HINGLISH, ZoyaLanguage.HINDI, ZoyaLanguage.ENGLISH)
        repeat(25) { turnIndex ->
            val lang = languages[turnIndex % languages.size]
            val resolved = FemaleTtsManager.resolveLockedVoiceSelection(
                candidates = deviceVoices,
                preferredLocaleTag = lang.ttsLocaleTag,
                selectedVoiceId = settings.selectedVoiceId,
                voiceLocked = settings.voiceLocked
            )
            assertEquals("en-in-x-ena-local", resolved.resolvedVoiceId)
            assertTrue(ZoyaVoiceManager.isAudioModalityBlocked(settings))
            assertEquals(0.92f, settings.speed, 0.001f)
            assertEquals(1.06f, settings.pitch, 0.001f)
        }
    }

    @Test
    fun engineSwitchClearsStaleVoiceIdAndRestoreDefaultSetsUnlockedAutoFallbackDefaults() {
        val initial = VoiceSettings(
            selectedVoiceId = "hi-in-x-hie-local",
            selectedVoiceName = "Meera Warm · Hindi (India)",
            selectedEnginePackage = "com.google.android.tts",
            selectedEngineLabel = "Google Speech Services",
            voiceLocked = true,
            speed = 1.05f,
            pitch = 1.12f
        )

        val afterEngineChange = ZoyaVoiceManager.prepareSettingsForEngineChange(
            current = initial,
            newEnginePackage = "com.samsung.SMT",
            newEngineLabel = "Samsung TTS"
        )
        assertEquals("com.samsung.SMT", afterEngineChange.selectedEnginePackage)
        assertEquals("Samsung TTS", afterEngineChange.selectedEngineLabel)
        assertNull(afterEngineChange.selectedVoiceId)
        assertNull(afterEngineChange.selectedVoiceName)
        assertTrue(afterEngineChange.voiceLocked)

        val restored = ZoyaVoiceManager.restoreDefaultSettings()
        assertNull(restored.selectedVoiceId)
        assertNull(restored.selectedEnginePackage)
        assertFalse(restored.voiceLocked)
        assertTrue(restored.autoVoiceFallback)
        assertEquals("Kore", restored.preferredGeminiVoice)
        assertTrue(restored.geminiNativeAudioDisabled)
        assertEquals(VoiceSettings.DEFAULT_SPEED, restored.speed, 0.001f)
        assertEquals(VoiceSettings.DEFAULT_PITCH, restored.pitch, 0.001f)
    }

    @Test
    fun errorAutomaticallyReleasesVoiceLockWhilePreservingPreferredVoiceAndEmergencyUnlockEnablesFallback() {
        val locked = VoiceSettings(
            selectedVoiceId = "hi-in-x-hia-local",
            selectedVoiceName = "Aria Soft · Hindi (India)",
            selectedEnginePackage = "com.google.android.tts",
            selectedEngineLabel = "Google Speech Services",
            voiceLocked = true,
            autoVoiceFallback = false
        )

        val afterError = ZoyaVoiceManager.releaseLockOnError(locked)
        assertFalse(afterError.voiceLocked)
        assertEquals("hi-in-x-hia-local", afterError.selectedVoiceId)
        assertEquals("Aria Soft · Hindi (India)", afterError.selectedVoiceName)
        assertEquals("com.google.android.tts", afterError.selectedEnginePackage)

        val emergency = ZoyaVoiceManager.emergencyUnlockSettings(locked)
        assertFalse(emergency.voiceLocked)
        assertTrue(emergency.autoVoiceFallback)
        assertEquals("hi-in-x-hia-local", emergency.selectedVoiceId)
        assertEquals("Aria Soft · Hindi (India)", emergency.selectedVoiceName)
    }

    @Test
    fun missingVoiceRespectsAutoFallbackToggleAndReportsUnavailableOnlyWhenFallbackIsDisabled() {
        val missingId = "hi-in-x-deleted-voice"
        val strictLocked = FemaleTtsManager.resolveLockedVoiceSelection(
            candidates = deviceVoices,
            preferredLocaleTag = ZoyaLanguage.HINDI.ttsLocaleTag,
            selectedVoiceId = missingId,
            voiceLocked = true,
            autoVoiceFallback = false,
            excludeVoiceIds = setOf(missingId)
        )
        assertNull(strictLocked.resolvedVoiceId)
        assertTrue(strictLocked.voiceUnavailable)
        assertNotNull(strictLocked.fallbackNotice)
        assertTrue(strictLocked.fallbackNotice!!.contains("unavailable"))

        val autoFallbackResolution = FemaleTtsManager.resolveLockedVoiceSelection(
            candidates = deviceVoices,
            preferredLocaleTag = ZoyaLanguage.HINDI.ttsLocaleTag,
            selectedVoiceId = missingId,
            voiceLocked = true,
            autoVoiceFallback = true,
            excludeVoiceIds = setOf(missingId)
        )
        assertNotNull(autoFallbackResolution.resolvedVoiceId)
        assertFalse(autoFallbackResolution.voiceUnavailable)
        assertNotNull(autoFallbackResolution.fallbackNotice)
        assertTrue(autoFallbackResolution.fallbackNotice!!.contains("preserved"))
    }

    @Test
    fun automaticVoiceFallbackSwitchesZephyrToKoreOrBackupFemaleVoiceWhilePreservingPreference() {
        val preferredId = "hi-in-x-hia-local"
        val fallbackResolution = FemaleTtsManager.resolveLockedVoiceSelection(
            candidates = deviceVoices,
            preferredLocaleTag = ZoyaLanguage.HINDI.ttsLocaleTag,
            selectedVoiceId = preferredId,
            voiceLocked = false,
            autoVoiceFallback = true,
            excludeVoiceIds = setOf(preferredId)
        )
        assertEquals("hi-in-x-hie-local", fallbackResolution.resolvedVoiceId)
        assertFalse(fallbackResolution.voiceUnavailable)
        assertNotNull(fallbackResolution.fallbackNotice)
        assertTrue(fallbackResolution.fallbackNotice!!.contains("preserved"))

        val geminiLikeVoices = listOf(
            VoiceCandidate("zephyr-female", "en-IN", isNetworkRequired = false, quality = 400),
            VoiceCandidate("kore-female", "en-IN", isNetworkRequired = false, quality = 400)
        )
        val zephyrFallback = FemaleTtsManager.resolveLockedVoiceSelection(
            candidates = geminiLikeVoices,
            preferredLocaleTag = ZoyaLanguage.ENGLISH.ttsLocaleTag,
            selectedVoiceId = "zephyr-female",
            voiceLocked = false,
            autoVoiceFallback = true,
            excludeVoiceIds = setOf("zephyr-female")
        )
        assertEquals("kore-female", zephyrFallback.resolvedVoiceId)
        assertFalse(zephyrFallback.voiceUnavailable)
    }

    @Test
    fun gemini429CooldownStartsAt30SecondsWithExponentialBackoffRetryAfterAndHindiStatus() {
        assertEquals(30, GeminiVoiceClient.calculateCooldownSeconds(consecutive429Count = 1))
        assertEquals(60, GeminiVoiceClient.calculateCooldownSeconds(consecutive429Count = 2))
        assertEquals(120, GeminiVoiceClient.calculateCooldownSeconds(consecutive429Count = 3))
        assertEquals(120, GeminiVoiceClient.calculateCooldownSeconds(consecutive429Count = 4))
        assertEquals(45, GeminiVoiceClient.calculateCooldownSeconds(consecutive429Count = 1, retryAfterHeaderSec = 45))
        assertEquals(
            42,
            GeminiVoiceClient.extractRetryAfterFromBody("""{"error":{"details":[{"retryDelay":"42s"}]}}""")
        )
        assertEquals(
            35,
            GeminiVoiceClient.extractRetryAfterFromBody("Please retry in 35s due to quota limits.")
        )

        val hindiMsg = GeminiVoiceClient.formatHindiCooldown(30)
        assertTrue(hindiMsg.contains("30"))
        assertTrue(hindiMsg.contains("429"))
        assertTrue(hindiMsg.contains("प्रतीक्षा"))
    }

    @Test
    fun geminiPayloadDisablesNativeAudioAndIgnoresInlineAudioParts() {
        val requestJson = GeminiPayloadCodec.buildRequestJson(
            history = listOf(ConversationTurn("user", "Hey Zoya")),
            userMessage = "Aaj ka weather batao",
            language = ZoyaLanguage.HINGLISH,
            disableNativeAudio = true
        )
        val genConfig = JSONObject(requestJson).getJSONObject("generationConfig")
        assertFalse(genConfig.has("speechConfig"))
        assertFalse(genConfig.optJSONArray("responseModalities")?.toString()?.contains("AUDIO") == true)

        val contaminated = JSONObject(requestJson).apply {
            getJSONObject("generationConfig")
                .put("responseModalities", JSONArray().put("TEXT").put("AUDIO"))
                .put("speechConfig", JSONObject().put("voiceName", "Aoede"))
        }.toString()

        val cleaned = JSONObject(GeminiPayloadCodec.enforceTextOnlyPayload(contaminated, disableNativeAudio = true))
        val cleanedConfig = cleaned.getJSONObject("generationConfig")
        assertFalse(cleanedConfig.has("speechConfig"))
        assertEquals("[\"TEXT\"]", cleanedConfig.getJSONArray("responseModalities").toString())

        val responseWithAudioPart = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      { "inlineData": { "mimeType": "audio/wav", "data": "UklGRg==" } },
                      { "text": "[EXPR:happy] जी बताइए, आज मैं आपकी क्या मदद करूँ?" }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()
        val parsed = GeminiPayloadCodec.parseCompanionReply(responseWithAudioPart)
        assertEquals("जी बताइए, आज मैं आपकी क्या मदद करूँ?", parsed?.speechReply)
    }
}
