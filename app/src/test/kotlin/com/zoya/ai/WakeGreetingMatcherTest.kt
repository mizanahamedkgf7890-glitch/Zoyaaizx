package com.zoya.ai

import com.zoya.ai.data.WakeGreetingMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class WakeGreetingMatcherTest {

    @Test
    fun matchesHelloZoyaAcrossEnglishAndHindi() {
        val english = WakeGreetingMatcher.match("Hello Zoya!")
        val hindi = WakeGreetingMatcher.match("हेलो ज़ोया")
        val altHindi = WakeGreetingMatcher.match("हैलो जोया।")

        assertEquals(WakeGreetingMatcher.HELLO_GREETING, english?.greetingText)
        assertEquals(WakeGreetingMatcher.HELLO_GREETING, hindi?.greetingText)
        assertEquals(WakeGreetingMatcher.HELLO_GREETING, altHindi?.greetingText)
    }

    @Test
    fun matchesHeyAndHiZoyaExactResponses() {
        val hey = WakeGreetingMatcher.match("Hey, Zoya")
        val hi = WakeGreetingMatcher.match("Hi Zoya.")
        val hiHindi = WakeGreetingMatcher.match("हाय ज़ोया")

        assertNotNull(hey)
        assertEquals(WakeGreetingMatcher.HANDS_FREE_WAKE_REPLY, hey?.greetingText)
        assertEquals(WakeGreetingMatcher.CARING_WAKE_GREETING, hi?.greetingText)
        assertEquals(WakeGreetingMatcher.CARING_WAKE_GREETING, hiHindi?.greetingText)
    }

    @Test
    fun matchesZoyaZoyaInstantGreeting() {
        val english = WakeGreetingMatcher.match("Zoya Zoya")
        val hindi = WakeGreetingMatcher.match("ज़ोया ज़ोया")
        val handsFree = WakeGreetingMatcher.matchWakeOrCommand("Zoya Zoya!")

        assertEquals(WakeGreetingMatcher.ZOYA_ZOYA_GREETING, english?.greetingText)
        assertEquals(WakeGreetingMatcher.ZOYA_ZOYA_GREETING, hindi?.greetingText)
        assertEquals(WakeGreetingMatcher.ZOYA_ZOYA_GREETING, handsFree?.greetingText)
        assertNull(handsFree?.inlineCommand)
    }

    @Test
    fun ignoresRegularQuestionsAfterWakeOrNormalConversation() {
        assertNull(WakeGreetingMatcher.match("Hello Zoya what is the weather today"))
        assertNull(WakeGreetingMatcher.match("Tell me about artificial intelligence"))
        assertNull(WakeGreetingMatcher.match(""))
    }
}
