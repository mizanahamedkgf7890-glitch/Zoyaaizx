package com.zoya.ai

import com.zoya.ai.data.CompanionActionRouter
import com.zoya.ai.data.ContactCallManager
import com.zoya.ai.data.MediaControlAction
import com.zoya.ai.data.ParsedVoiceCommand
import com.zoya.ai.data.WakeGreetingMatcher
import com.zoya.ai.model.ContactCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceCommandRoutingTest {

    @Test
    fun wakeMatcherSplitsStandaloneAndInlineCommands() {
        val standalone = WakeGreetingMatcher.matchWakeOrCommand("Hey Zoya")
        assertNotNull(standalone)
        assertNull(standalone?.inlineCommand)
        assertEquals(WakeGreetingMatcher.HEY_GREETING, standalone?.greetingText)

        val inlineYt = WakeGreetingMatcher.matchWakeOrCommand("Hey Zoya, YouTube kholo")
        assertNotNull(inlineYt)
        assertEquals("YouTube kholo", inlineYt?.inlineCommand)

        val inlineCall = WakeGreetingMatcher.matchWakeOrCommand("Hey Zoya, Papa ko call karo")
        assertNotNull(inlineCall)
        assertEquals("Papa ko call karo", inlineCall?.inlineCommand)
    }

    @Test
    fun routesYouTubeSongsMediaAndPhoneControlCommands() {
        val ytOpen = CompanionActionRouter.parseCommand("YouTube kholo")
        assertTrue(ytOpen is ParsedVoiceCommand.YouTubeOpen)

        val songSearch = CompanionActionRouter.parseCommand("Arijit Singh ka song search karo")
        assertTrue(songSearch is ParsedVoiceCommand.YouTubeSearch)
        assertEquals("Arijit Singh song", (songSearch as ParsedVoiceCommand.YouTubeSearch).query)

        val pause = CompanionActionRouter.parseCommand("music pause karo")
        assertEquals(ParsedVoiceCommand.MediaControl(MediaControlAction.PAUSE), pause)

        val callPapa = CompanionActionRouter.parseCommand("Papa ko call karo")
        assertTrue(callPapa is ParsedVoiceCommand.CallContact)
        assertEquals("Papa", (callPapa as ParsedVoiceCommand.CallContact).contactQuery)

        val torchOn = CompanionActionRouter.parseCommand("flashlight on karo")
        assertEquals(ParsedVoiceCommand.Flashlight(true), torchOn)

        val volSet = CompanionActionRouter.parseCommand("volume 75% karo")
        assertEquals(ParsedVoiceCommand.SetVolume(75), volSet)

        val wifi = CompanionActionRouter.parseCommand("wifi settings kholo")
        assertEquals(ParsedVoiceCommand.OpenWifi, wifi)

        val bt = CompanionActionRouter.parseCommand("bluetooth open")
        assertEquals(ParsedVoiceCommand.OpenBluetooth, bt)

        val shot = CompanionActionRouter.parseCommand("screenshot lo")
        assertEquals(ParsedVoiceCommand.TakeScreenshot, shot)

        assertEquals(ParsedVoiceCommand.TellTime, CompanionActionRouter.parseCommand("Zoya, समय बताओ."))
        assertEquals(ParsedVoiceCommand.TellTime, CompanionActionRouter.parseCommand("अब समय बताओ"))
        assertEquals(ParsedVoiceCommand.TellTime, CompanionActionRouter.parseCommand("time batao"))
        assertEquals(ParsedVoiceCommand.TellDate, CompanionActionRouter.parseCommand("Zoya, आज की तारीख बताओ"))

        val calc = CompanionActionRouter.parseCommand("Zoya, Calculator खोलो.")
        assertTrue(calc is ParsedVoiceCommand.LaunchApp)
    }

    @Test
    fun contactAliasesRankingAndVoiceConfirmationsWorkSafely() {
        val papaAliases = ContactCallManager.expandQueryAliases("Papa")
        assertTrue(papaAliases.contains("dad"))
        assertTrue(papaAliases.contains("father"))

        val ranked = ContactCallManager.rankCandidates(
            candidates = listOf(
                ContactCandidate("1", "Papa Office", "9999900001", "Work"),
                ContactCandidate("2", "Papa", "9999900002", "Mobile")
            ),
            rawQuery = "Papa"
        )
        assertEquals("Papa", ranked.first().displayName)

        assertTrue(ContactCallManager.isVoiceConfirmationPositive("Haan call karo"))
        assertTrue(ContactCallManager.isVoiceConfirmationPositive("Yes"))
        assertFalse(ContactCallManager.isVoiceConfirmationPositive("Nahi cancel"))
        assertTrue(ContactCallManager.isVoiceConfirmationNegative("Nahi rehne do"))
    }
}
