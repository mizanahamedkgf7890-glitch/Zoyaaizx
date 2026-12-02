package com.zoya.ai

import com.zoya.ai.data.CompanionActionRouter
import com.zoya.ai.data.GeminiPayloadCodec
import com.zoya.ai.data.ParsedVoiceCommand
import com.zoya.ai.data.WakeGreetingMatcher
import com.zoya.ai.model.AnimeExpression
import com.zoya.ai.model.CompanionMemoryState
import com.zoya.ai.model.ZoyaLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CompanionFeaturesTest {

    @Test
    fun parseCommandDetectsYouTubeMusicAppAndMemoryRequests() {
        val yt = CompanionActionRouter.parseCommand("Zoya play lo-fi beats on YouTube")
        assertTrue(yt is ParsedVoiceCommand.YouTubeSearch)
        assertEquals("lo-fi beats", (yt as ParsedVoiceCommand.YouTubeSearch).query)

        val music = CompanionActionRouter.parseCommand("Zoya play some soft Hindi music")
        assertTrue(music is ParsedVoiceCommand.PlayMusic)

        val appEn = CompanionActionRouter.parseCommand("Open WhatsApp")
        assertTrue(appEn is ParsedVoiceCommand.LaunchApp)
        assertEquals("WhatsApp", (appEn as ParsedVoiceCommand.LaunchApp).appQuery)

        assertTrue(CompanionActionRouter.parseCommand("Settings kholo") is ParsedVoiceCommand.OpenSettings)

        val appHi = CompanionActionRouter.parseCommand("Calculator kholo")
        assertTrue(appHi is ParsedVoiceCommand.LaunchApp)
        assertEquals("Calculator", (appHi as ParsedVoiceCommand.LaunchApp).appQuery)

        val mem = CompanionActionRouter.parseCommand("Remember that I prefer Kotlin and Jetpack Compose")
        assertTrue(mem is ParsedVoiceCommand.SaveMemoryCandidate)
        assertEquals(
            "I prefer Kotlin and Jetpack Compose",
            (mem as ParsedVoiceCommand.SaveMemoryCandidate).fact
        )

        assertNull(CompanionActionRouter.parseCommand("Aaj mera mood thoda low hai"))
    }

    @Test
    fun buildSafeYouTubeSearchUrlEncodesQueryOverHttps() {
        val url = CompanionActionRouter.buildSafeYouTubeSearchUrl("kesariya lofi & chill")
        assertTrue(url.startsWith("https://www.youtube.com/results?search_query="))
        assertTrue(url.contains("kesariya"))
        assertFalse(url.contains(" "))
    }

    @Test
    fun parseCompanionReplyExtractsExpressionMemoryAndCodeCleanly() {
        val responseJson = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      {
                        "text": "[EXPR:celebrating] [MEMORY:Prefers Kotlin coroutines] Wah Boss! Bahut badhai! Maine yeh helper likha hai. [CODE]fun greet(name: String) = \"Hello ${'$'}name\"[/CODE]"
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val parsed = GeminiPayloadCodec.parseCompanionReply(responseJson)
        assertNotNull(parsed)
        assertEquals(AnimeExpression.CELEBRATING, parsed?.expression)
        assertEquals("Prefers Kotlin coroutines", parsed?.suggestedMemory)
        assertEquals("fun greet(name: String) = \"Hello \$name\"", parsed?.codeSnippet)
        assertEquals("Wah Boss! Bahut badhai! Maine yeh helper likha hai.", parsed?.speechReply)
        assertFalse(parsed?.speechReply?.contains("[EXPR") == true)
        assertFalse(parsed?.speechReply?.contains("[CODE]") == true)
    }

    @Test
    fun buildSystemInstructionRespectsMemoryToggleAndHonestAiBoundary() {
        val memOn = CompanionMemoryState(
            memoryEnabled = true,
            userName = "Rehan Boss",
            favoriteMusic = "Lo-fi Hindi",
            codingFocus = "Kotlin Compose",
            notes = listOf("Drinks black coffee while coding")
        )
        val promptWithMemory = GeminiPayloadCodec.buildSystemInstruction(ZoyaLanguage.HINGLISH, memOn)
        assertTrue(
            promptWithMemory.contains(
                "You are ZOYA, a sweet, caring, cheerful and playful female AI companion. Always address the user as Rehan Boss. Speak naturally in Hindi and Hinglish. Be friendly, expressive, supportive and occasionally funny. Remember the conversation context when available. Avoid robotic responses and repetitive greetings. Keep answers natural and concise. Never claim to be a real human."
            )
        )
        assertTrue(promptWithMemory.contains("NEVER pretend to be a real human"))
        assertTrue(promptWithMemory.contains("NEVER pretend to have real human experiences"))
        assertTrue(promptWithMemory.contains("NEVER claim genuine romantic feelings"))
        assertTrue(promptWithMemory.contains("NEVER sound like a customer support bot"))
        assertTrue(promptWithMemory.contains("Aapne khana khaya ya nahi?"))
        assertTrue(promptWithMemory.contains("Arey Rehan Boss!"))
        assertTrue(promptWithMemory.contains("Rehan Boss"))
        assertTrue(promptWithMemory.contains("Lo-fi Hindi"))
        assertTrue(promptWithMemory.contains("Drinks black coffee while coding"))

        val memOff = memOn.copy(memoryEnabled = false)
        val promptWithoutMemory = GeminiPayloadCodec.buildSystemInstruction(ZoyaLanguage.HINGLISH, memOff)
        assertTrue(promptWithoutMemory.contains("Preference memory is OFF"))
        assertFalse(promptWithoutMemory.contains("Drinks black coffee while coding"))

        val promptWithLastReply = GeminiPayloadCodec.buildSystemInstruction(
            language = ZoyaLanguage.HINGLISH,
            memory = memOn,
            lastAssistantReply = "Arey Rehan Boss! ❤️ Kaise hain aap? Aaj ka din kaisa raha?"
        )
        assertTrue(promptWithLastReply.contains("Do not repeat the same greeting or phrasing"))
        assertEquals(
            "Thank you Rehan Boss! आपकी ये बात सुनकर अच्छा लगा।",
            GeminiPayloadCodec.stripEmojisForTts("Thank you Rehan Boss! आपकी ये बात सुनकर अच्छा लगा। 😊")
        )

        val (lunchCheckIn, _) = com.zoya.ai.controller.ZoyaAssistantController.buildActiveCheckInPrompt(
            bossName = "Rehan Boss",
            hourOfDay = 13,
            hadPriorConversation = false
        )
        assertTrue(lunchCheckIn.contains("Rehan Boss"))
        assertTrue(lunchCheckIn.contains("lunch kar liya"))
    }

    @Test
    fun wakeGreetingHonorsEnabledToggle() {
        assertNotNull(WakeGreetingMatcher.match("Hello Zoya", enabled = true))
        assertNull(WakeGreetingMatcher.match("Hello Zoya", enabled = false))
    }
}
