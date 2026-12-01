package com.zoya.ai

import com.zoya.ai.data.CompanionActionRouter
import com.zoya.ai.data.ContactCallManager
import com.zoya.ai.data.EntertainmentEngine
import com.zoya.ai.data.GeminiPayloadCodec
import com.zoya.ai.data.ParsedVoiceCommand
import com.zoya.ai.model.EntertainmentMode
import com.zoya.ai.model.VoiceGameType
import com.zoya.ai.model.ZoyaLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EntertainmentAndAssistantUpdateTest {

    @Test
    fun parsesZoyaCommaAppCommandsAndCallCommands() {
        val insta = CompanionActionRouter.parseCommand("Zoya, Instagram kholo")
        assertTrue(insta is ParsedVoiceCommand.LaunchApp)
        assertEquals("Instagram", (insta as ParsedVoiceCommand.LaunchApp).appQuery)

        val whatsapp = CompanionActionRouter.parseCommand("WhatsApp kholo")
        assertTrue(whatsapp is ParsedVoiceCommand.LaunchApp)
        assertEquals("WhatsApp", (whatsapp as ParsedVoiceCommand.LaunchApp).appQuery)

        val chrome = CompanionActionRouter.parseCommand("Chrome kholo")
        assertTrue(chrome is ParsedVoiceCommand.LaunchApp)
        assertEquals("Chrome", (chrome as ParsedVoiceCommand.LaunchApp).appQuery)

        val callRahul = CompanionActionRouter.parseCommand("Zoya, Rahul ko call karo.")
        assertTrue(callRahul is ParsedVoiceCommand.CallContact)
        assertEquals("Rahul", (callRahul as ParsedVoiceCommand.CallContact).contactQuery)
    }

    @Test
    fun parsesEntertainmentModeAndActivityCommands() {
        val openEnt = CompanionActionRouter.parseCommand("Entertainment mode kholo")
        assertTrue(openEnt is ParsedVoiceCommand.OpenEntertainment)

        val joke = CompanionActionRouter.parseCommand("Zoya, joke sunao")
        assertEquals(ParsedVoiceCommand.OpenEntertainment(EntertainmentMode.JOKES), joke)

        val story = CompanionActionRouter.parseCommand("Kahani sunao")
        assertEquals(ParsedVoiceCommand.OpenEntertainment(EntertainmentMode.STORIES), story)

        val riddle = CompanionActionRouter.parseCommand("Paheli pucho")
        assertEquals(ParsedVoiceCommand.OpenEntertainment(EntertainmentMode.RIDDLES), riddle)

        val quiz = CompanionActionRouter.parseCommand("GK quiz khelo")
        assertEquals(ParsedVoiceCommand.OpenEntertainment(EntertainmentMode.GK_QUIZ), quiz)

        val game = CompanionActionRouter.parseCommand("Word chain khelo")
        assertEquals(ParsedVoiceCommand.OpenEntertainment(EntertainmentMode.VOICE_GAMES), game)

        val motivate = CompanionActionRouter.parseCommand("Motivate me")
        assertEquals(ParsedVoiceCommand.OpenEntertainment(EntertainmentMode.MOTIVATION), motivate)
    }

    @Test
    fun supportsHindiDevanagariCallConfirmations() {
        assertTrue(ContactCallManager.isVoiceConfirmationPositive("हाँ"))
        assertTrue(ContactCallManager.isVoiceConfirmationPositive("जी हाँ कॉल करो"))
        assertTrue(ContactCallManager.isVoiceConfirmationNegative("नहीं"))
        assertTrue(ContactCallManager.isVoiceConfirmationNegative("कैंसल"))
        assertFalse(ContactCallManager.isVoiceConfirmationPositive("नहीं"))
    }

    @Test
    fun parsesGeminiEntertainmentAndEvaluatesQuizAndWordChain() {
        val raw = """
            [TITLE]Space Trivia[/TITLE]
            [BODY]Which planet is known as the Red Planet?[/BODY]
            [OPTIONS]Venus|Mars|Jupiter|Saturn[/OPTIONS]
            [ANSWER]Mars[/ANSWER]
            [EXPLAIN]Iron oxide dust gives Mars its reddish look.[/EXPLAIN]
        """.trimIndent()

        val parsed = EntertainmentEngine.parseGeminiEntertainmentResponse(raw, EntertainmentMode.GK_QUIZ)
        assertNotNull(parsed)
        assertEquals("Space Trivia", parsed?.title)
        assertEquals(4, parsed?.options?.size)
        assertEquals("Mars", parsed?.answer)

        val evalOptionB = EntertainmentEngine.evaluateAnswer(
            userResponse = "option B",
            expectedAnswer = parsed!!.answer,
            options = parsed.options,
            explanation = parsed.explanation
        )
        assertTrue(evalOptionB.isCorrect)
        assertEquals(10, evalOptionB.pointsAwarded)

        val wrongEval = EntertainmentEngine.evaluateAnswer(
            userResponse = "Venus",
            expectedAnswer = parsed.answer,
            options = parsed.options,
            explanation = parsed.explanation
        )
        assertFalse(wrongEval.isCorrect)

        val wcOk = EntertainmentEngine.evaluateWordChainTurn("Apple", "Zoya", listOf("zoya"))
        assertTrue(wcOk.accepted)
        assertNotNull(wcOk.zoyaReplyWord)
        assertTrue(wcOk.zoyaReplyWord!!.startsWith("E", ignoreCase = true))

        val wcWrong = EntertainmentEngine.evaluateWordChainTurn("Mango", "Zoya", listOf("zoya"))
        assertFalse(wcWrong.accepted)

        val fallback = EntertainmentEngine.getOfflineFallback(
            mode = EntertainmentMode.JOKES,
            voiceGameType = VoiceGameType.WORD_CHAIN,
            language = ZoyaLanguage.HINGLISH,
            roundIndex = 0
        )
        assertTrue(fallback.body.isNotBlank())

        val toolsJson = GeminiPayloadCodec.buildToolDeclarations().toString()
        assertTrue(toolsJson.contains("open_entertainment_mode"))
    }
}
