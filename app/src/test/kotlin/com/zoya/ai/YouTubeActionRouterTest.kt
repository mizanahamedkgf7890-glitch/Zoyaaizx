package com.zoya.ai

import com.zoya.ai.data.CompanionActionRouter
import com.zoya.ai.data.GeminiPayloadCodec
import com.zoya.ai.data.ParsedVoiceCommand
import com.zoya.ai.data.WakeGreetingMatcher
import com.zoya.ai.model.ZoyaActionIntent
import com.zoya.ai.model.ZoyaLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeActionRouterTest {

    @Test
    fun parsesAllRequiredHindiHinglishAndEnglishYouTubeCommands() {
        val heyOpenYt = WakeGreetingMatcher.matchWakeOrCommand("Hey Zoya, YouTube kholo.")
        assertNotNull(heyOpenYt)
        val openYtCmd = CompanionActionRouter.parseCommand(heyOpenYt!!.inlineCommand!!)
        assertTrue(openYtCmd is ParsedVoiceCommand.YouTubeOpen)
        assertEquals(ZoyaActionIntent.OPEN_APP, CompanionActionRouter.classifyActionIntent("YouTube kholo"))

        val arijitLagao = CompanionActionRouter.parseCommand("Zoya, Arijit Singh ka gana lagao.")
        assertTrue(arijitLagao is ParsedVoiceCommand.YouTubeSearch)
        assertEquals("Arijit Singh song", (arijitLagao as ParsedVoiceCommand.YouTubeSearch).query)
        assertEquals("Arijit Singh", arijitLagao.displayQuery)
        assertTrue(arijitLagao.isSongRequest)
        assertEquals(
            ZoyaActionIntent.PLAY_YOUTUBE_SEARCH,
            CompanionActionRouter.classifyActionIntent("Zoya, Arijit Singh ka gana lagao.")
        )

        val arijitChalao = CompanionActionRouter.parseCommand("Zoya Arijit Singh ka gana chalao")
        assertTrue(arijitChalao is ParsedVoiceCommand.YouTubeSearch)
        assertEquals("Arijit Singh song", (arijitChalao as ParsedVoiceCommand.YouTubeSearch).query)
        assertEquals("Arijit Singh", arijitChalao.displayQuery)
        assertTrue(arijitChalao.isSongRequest)

        val arijitOnYt = CompanionActionRouter.parseCommand("Zoya, YouTube par Arijit Singh ka gana lagao.")
        assertTrue(arijitOnYt is ParsedVoiceCommand.YouTubeSearch)
        assertEquals("Arijit Singh song", (arijitOnYt as ParsedVoiceCommand.YouTubeSearch).query)
        assertEquals("Arijit Singh", arijitOnYt.displayQuery)
        assertTrue(arijitOnYt.isSongRequest)

        val kesariyaOnYt = CompanionActionRouter.parseCommand("Zoya, play Kesariya on YouTube")
        assertTrue(kesariyaOnYt is ParsedVoiceCommand.YouTubeSearch)
        assertEquals("Kesariya", (kesariyaOnYt as ParsedVoiceCommand.YouTubeSearch).query)
        assertTrue(kesariyaOnYt.isSongRequest)

        val kesariyaSearch = CompanionActionRouter.parseCommand("Zoya, Kesariya search karo.")
        assertTrue(kesariyaSearch is ParsedVoiceCommand.YouTubeSearch)
        assertEquals("Kesariya", (kesariyaSearch as ParsedVoiceCommand.YouTubeSearch).query)
        assertEquals(
            ZoyaActionIntent.SEARCH_YOUTUBE,
            CompanionActionRouter.classifyActionIntent("Zoya, Kesariya search karo.")
        )

        val romanticSearch = CompanionActionRouter.parseCommand("YouTube par romantic songs search karo")
        assertTrue(romanticSearch is ParsedVoiceCommand.YouTubeSearch)
        assertEquals("romantic songs", (romanticSearch as ParsedVoiceCommand.YouTubeSearch).query)

        val hindiSongsSearch = CompanionActionRouter.parseCommand("Zoya, YouTube par Hindi songs search karo.")
        assertTrue(hindiSongsSearch is ParsedVoiceCommand.YouTubeSearch)
        assertEquals("Hindi songs", (hindiSongsSearch as ParsedVoiceCommand.YouTubeSearch).query)
    }

    @Test
    fun asksWhichSongWhenSongNameIsMissingAndHandlesFollowUp() {
        val missingYt = CompanionActionRouter.parseCommand("Zoya YouTube par gana lagao")
        assertTrue(missingYt is ParsedVoiceCommand.AskYouTubeSongQuery)

        val missingPlain = CompanionActionRouter.parseCommand("gana lagao")
        assertTrue(missingPlain is ParsedVoiceCommand.AskYouTubeSongQuery)

        val missingPlaySong = CompanionActionRouter.parseCommand("play a song on YouTube")
        assertTrue(missingPlaySong is ParsedVoiceCommand.AskYouTubeSongQuery)

        val missingFavoriteSong = CompanionActionRouter.parseCommand("मेरा पसंदीदा गाना खोजो")
        assertTrue(missingFavoriteSong is ParsedVoiceCommand.AskYouTubeSongQuery)

        val followUp = CompanionActionRouter.extractFollowUpSongQuery("Kesariya")
        assertTrue(followUp is ParsedVoiceCommand.YouTubeSearch)
        assertEquals("Kesariya", (followUp as ParsedVoiceCommand.YouTubeSearch).query)
        assertTrue(followUp.isSongRequest)
    }

    @Test
    fun classifiesAllActionRouterIntentsProperly() {
        assertEquals(ZoyaActionIntent.OPEN_APP, CompanionActionRouter.classifyActionIntent("Instagram kholo"))
        assertEquals(ZoyaActionIntent.OPEN_APP, CompanionActionRouter.classifyActionIntent("YouTube kholo"))
        assertEquals(
            ZoyaActionIntent.PLAY_YOUTUBE_SEARCH,
            CompanionActionRouter.classifyActionIntent("Zoya Arijit Singh ka gana chalao")
        )
        assertEquals(
            ZoyaActionIntent.SEARCH_YOUTUBE,
            CompanionActionRouter.classifyActionIntent("Zoya, Kesariya search karo.")
        )
        assertEquals(ZoyaActionIntent.CALL_CONTACT, CompanionActionRouter.classifyActionIntent("Rahul ko call karo"))
        assertEquals(
            ZoyaActionIntent.GENERAL_CONVERSATION,
            CompanionActionRouter.classifyActionIntent("Aaj mera mood thoda low hai")
        )
    }

    @Test
    fun buildsProperlyEncodedYouTubeSearchUrls() {
        val url = CompanionActionRouter.buildSafeYouTubeSearchUrl("Arijit Singh songs")
        assertEquals("https://www.youtube.com/results?search_query=Arijit+Singh+songs", url)
        assertFalse(url.contains(" "))
    }

    @Test
    fun parsesFallbackGeminiActionTagAndRescuesRefusals() {
        val responseWithActionTag = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      {
                        "text": "[EXPR:happy] [ACTION:PLAY_YOUTUBE_SEARCH|query=Kesariya] Ji, YouTube par Kesariya search kar rahi hoon."
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val parsed = GeminiPayloadCodec.parseCompanionReply(responseWithActionTag)
        assertNotNull(parsed)
        assertEquals(1, parsed?.toolCalls?.size)
        assertEquals("search_youtube", parsed?.toolCalls?.get(0)?.name)
        assertEquals("Kesariya", parsed?.toolCalls?.get(0)?.args?.get("query"))
        assertEquals("true", parsed?.toolCalls?.get(0)?.args?.get("is_song_request"))
        assertFalse(parsed?.speechReply?.contains("[ACTION:") == true)

        val rescued = CompanionActionRouter.fallbackYouTubeIntentIfGeminiRefused(
            userTranscript = "Zoya Arijit Singh ka gana chalao",
            geminiReply = "I cannot play songs on YouTube directly."
        )
        assertTrue(rescued is ParsedVoiceCommand.YouTubeSearch)

        val notRescued = CompanionActionRouter.fallbackYouTubeIntentIfGeminiRefused(
            userTranscript = "Aaj mausam kaisa hai?",
            geminiReply = "I cannot access live weather."
        )
        assertNull(notRescued)

        val instruction = GeminiPayloadCodec.buildSystemInstruction(ZoyaLanguage.HINGLISH)
        assertTrue(instruction.contains("PLAY_YOUTUBE_SEARCH"))
        assertTrue(instruction.contains("SEARCH_YOUTUBE"))
        assertTrue(instruction.contains("NEVER say you cannot open YouTube"))
    }
}
