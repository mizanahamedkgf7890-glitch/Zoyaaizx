package com.zoya.ai

import com.zoya.ai.controller.ZoyaAssistantController
import com.zoya.ai.data.CompanionActionRouter
import com.zoya.ai.data.ParsedVoiceCommand
import com.zoya.ai.data.WakeGreetingMatcher
import com.zoya.ai.voice.OfflineWakeWordEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HandsFreeWakeAndContinuousTest {

    @Test
    fun matchesHandsFreeWakePhrasesAndInlineCommands() {
        val standalone = WakeGreetingMatcher.matchWakeOrCommand("Hey Zoya!")
        assertNotNull(standalone)
        assertEquals("Hey Zoya", standalone?.triggerPhrase)
        assertNull(standalone?.inlineCommand)

        val helloStandalone = WakeGreetingMatcher.matchWakeOrCommand("Hello Zoya")
        assertNotNull(helloStandalone)
        assertEquals("Hello Zoya", helloStandalone?.triggerPhrase)
        assertNull(helloStandalone?.inlineCommand)

        val phoneticHello = WakeGreetingMatcher.matchWakeOrCommand("hello joya")
        assertNotNull(phoneticHello)
        assertEquals("Hello Zoya", phoneticHello?.triggerPhrase)

        val phoneticHey = WakeGreetingMatcher.matchWakeOrCommand("hey zoeya")
        assertNotNull(phoneticHey)
        assertEquals("Hey Zoya", phoneticHey?.triggerPhrase)

        val inlineHindi = WakeGreetingMatcher.matchWakeOrCommand("Hey Zoya YouTube खोलो।")
        assertNotNull(inlineHindi)
        assertEquals("Hey Zoya", inlineHindi?.triggerPhrase)
        assertEquals("YouTube खोलो", inlineHindi?.inlineCommand)

        val inlineZoyaZoya = WakeGreetingMatcher.matchWakeOrCommand("Zoya Zoya YouTube खोलो।")
        assertNotNull(inlineZoyaZoya)
        assertEquals("Zoya Zoya", inlineZoyaZoya?.triggerPhrase)
        assertEquals("YouTube खोलो", inlineZoyaZoya?.inlineCommand)

        assertEquals("जी Rehan Boss!", WakeGreetingMatcher.handsFreeActivationReply("Rehan Boss"))
        assertEquals("जी Rehan Boss!", WakeGreetingMatcher.handsFreeActivationReply("   "))
        assertEquals("जी, बताइए! मैं सुन रही हूँ।", WakeGreetingMatcher.HANDS_FREE_WAKE_REPLY)
        assertEquals("हेलो! बताओ, आज तुम्हारा दिन कैसा रहा?", WakeGreetingMatcher.CARING_WAKE_GREETING)
        assertEquals("जी, बोलिए!", WakeGreetingMatcher.HANDS_FREE_CONTINUE_REPLY)
        assertEquals("जी Rehan Boss!", WakeGreetingMatcher.ZOYA_ZOYA_GREETING)
        assertTrue(WakeGreetingMatcher.STANDBY_RETURN_REPLY.isNotBlank())
    }

    @Test
    fun matchesStopCommandsAcrossEnglishHindiAndHinglish() {
        assertNotNull(WakeGreetingMatcher.matchStopCommand("Stop Zoya"))
        assertNotNull(WakeGreetingMatcher.matchStopCommand("सो जाओ Zoya"))
        assertNotNull(WakeGreetingMatcher.matchStopCommand("Zoya so jao"))
        assertNotNull(WakeGreetingMatcher.matchStopCommand("ज़ोया सो जाओ"))
        assertNotNull(WakeGreetingMatcher.matchStopCommand("Listening बंद करो।"))
        assertNotNull(WakeGreetingMatcher.matchStopCommand("listening band karo"))
        assertNotNull(WakeGreetingMatcher.matchStopCommand("ज़ोया रुको"))

        assertNull(WakeGreetingMatcher.matchStopCommand("YouTube खोलो"))
        assertNull(WakeGreetingMatcher.matchStopCommand("अब Arijit Singh का गाना खोजो"))
        assertNull(WakeGreetingMatcher.matchStopCommand(""))
    }

    @Test
    fun parsesContinuousHindiAndHinglishFollowUpCommands() {
        val ytOpen = CompanionActionRouter.parseCommand("YouTube खोलो।")
        assertTrue(ytOpen is ParsedVoiceCommand.YouTubeOpen)

        val songSearch = CompanionActionRouter.parseCommand("अब Arijit Singh का गाना खोजो।")
        assertTrue(songSearch is ParsedVoiceCommand.YouTubeSearch)
        assertEquals("Arijit Singh song", (songSearch as ParsedVoiceCommand.YouTubeSearch).query)

        val callContact = CompanionActionRouter.parseCommand("Papa को कॉल करो")
        assertTrue(callContact is ParsedVoiceCommand.CallContact)
        assertEquals("Papa", (callContact as ParsedVoiceCommand.CallContact).contactQuery)

        val torchOn = CompanionActionRouter.parseCommand("टॉर्च जलाओ")
        assertTrue(torchOn is ParsedVoiceCommand.Flashlight && torchOn.enabled)

        val torchOff = CompanionActionRouter.parseCommand("टॉर्च बंद करो")
        assertTrue(torchOff is ParsedVoiceCommand.Flashlight && !torchOff.enabled)

        val screenshot = CompanionActionRouter.parseCommand("स्क्रीनशॉट लो")
        assertTrue(screenshot is ParsedVoiceCommand.TakeScreenshot)
    }

    @Test
    fun offlineWakeEngineUsesBatteryFriendlyBackoffAndStandardFallback() {
        assertEquals(900L, OfflineWakeWordEngine.calculateErrorBackoffMs(1))
        assertEquals(1800L, OfflineWakeWordEngine.calculateErrorBackoffMs(2))
        assertEquals(3200L, OfflineWakeWordEngine.calculateErrorBackoffMs(3))
        assertEquals(5000L, OfflineWakeWordEngine.calculateErrorBackoffMs(4))
        assertEquals(5000L, OfflineWakeWordEngine.calculateErrorBackoffMs(10))

        assertTrue(OfflineWakeWordEngine.shouldFallbackToStandardOffline(12, usingOnDeviceApi = true))
        assertTrue(OfflineWakeWordEngine.shouldFallbackToStandardOffline(13, usingOnDeviceApi = true))
        assertTrue(OfflineWakeWordEngine.shouldFallbackToStandardOffline(11, usingOnDeviceApi = true))
        assertTrue(OfflineWakeWordEngine.shouldFallbackToStandardOffline(2, usingOnDeviceApi = true))
        assertFalse(OfflineWakeWordEngine.shouldFallbackToStandardOffline(7, usingOnDeviceApi = true))
        assertFalse(OfflineWakeWordEngine.shouldFallbackToStandardOffline(12, usingOnDeviceApi = false))

        assertTrue(
            OfflineWakeWordEngine.shouldDisablePreferOfflineExtra(
                errorCode = 13,
                usingOnDeviceApi = false,
                preferOfflineExtra = true
            )
        )
        assertTrue(
            OfflineWakeWordEngine.shouldDisablePreferOfflineExtra(
                errorCode = 2,
                usingOnDeviceApi = false,
                preferOfflineExtra = true
            )
        )
        assertFalse(
            OfflineWakeWordEngine.shouldDisablePreferOfflineExtra(
                errorCode = 7,
                usingOnDeviceApi = false,
                preferOfflineExtra = true
            )
        )
        assertFalse(
            OfflineWakeWordEngine.shouldDisablePreferOfflineExtra(
                errorCode = 13,
                usingOnDeviceApi = false,
                preferOfflineExtra = false
            )
        )

        assertTrue(ZoyaAssistantController.CONTINUOUS_INACTIVITY_TIMEOUT_MS in 8_000L..20_000L)
    }
}
