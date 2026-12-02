package com.zoya.ai.data

data class WakeGreetingMatch(
    val triggerPhrase: String,
    val greetingText: String
)

data class WakeWordCommandMatch(
    val triggerPhrase: String,
    val greetingText: String,
    val inlineCommand: String?
)

object WakeGreetingMatcher {
    const val CARING_WAKE_GREETING = "हेलो! बताओ, आज तुम्हारा दिन कैसा रहा?"
    const val HELLO_GREETING = CARING_WAKE_GREETING
    const val HANDS_FREE_WAKE_REPLY = "जी, बताइए! मैं सुन रही हूँ।"
    const val HEY_GREETING = HANDS_FREE_WAKE_REPLY
    const val HI_GREETING = CARING_WAKE_GREETING
    const val ZOYA_ZOYA_GREETING = "जी Rehan Boss!"

    const val HANDS_FREE_CONTINUE_REPLY = "जी, बोलिए!"
    const val STANDBY_RETURN_REPLY = "ठीक है, मैं स्टैंडबाय पर जा रही हूँ।"

    fun handsFreeActivationReply(userName: String = "Rehan Boss"): String {
        val cleanName = userName.trim().ifBlank { "Rehan Boss" }
        return "जी $cleanName!"
    }

    private const val ZOYA_PATTERN = "(?:zoya|zoia|zoeya|zoiya|joya|ज़ोया|जोया|ज़ोइया|जोइया|जया)"

    private val PUNCT_REGEX = Regex("[.,!?।\"'`~:;]+")
    private val MULTI_SPACE_REGEX = Regex("\\s+")

    private val HELLO_REGEX = Regex(
        "^(?:hello|hallo|हेलो|हैलो)\\s+$ZOYA_PATTERN$",
        RegexOption.IGNORE_CASE
    )
    private val HEY_REGEX = Regex(
        "^(?:hey|हे)\\s+$ZOYA_PATTERN$",
        RegexOption.IGNORE_CASE
    )
    private val HI_REGEX = Regex(
        "^(?:hi|हाय|हाई)\\s+$ZOYA_PATTERN$",
        RegexOption.IGNORE_CASE
    )
    private val ZOYA_ZOYA_REGEX = Regex(
        "^$ZOYA_PATTERN\\s+$ZOYA_PATTERN$",
        RegexOption.IGNORE_CASE
    )

    // Group 1 is the wake word; group 2 is the optional command.
    private val WAKE_PREFIX_REGEX = Regex(
        "^(hey|hello|hallo|hi|हे|हेलो|हैलो|हाय|हाई)\\s+$ZOYA_PATTERN(?:\\s+(.+))?$",
        RegexOption.IGNORE_CASE
    )
    // Group 1 is the optional command after "Zoya Zoya".
    private val ZOYA_ZOYA_PREFIX_REGEX = Regex(
        "^$ZOYA_PATTERN\\s+$ZOYA_PATTERN(?:\\s+(.+))?$",
        RegexOption.IGNORE_CASE
    )

    private val STOP_COMMAND_PATTERNS = listOf(
        Regex(
            "^(?:stop\\s+$ZOYA_PATTERN|$ZOYA_PATTERN\\s+stop|" +
                "स्टॉप\\s+$ZOYA_PATTERN|$ZOYA_PATTERN\\s+स्टॉप|" +
                "$ZOYA_PATTERN\\s+रुको|रुको\\s+$ZOYA_PATTERN)$",
            RegexOption.IGNORE_CASE
        ),
        Regex(
            "^(?:so\\s*jao\\s*$ZOYA_PATTERN|$ZOYA_PATTERN\\s*so\\s*jao|" +
                "सो\\s*जाओ\\s*$ZOYA_PATTERN|$ZOYA_PATTERN\\s*सो\\s*जाओ)$",
            RegexOption.IGNORE_CASE
        ),
        Regex(
            "^(?:listening\\s*(?:band|बंद)\\s*करो|" +
                "listening\\s*band\\s*karo|लिसनिंग\\s*बंद\\s*करो|" +
                "सुनना\\s*बंद\\s*करो|stop\\s+listening)$",
            RegexOption.IGNORE_CASE
        )
    )

    /**
     * Matches standalone greetings such as "Hello Zoya", "Hey Zoya", "Hi Zoya", and "Zoya Zoya".
     */
    fun match(transcript: String, enabled: Boolean = true): WakeGreetingMatch? {
        if (!enabled) return null

        val normalized = normalize(transcript)
        if (normalized.isEmpty()) return null

        return when {
            HELLO_REGEX.matches(normalized) ->
                WakeGreetingMatch("Hello Zoya", HELLO_GREETING)

            HEY_REGEX.matches(normalized) ->
                WakeGreetingMatch("Hey Zoya", HEY_GREETING)

            HI_REGEX.matches(normalized) ->
                WakeGreetingMatch("Hi Zoya", HI_GREETING)

            ZOYA_ZOYA_REGEX.matches(normalized) ->
                WakeGreetingMatch("Zoya Zoya", ZOYA_ZOYA_GREETING)

            else -> null
        }
    }

    /**
     * Matches standalone wake phrases or commands spoken after the wake phrase,
     * for example: "Hey Zoya, YouTube kholo" or "Zoya Zoya YouTube खोलो".
     *
     * The original command casing is preserved in inlineCommand.
     */
    fun matchWakeOrCommand(
        transcript: String,
        enabled: Boolean = true
    ): WakeWordCommandMatch? {
        if (!enabled) return null

        val normalized = normalize(transcript)
        if (normalized.isEmpty()) return null

        val zoyaZoyaMatch = ZOYA_ZOYA_PREFIX_REGEX.matchEntire(normalized)
        if (zoyaZoyaMatch != null) {
            val command = zoyaZoyaMatch.groups[1]?.value?.trim()?.ifEmpty { null }
            return WakeWordCommandMatch(
                triggerPhrase = "Zoya Zoya",
                greetingText = ZOYA_ZOYA_GREETING,
                inlineCommand = command
            )
        }

        val prefixMatch = WAKE_PREFIX_REGEX.matchEntire(normalized) ?: return null
        val wakeWord = prefixMatch.groupValues[1]
        val triggerLabel = when {
            wakeWord.equals("hey", ignoreCase = true) || wakeWord == "हे" ->
                "Hey Zoya"

            wakeWord.equals("hi", ignoreCase = true) ||
                wakeWord == "हाय" || wakeWord == "हाई" ->
                "Hi Zoya"

            else -> "Hello Zoya"
        }

        val greeting = if (triggerLabel == "Hey Zoya") {
            HANDS_FREE_WAKE_REPLY
        } else {
            CARING_WAKE_GREETING
        }

        val command = prefixMatch.groups[2]?.value?.trim()?.ifEmpty { null }

        return WakeWordCommandMatch(
            triggerPhrase = triggerLabel,
            greetingText = greeting,
            inlineCommand = command
        )
    }

    /**
     * Matches hands-free stop commands such as "Stop Zoya",
     * "सो जाओ Zoya", and "Listening बंद करो".
     */
    fun matchStopCommand(transcript: String): String? {
        val normalized = normalize(transcript)
        if (normalized.isEmpty()) return null

        return if (STOP_COMMAND_PATTERNS.any { it.matches(normalized) }) {
            normalized
        } else {
            null
        }
    }

    private fun normalize(transcript: String): String {
        return transcript
            .trim()
            // Replace punctuation with spaces while preserving original letter casing.
            .replace(PUNCT_REGEX, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
    }
}
