package com.zoya.ai

import com.zoya.ai.data.AppLauncher
import com.zoya.ai.data.CompanionActionRouter
import com.zoya.ai.data.GeminiPayloadCodec
import com.zoya.ai.data.ParsedVoiceCommand
import com.zoya.ai.data.WakeGreetingMatcher
import com.zoya.ai.model.ZoyaActionIntent
import com.zoya.ai.model.ZoyaLanguage
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLauncherAndActionRouterTest {

    @Test
    fun parsesAllFiveRequiredTestCommands() {
        val ytWake = WakeGreetingMatcher.matchWakeOrCommand("Hey Zoya, YouTube kholo.")
        assertNotNull(ytWake?.inlineCommand)
        val ytCmd = CompanionActionRouter.parseCommand(ytWake!!.inlineCommand!!)
        assertTrue(ytCmd is ParsedVoiceCommand.YouTubeOpen)
        assertEquals(ZoyaActionIntent.OPEN_APP, CompanionActionRouter.classifyActionIntent(ytWake.inlineCommand!!))

        val igWake = WakeGreetingMatcher.matchWakeOrCommand("Hey Zoya, Instagram kholo.")
        assertNotNull(igWake?.inlineCommand)
        val igCmd = CompanionActionRouter.parseCommand(igWake!!.inlineCommand!!)
        assertTrue(igCmd is ParsedVoiceCommand.LaunchApp)
        assertEquals(
            "com.instagram.android",
            AppLauncher.resolveKnownPackage((igCmd as ParsedVoiceCommand.LaunchApp).appQuery)
        )
        assertEquals(ZoyaActionIntent.OPEN_APP, CompanionActionRouter.classifyActionIntent(igWake.inlineCommand!!))

        val waWake = WakeGreetingMatcher.matchWakeOrCommand("Hey Zoya, WhatsApp kholo.")
        assertNotNull(waWake?.inlineCommand)
        val waCmd = CompanionActionRouter.parseCommand(waWake!!.inlineCommand!!)
        assertTrue(waCmd is ParsedVoiceCommand.LaunchApp)
        assertEquals(
            "com.whatsapp",
            AppLauncher.resolveKnownPackage((waCmd as ParsedVoiceCommand.LaunchApp).appQuery)
        )

        val chromeWake = WakeGreetingMatcher.matchWakeOrCommand("Hey Zoya, Chrome kholo.")
        assertNotNull(chromeWake?.inlineCommand)
        val chromeCmd = CompanionActionRouter.parseCommand(chromeWake!!.inlineCommand!!)
        assertTrue(chromeCmd is ParsedVoiceCommand.LaunchApp)
        assertEquals(
            "com.android.chrome",
            AppLauncher.resolveKnownPackage((chromeCmd as ParsedVoiceCommand.LaunchApp).appQuery)
        )

        val ytSearchWake = WakeGreetingMatcher.matchWakeOrCommand("Hey Zoya, YouTube par gana search karo.")
        assertNotNull(ytSearchWake?.inlineCommand)
        val ytSearchCmd = CompanionActionRouter.parseCommand(ytSearchWake!!.inlineCommand!!)
        assertTrue(ytSearchCmd is ParsedVoiceCommand.AskYouTubeSongQuery)
        assertEquals(
            ZoyaActionIntent.PLAY_YOUTUBE_SEARCH,
            CompanionActionRouter.classifyActionIntent(ytSearchWake.inlineCommand!!)
        )

        val ytSpecificWake = WakeGreetingMatcher.matchWakeOrCommand("Hey Zoya, YouTube par Kesariya search karo.")
        val ytSpecificCmd = CompanionActionRouter.parseCommand(ytSpecificWake!!.inlineCommand!!)
        assertTrue(ytSpecificCmd is ParsedVoiceCommand.YouTubeSearch)
        assertEquals("Kesariya", (ytSpecificCmd as ParsedVoiceCommand.YouTubeSearch).query)
    }

    @Test
    fun resolvesHindiHinglishEnglishAppCommandsAndPackages() {
        assertTrue(CompanionActionRouter.parseCommand("YouTube open karo.") is ParsedVoiceCommand.YouTubeOpen)
        assertTrue(CompanionActionRouter.parseCommand("Settings kholo.") is ParsedVoiceCommand.OpenSettings)
        assertTrue(CompanionActionRouter.parseCommand("Camera open karo.") is ParsedVoiceCommand.OpenCamera)

        val chromeOpen = CompanionActionRouter.parseCommand("Chrome open karo.")
        assertTrue(chromeOpen is ParsedVoiceCommand.LaunchApp)
        assertEquals("com.android.chrome", AppLauncher.resolveKnownPackage((chromeOpen as ParsedVoiceCommand.LaunchApp).appQuery))

        val politeIg = CompanionActionRouter.parseCommand("Can you please open Instagram app")
        assertTrue(politeIg is ParsedVoiceCommand.LaunchApp)
        assertEquals("com.instagram.android", AppLauncher.resolveKnownPackage((politeIg as ParsedVoiceCommand.LaunchApp).appQuery))

        assertEquals("com.phonepe.app", AppLauncher.resolveKnownPackage("PhonePe app"))
        assertEquals("com.google.android.youtube", AppLauncher.resolveKnownPackage("यूट्यूब"))
        assertEquals("com.whatsapp", AppLauncher.resolveKnownPackage("व्हाट्सऐप"))
    }

    @Test
    fun parsesStructuredGeminiExecuteAndroidActionAndRescuesExactRefusal() {
        val payload = GeminiPayloadCodec.buildRequestJson(
            history = emptyList(),
            userMessage = "YouTube open karo",
            language = ZoyaLanguage.HINGLISH,
            includeTools = true
        )
        val fnDecls = JSONObject(payload)
            .getJSONArray("tools")
            .getJSONObject(0)
            .getJSONArray("functionDeclarations")
        val fnNames = (0 until fnDecls.length()).map { fnDecls.getJSONObject(it).getString("name") }
        assertTrue(fnNames.contains("execute_android_action"))

        val fnCallJson = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      {
                        "functionCall": {
                          "name": "execute_android_action",
                          "args": {
                            "action_type": "OPEN_APP",
                            "app_name": "YouTube"
                          }
                        }
                      },
                      {
                        "text": "[EXPR:happy] जी Rehan Boss, YouTube खोल रही हूँ।"
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()
        val parsedFn = GeminiPayloadCodec.parseCompanionReply(fnCallJson)
        assertNotNull(parsedFn)
        assertEquals("execute_android_action", parsedFn?.toolCalls?.firstOrNull()?.name)
        assertEquals("OPEN_APP", parsedFn?.toolCalls?.firstOrNull()?.args?.get("action_type"))
        assertEquals("YouTube", parsedFn?.toolCalls?.firstOrNull()?.args?.get("app_name"))

        val inlineJsonResponse = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      {
                        "text": "{\"action_type\":\"OPEN_APP\",\"app_name\":\"Instagram\",\"reply\":\"जी Rehan Boss, Instagram खोल रही हूँ।\"}"
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()
        val parsedInlineJson = GeminiPayloadCodec.parseCompanionReply(inlineJsonResponse)
        assertEquals("execute_android_action", parsedInlineJson?.toolCalls?.firstOrNull()?.name)
        assertEquals("Instagram", parsedInlineJson?.toolCalls?.firstOrNull()?.args?.get("app_name"))
        assertFalse(parsedInlineJson?.speechReply?.contains("action_type") == true)

        val exactReportedRefusal =
            "Rehan Boss, main ek AI hoon aur mere paas aapke device ke apps ko direct control karne ki access nahi hai. Aap please khud se YouTube open kar lijiye."
        val rescuedYt = CompanionActionRouter.fallbackActionIntentIfGeminiRefused(
            userTranscript = "Zoya please YouTube open karo",
            geminiReply = exactReportedRefusal
        )
        assertTrue(rescuedYt is ParsedVoiceCommand.YouTubeOpen)

        val rescuedWa = CompanionActionRouter.fallbackActionIntentIfGeminiRefused(
            userTranscript = "WhatsApp mere phone me khol do",
            geminiReply = exactReportedRefusal
        )
        assertTrue(rescuedWa is ParsedVoiceCommand.LaunchApp)
        assertEquals("com.whatsapp", AppLauncher.resolveKnownPackage((rescuedWa as ParsedVoiceCommand.LaunchApp).appQuery))

        val instruction = GeminiPayloadCodec.buildSystemInstruction(ZoyaLanguage.HINGLISH)
        assertTrue(instruction.contains("execute_android_action"))
        assertTrue(instruction.contains("direct control karne ki access nahi hai"))
    }
}
