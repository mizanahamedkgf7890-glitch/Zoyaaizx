package com.zoya.ai

import com.zoya.ai.model.VoiceSettings
import com.zoya.ai.voice.FemaleTtsManager
import com.zoya.ai.voice.VoiceCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FemaleVoiceSelectorTest {

    @Test
    fun selectsOfflineFemaleHindiVoiceOverMaleOrNetworkVoices() {
        val voices = listOf(
            VoiceCandidate("hi-in-x-hid-local", "hi-IN", isNetworkRequired = false, quality = 400),
            VoiceCandidate("hi-in-x-hia-network", "hi-IN", isNetworkRequired = true, quality = 500),
            VoiceCandidate("hi-in-x-hia-local", "hi-IN", isNetworkRequired = false, quality = 400),
            VoiceCandidate("en-us-x-sfg-local", "en-US", isNetworkRequired = false, quality = 400)
        )

        val selected = FemaleTtsManager.selectBestFemaleVoice(voices, "hi-IN")
        assertEquals("hi-in-x-hia-local", selected?.id)
    }

    @Test
    fun selectsIndianEnglishFemaleVoiceForHinglish() {
        val voices = listOf(
            VoiceCandidate("en-in-x-enb-local", "en-IN", isNetworkRequired = false, quality = 400),
            VoiceCandidate("en-in-x-ena-local", "en-IN", isNetworkRequired = false, quality = 400),
            VoiceCandidate("en-us-x-sfg-local", "en-US", isNetworkRequired = false, quality = 400)
        )

        val selected = FemaleTtsManager.selectBestFemaleVoice(voices, "en-IN")
        assertEquals("en-in-x-ena-local", selected?.id)
    }

    @Test
    fun returnsNullWhenDeviceHasNoVoices() {
        assertNull(FemaleTtsManager.selectBestFemaleVoice(emptyList(), "en-IN"))
    }

    @Test
    fun defaultVoiceSettingsMatchSoftFemaleSpecification() {
        val defaults = VoiceSettings()
        assertNull(defaults.selectedVoiceId)
        assertEquals(0.92f, defaults.speed, 0.001f)
        assertEquals(1.06f, defaults.pitch, 0.001f)
    }

    @Test
    fun detectsFemaleAndMaleVoiceHintsAccurately() {
        assertTrue(FemaleTtsManager.isLikelyFemaleVoice("hi-in-x-hia-local"))
        assertFalse(FemaleTtsManager.isLikelyMaleVoice("hi-in-x-hia-local"))
        assertTrue(FemaleTtsManager.isLikelyMaleVoice("en-in-x-enb-local"))
        assertFalse(FemaleTtsManager.isLikelyFemaleVoice("en-in-x-enb-local"))
    }

    @Test
    fun splitsHindiAndEnglishSentencesForNaturalPauses() {
        val parts = FemaleTtsManager.splitIntoNaturalSentences(
            "Namaste! Main Zoya hoon. आज मौसम बहुत अच्छा है। How can I help?"
        )
        assertEquals(4, parts.size)
        assertEquals("Namaste!", parts[0])
        assertEquals("आज मौसम बहुत अच्छा है।", parts[2])
    }
}
