package com.zoya.ai

import com.zoya.ai.data.GeminiPayloadCodec
import com.zoya.ai.data.GeminiVoiceClient
import com.zoya.ai.model.ConversationTurn
import com.zoya.ai.model.ZoyaLanguage
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiPayloadCodecTest {

    @Test
    fun trimHistoryCapsTurnsForLowRamDevices() {
        val longHistory = (1..16).map { index ->
            ConversationTurn(
                role = if (index % 2 == 1) "user" else "model",
                text = "Turn $index"
            )
        }
        val trimmed = GeminiPayloadCodec.trimHistory(longHistory)
        assertEquals(GeminiPayloadCodec.MAX_HISTORY_TURNS, trimmed.size)
        assertEquals("Turn 7", trimmed.first().text)
        assertEquals("Turn 16", trimmed.last().text)

        val voiceTrimmed = GeminiPayloadCodec.trimVoiceHistory(longHistory)
        assertEquals(GeminiPayloadCodec.MAX_VOICE_HISTORY_TURNS, voiceTrimmed.size)
        assertEquals("Turn 11", voiceTrimmed.first().text)
        assertEquals("Turn 16", voiceTrimmed.last().text)
    }

    @Test
    fun buildRequestJsonIncludesLanguageInstructionAndLatestUserPrompt() {
        val history = listOf(
            ConversationTurn("user", "Namaste Zoya"),
            ConversationTurn("model", "Namaste! Kaise madad kar sakti hoon?")
        )

        val payload = GeminiPayloadCodec.buildRequestJson(
            history = history,
            userMessage = "Aaj mausam kaisa hai?",
            language = ZoyaLanguage.HINGLISH
        )

        val json = JSONObject(payload)
        val systemText = json.getJSONObject("system_instruction")
            .getJSONArray("parts")
            .getJSONObject(0)
            .getString("text")
        assertTrue(systemText.contains("Hinglish"))

        val contents = json.getJSONArray("contents")
        assertEquals(3, contents.length())
        assertEquals("Aaj mausam kaisa hai?", contents.getJSONObject(2).getJSONArray("parts").getJSONObject(0).getString("text"))
    }

    @Test
    fun extractReplyTextStripsMarkdownForCleanTts() {
        val sampleResponse = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      { "text": "**Bilkul!** Aaj ka din *bahut* achha rahega." }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val reply = GeminiPayloadCodec.extractReplyText(sampleResponse)
        assertEquals("Bilkul! Aaj ka din bahut achha rahega.", reply)
    }

    @Test
    fun extractErrorMessageHandlesApiErrorPayload() {
        val errorJson = """
            {
              "error": {
                "code": 400,
                "message": "API key not valid."
              }
            }
        """.trimIndent()

        assertEquals("API key not valid.", GeminiPayloadCodec.extractErrorMessage(errorJson))
        assertNull(GeminiPayloadCodec.extractErrorMessage("{}"))
    }

    @Test
    fun containsDevanagariDetectsHindiScript() {
        assertTrue(GeminiPayloadCodec.containsDevanagari("नमस्ते, मैं ज़ोया हूँ।"))
        assertFalse(GeminiPayloadCodec.containsDevanagari("Hello, main Zoya hoon."))
    }

    @Test
    fun streamingSentenceExtractorEmitsCleanSentencesAndHoldsIncompleteTags() {
        val buf = StringBuilder("[EXPR:hap")
        assertTrue(GeminiVoiceClient.consumeReadyStreamSentences(buf, isFinalFlush = false).isEmpty())

        buf.append("py] जी Rehan Boss! आज मौसम बहुत अच्छा ")
        val firstBatch = GeminiVoiceClient.consumeReadyStreamSentences(buf, isFinalFlush = false)
        assertEquals(listOf("जी Rehan Boss!"), firstBatch)
        assertEquals("आज मौसम बहुत अच्छा ", buf.toString())

        buf.append("है।")
        val tailBatch = GeminiVoiceClient.consumeReadyStreamSentences(buf, isFinalFlush = true)
        assertEquals(listOf("आज मौसम बहुत अच्छा है।"), tailBatch)
        assertEquals("", buf.toString())

        val actionBuf = StringBuilder("[ACTION:OPEN_APP|app_name=YouTube] YouTube खोल रही हूँ।")
        assertTrue(GeminiVoiceClient.consumeReadyStreamSentences(actionBuf, isFinalFlush = false).isEmpty())
    }
}
