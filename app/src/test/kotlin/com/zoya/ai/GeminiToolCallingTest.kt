package com.zoya.ai

import com.zoya.ai.data.GeminiPayloadCodec
import com.zoya.ai.model.CodingLanguageOption
import com.zoya.ai.model.ZoyaLanguage
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiToolCallingTest {

    @Test
    fun buildRequestIncludesToolDeclarationsWhenEnabled() {
        val payload = GeminiPayloadCodec.buildRequestJson(
            history = emptyList(),
            userMessage = "Papa ko call karo aur YouTube kholo",
            language = ZoyaLanguage.HINGLISH,
            includeTools = true
        )
        val root = JSONObject(payload)
        val tools = root.getJSONArray("tools")
        val fnDecls = tools.getJSONObject(0).getJSONArray("functionDeclarations")
        val names = (0 until fnDecls.length()).map { fnDecls.getJSONObject(it).getString("name") }

        assertTrue(names.contains("search_youtube"))
        assertTrue(names.contains("control_media"))
        assertTrue(names.contains("call_contact"))
        assertTrue(names.contains("control_phone"))
        assertTrue(names.contains("open_coding_assistant"))
        assertTrue(names.contains("save_user_preference"))
    }

    @Test
    fun parseCompanionReplyExtractsMultiStepFunctionCalls() {
        val responseJson = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      {
                        "functionCall": {
                          "name": "search_youtube",
                          "args": { "query": "Arijit Singh songs" }
                        }
                      },
                      {
                        "functionCall": {
                          "name": "control_phone",
                          "args": { "action": "set_volume", "volume_percent": "70" }
                        }
                      },
                      {
                        "text": "[EXPR:happy] Zaroor Boss! YouTube par search karke volume 70% kar diya hai."
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val parsed = GeminiPayloadCodec.parseCompanionReply(responseJson)
        assertNotNull(parsed)
        assertEquals(2, parsed?.toolCalls?.size)
        assertEquals("search_youtube", parsed?.toolCalls?.get(0)?.name)
        assertEquals("Arijit Singh songs", parsed?.toolCalls?.get(0)?.args?.get("query"))
        assertEquals("control_phone", parsed?.toolCalls?.get(1)?.name)
        assertEquals("70", parsed?.toolCalls?.get(1)?.args?.get("volume_percent"))
    }

    @Test
    fun buildCodingRequestTargetsRequestedStack() {
        val payload = GeminiPayloadCodec.buildCodingRequestJson(
            languageOption = CodingLanguageOption.KOTLIN,
            taskPrompt = "Write a Jetpack Compose card",
            errorText = "Unresolved reference: Surface",
            currentFilePath = "src/Main.kt",
            currentFileContent = "fun main() {}"
        )
        val json = JSONObject(payload)
        val promptText = json.getJSONArray("contents")
            .getJSONObject(0)
            .getJSONArray("parts")
            .getJSONObject(0)
            .getString("text")

        assertTrue(promptText.contains("Kotlin"))
        assertTrue(promptText.contains("Unresolved reference: Surface"))
        assertTrue(promptText.contains("src/Main.kt"))
    }
}
