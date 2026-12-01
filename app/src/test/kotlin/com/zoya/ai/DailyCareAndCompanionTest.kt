package com.zoya.ai

import com.zoya.ai.data.CompanionActionRouter
import com.zoya.ai.data.DailyCareScheduler
import com.zoya.ai.data.DailyCareStore
import com.zoya.ai.data.GeminiPayloadCodec
import com.zoya.ai.data.ParsedVoiceCommand
import com.zoya.ai.data.WakeGreetingMatcher
import com.zoya.ai.model.AnimeExpression
import com.zoya.ai.model.CareReminder
import com.zoya.ai.model.CareReminderType
import com.zoya.ai.model.VoiceSettings
import com.zoya.ai.model.ZoyaLanguage
import com.zoya.ai.voice.FemaleTtsManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class DailyCareAndCompanionTest {

    @Test
    fun helloAndHeyZoyaReturnCaringAndHandsFreeWakeGreetings() {
        val hello = WakeGreetingMatcher.matchWakeOrCommand("Hello Zoya")
        assertNotNull(hello)
        assertEquals("हेलो! बताओ, आज तुम्हारा दिन कैसा रहा?", hello?.greetingText)

        val hey = WakeGreetingMatcher.matchWakeOrCommand("Hey Zoya")
        assertNotNull(hey)
        assertEquals("जी, बताइए! मैं सुन रही हूँ।", hey?.greetingText)
    }

    @Test
    fun parsesDailyCareAndPermissionGatedReminderCommands() {
        assertTrue(CompanionActionRouter.parseCommand("Daily care mode kholo") is ParsedVoiceCommand.OpenDailyCare)
        assertTrue(CompanionActionRouter.parseCommand("Morning greeting") is ParsedVoiceCommand.DailyCareCheckIn)

        val water = CompanionActionRouter.parseCommand("Paani peene ka reminder lagao")
        assertTrue(water is ParsedVoiceCommand.ProposeCareReminder)
        assertEquals(CareReminderType.WATER_BREAK, (water as ParsedVoiceCommand.ProposeCareReminder).draft.type)
        assertEquals(90, water.draft.repeatMinutes)

        val study = CompanionActionRouter.parseCommand("Study reminder set karo")
        assertTrue(study is ParsedVoiceCommand.ProposeCareReminder)
        assertEquals(CareReminderType.STUDY_WORK, (study as ParsedVoiceCommand.ProposeCareReminder).draft.type)

        val birthday = CompanionActionRouter.parseCommand("Birthday reminder add karo")
        assertTrue(birthday is ParsedVoiceCommand.ProposeCareReminder)
        assertEquals(CareReminderType.BIRTHDAY_EVENT, (birthday as ParsedVoiceCommand.ProposeCareReminder).draft.type)
    }

    @Test
    fun serializesAndDeserializesCareRemindersSafely() {
        val sample = listOf(
            CareReminder(
                id = "care-1",
                type = CareReminderType.WATER_BREAK,
                title = "Hydration Break",
                message = "Paani pee lo!",
                timeLabel = "11:00",
                repeatMinutes = 90,
                enabled = true
            ),
            CareReminder(
                id = "care-2",
                type = CareReminderType.BIRTHDAY_EVENT,
                title = "Mom Birthday",
                message = "Wish Mom!",
                timeLabel = "09:00",
                dateLabel = "05-14",
                repeatMinutes = 0,
                enabled = false
            )
        )

        val json = DailyCareStore.serializeReminders(sample)
        val restored = DailyCareStore.deserializeReminders(json)

        assertEquals(2, restored.size)
        assertEquals("Hydration Break", restored[0].title)
        assertEquals(90, restored[0].repeatMinutes)
        assertFalse(restored[1].enabled)
        assertEquals("05-14", restored[1].dateLabel)
    }

    @Test
    fun computesNextTriggerInFutureForIntervalsAndDailyTimes() {
        val now = 1_700_000_000_000L
        val intervalTrigger = DailyCareScheduler.computeNextTriggerMillis(
            timeLabel = "11:00",
            dateLabel = "",
            repeatMinutes = 45,
            nowMillis = now,
            timeZone = TimeZone.getTimeZone("UTC")
        )
        assertEquals(now + 45 * 60_000L, intervalTrigger)

        val dailyTrigger = DailyCareScheduler.computeNextTriggerMillis(
            timeLabel = "20:30",
            dateLabel = "",
            repeatMinutes = 0,
            nowMillis = now,
            timeZone = TimeZone.getTimeZone("UTC")
        )
        assertTrue(dailyTrigger > now)
    }

    @Test
    fun adjustsTtsProsodySafelyAcrossCompanionExpressions() {
        val base = VoiceSettings(speed = 0.92f, pitch = 1.06f)
        val caring = FemaleTtsManager.applyExpressiveTone(base, AnimeExpression.CARING)
        val celebrating = FemaleTtsManager.applyExpressiveTone(base, AnimeExpression.CELEBRATING)

        assertTrue(caring.speed < base.speed)
        assertTrue(celebrating.pitch > base.pitch)
        assertTrue(caring.speed >= VoiceSettings.MIN_SPEED)
        assertTrue(celebrating.pitch <= VoiceSettings.MAX_PITCH)
    }

    @Test
    fun includesCaringBoundariesAndDailyCareToolInGeminiPayload() {
        val instruction = GeminiPayloadCodec.buildSystemInstruction(ZoyaLanguage.HINGLISH)
        assertTrue(instruction.contains("NEVER act jealous"))
        assertTrue(instruction.contains("NEVER pretend to be a real human"))

        val toolsJson = GeminiPayloadCodec.buildToolDeclarations().toString()
        assertTrue(toolsJson.contains("schedule_daily_care_reminder"))
    }
}
