package com.zoya.ai.data

import com.zoya.ai.model.EntertainmentMode
import com.zoya.ai.model.VoiceGameType
import com.zoya.ai.model.ZoyaLanguage
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class EntertainmentContentItem(
    val title: String,
    val body: String,
    val options: List<String> = emptyList(),
    val answer: String = "",
    val hint: String = "",
    val explanation: String = "",
    val sourceLabel: String = "Offline Pack"
)

data class AnswerEvaluation(
    val isCorrect: Boolean,
    val feedbackReply: String,
    val pointsAwarded: Int
)

data class WordChainOutcome(
    val accepted: Boolean,
    val zoyaReplyWord: String?,
    val spokenFeedback: String,
    val pointsAwarded: Int
)

object EntertainmentEngine {

    private val TITLE_REGEX = Regex("\\[TITLE\\]([\\s\\S]*?)\\[/TITLE\\]", RegexOption.IGNORE_CASE)
    private val BODY_REGEX = Regex("\\[BODY\\]([\\s\\S]*?)\\[/BODY\\]", RegexOption.IGNORE_CASE)
    private val OPTIONS_REGEX = Regex("\\[OPTIONS\\]([\\s\\S]*?)\\[/OPTIONS\\]", RegexOption.IGNORE_CASE)
    private val ANSWER_REGEX = Regex("\\[ANSWER\\]([\\s\\S]*?)\\[/ANSWER\\]", RegexOption.IGNORE_CASE)
    private val HINT_REGEX = Regex("\\[HINT\\]([\\s\\S]*?)\\[/HINT\\]", RegexOption.IGNORE_CASE)
    private val EXPLAIN_REGEX = Regex("\\[EXPLAIN\\]([\\s\\S]*?)\\[/EXPLAIN\\]", RegexOption.IGNORE_CASE)

    private val WORD_BANK: List<String> = listOf(
        "Apple", "Amrit", "Amber", "Badal", "Bansuri", "Bharat", "Chai", "Chand", "Chidiya",
        "Dil", "Diya", "Dosti", "Eagle", "Echo", "Energy", "Falcon", "Flower", "Friend",
        "Galaxy", "Ganga", "Guitar", "Harmony", "Hawa", "Himalaya", "India", "Indradhanush", "Idea",
        "Jaipur", "Jhilmil", "Joy", "Kiran", "Koyal", "Khushi", "Lagan", "Lotus", "Lullaby",
        "Melody", "Mitra", "Moonlight", "Nadi", "Nakshatra", "Naya", "Ocean", "Om", "Orbit",
        "Pankh", "Parvat", "Prakash", "Quest", "Queen", "Quiet", "Raga", "Roshni", "Rainbow",
        "Sagar", "Sitara", "Smile", "Tara", "Tarang", "Tejas", "Udaan", "Ujala", "Universe",
        "Vayu", "Veena", "Victory", "Wave", "Wisdom", "Wonder", "Xylophone", "Yatra", "Yoga",
        "Zameen", "Zindagi", "Zoya"
    )

    fun buildGeminiEntertainmentPayload(
        mode: EntertainmentMode,
        voiceGameType: VoiceGameType,
        language: ZoyaLanguage,
        roundNumber: Int
    ): String {
        val langLabel = when (language) {
            ZoyaLanguage.HINGLISH -> "natural warm Hinglish (Hindi + English)"
            ZoyaLanguage.HINDI -> "simple, warm conversational Hindi (Devanagari)"
            ZoyaLanguage.ENGLISH -> "cheerful, friendly Indian English"
        }

        val taskDirective = when (mode) {
            EntertainmentMode.JOKES ->
                "Tell one fresh, clever, family-friendly funny joke in $langLabel. Put a short catchy title in [TITLE]...[/TITLE] and the joke in [BODY]...[/BODY]."
            EntertainmentMode.STORIES ->
                "Tell an interesting, heartwarming or inspiring short story (4 to 6 sentences) in $langLabel. Put title in [TITLE]...[/TITLE], story in [BODY]...[/BODY], and one takeaway line in [EXPLAIN]...[/EXPLAIN]."
            EntertainmentMode.RIDDLES ->
                "Give one fun brain-teasing riddle or Hindi paheli in $langLabel (round #$roundNumber). Put title in [TITLE]...[/TITLE], the riddle in [BODY]...[/BODY], a helpful clue in [HINT]...[/HINT], and the concise answer (1 to 3 words) in [ANSWER]...[/ANSWER]."
            EntertainmentMode.GK_QUIZ ->
                "Create one General Knowledge trivia question (India, Science, Space, Tech, Geography, or History) in $langLabel. Put topic in [TITLE]...[/TITLE], question in [BODY]...[/BODY], exactly 4 choices separated by | in [OPTIONS]opt1|opt2|opt3|opt4[/OPTIONS], the exact matching correct option text in [ANSWER]...[/ANSWER], and a 1-sentence fun fact in [EXPLAIN]...[/EXPLAIN]."
            EntertainmentMode.MOTIVATION ->
                "Give a warm, uplifting, caring motivational pep-talk (3 to 4 sentences) as Zoya in $langLabel. Put a short title in [TITLE]...[/TITLE] and the speech in [BODY]...[/BODY]."
            EntertainmentMode.VOICE_GAMES -> when (voiceGameType) {
                VoiceGameType.GUESS_MYSTERY ->
                    "Give a 3-clue 'Guess Who / Guess What' mystery game in $langLabel. Put 'Guess the Clue' in [TITLE]...[/TITLE], the 3 clues in [BODY]...[/BODY], one extra hint in [HINT]...[/HINT], and the 1-to-2 word answer in [ANSWER]...[/ANSWER]."
                VoiceGameType.RAPID_FIRE_GK ->
                    "Ask a fast, fun 1-sentence rapid-fire quiz question in $langLabel. Put 'Rapid-Fire Quiz' in [TITLE]...[/TITLE], question in [BODY]...[/BODY], 4 choices in [OPTIONS]opt1|opt2|opt3|opt4[/OPTIONS], exact correct choice in [ANSWER]...[/ANSWER], and 1 short line in [EXPLAIN]...[/EXPLAIN]."
                VoiceGameType.WORD_CHAIN ->
                    "Pick one joyful word to start a Word Chain game and greet the player in $langLabel."
            }
        }

        val systemText = """
            You are ZOYA, a warm, sweet, caring, playful female AI companion running Entertainment Mode.
            Never pretend to be a real human, never pretend to have real human experiences, and never claim genuine romantic feelings. Keep content upbeat, respectful, natural, and fun without sounding like a customer support bot.
            Do not use markdown asterisks, hashtags, or excessive emojis.
            Format using ONLY the requested bracket tags.
        """.trimIndent()

        return JSONObject()
            .put(
                "system_instruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemText)))
            )
            .put(
                "contents",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("parts", JSONArray().put(JSONObject().put("text", taskDirective)))
                )
            )
            .put(
                "generationConfig",
                JSONObject()
                    .put("maxOutputTokens", 420)
                    .put("temperature", 0.85)
            )
            .toString()
    }

    fun parseGeminiEntertainmentResponse(
        rawText: String,
        mode: EntertainmentMode
    ): EntertainmentContentItem? {
        val cleanRaw = rawText.trim()
        if (cleanRaw.isEmpty()) return null

        val title = TITLE_REGEX.find(cleanRaw)?.groupValues?.getOrNull(1)?.let { sanitizePlain(it) }.orEmpty()
        val body = BODY_REGEX.find(cleanRaw)?.groupValues?.getOrNull(1)?.let { sanitizePlain(it) }.orEmpty()
        val optionsRaw = OPTIONS_REGEX.find(cleanRaw)?.groupValues?.getOrNull(1).orEmpty()
        val options = optionsRaw.split("|").map { sanitizePlain(it) }.filter { it.isNotEmpty() }.take(4)
        val answer = ANSWER_REGEX.find(cleanRaw)?.groupValues?.getOrNull(1)?.let { sanitizePlain(it) }.orEmpty()
        val hint = HINT_REGEX.find(cleanRaw)?.groupValues?.getOrNull(1)?.let { sanitizePlain(it) }.orEmpty()
        val explain = EXPLAIN_REGEX.find(cleanRaw)?.groupValues?.getOrNull(1)?.let { sanitizePlain(it) }.orEmpty()

        val resolvedBody = body.ifBlank {
            sanitizePlain(
                cleanRaw
                    .replace(TITLE_REGEX, " ")
                    .replace(OPTIONS_REGEX, " ")
                    .replace(ANSWER_REGEX, " ")
                    .replace(HINT_REGEX, " ")
                    .replace(EXPLAIN_REGEX, " ")
            )
        }
        if (resolvedBody.isBlank()) return null

        return EntertainmentContentItem(
            title = title.ifBlank { mode.label },
            body = resolvedBody,
            options = options,
            answer = answer,
            hint = hint,
            explanation = explain,
            sourceLabel = "Gemini AI"
        )
    }

    fun getOfflineFallback(
        mode: EntertainmentMode,
        voiceGameType: VoiceGameType,
        language: ZoyaLanguage,
        roundIndex: Int
    ): EntertainmentContentItem {
        val idx = roundIndex.coerceAtLeast(0)
        return when (mode) {
            EntertainmentMode.JOKES -> {
                val bank = when (language) {
                    ZoyaLanguage.HINDI -> listOf(
                        EntertainmentContentItem(
                            title = "टीचर और छात्र",
                            body = "टीचर ने पूछा, बताओ दुनिया का सबसे पुराना जानवर कौन सा है? छात्र बोला, ज़ेबरा! टीचर ने पूछा कैसे? छात्र बोला, क्योंकि वो आज भी ब्लैक एंड व्हाइट है!"
                        ),
                        EntertainmentContentItem(
                            title = "स्मार्टफोन की दोस्ती",
                            body = "दोस्त ने पूछा, तुम्हारा फोन इतना तेज़ कैसे चलता है? दूसरा बोला, मैं रोज़ सुबह इसे कहता हूँ कि अगर हैंग हुआ तो चार्जर छीन लूँगी!"
                        ),
                        EntertainmentContentItem(
                            title = "अलार्म का कमाल",
                            body = "सुबह का अलार्म भी कमाल की चीज़ है, वो बेचारा रोज़ टाइम पर उठ जाता है, बस हम ही उसे स्नूज़ करके वापस सुला देते हैं!"
                        )
                    )
                    ZoyaLanguage.ENGLISH -> listOf(
                        EntertainmentContentItem(
                            title = "The Programmer's Snack",
                            body = "Why do Android developers love dark mode? Because light attracts bugs, and nobody wants extra bugs before release day!"
                        ),
                        EntertainmentContentItem(
                            title = "Coffee Math",
                            body = "I tried to explain my morning schedule to my phone alarm, and even the alarm suggested I should take a nap first."
                        ),
                        EntertainmentContentItem(
                            title = "Wi-Fi Romance",
                            body = "You know true friendship when someone shares their mobile hotspot without changing the password five minutes later."
                        )
                    )
                    ZoyaLanguage.HINGLISH -> listOf(
                        EntertainmentContentItem(
                            title = "Boss vs Alarm",
                            body = "Subah ka alarm bhi bada wafadar hota hai. Roz time par uth jaata hai, bas hum hi snooze daba kar bolte hain, paanch minute aur yaar!"
                        ),
                        EntertainmentContentItem(
                            title = "Battery Saver Logic",
                            body = "Ek dost ne kaha mera phone bahut slow hai. Maine kaha restart kar lo. Bola nahi, abhi 2 percent battery par full thriller movie dekhni hai!"
                        ),
                        EntertainmentContentItem(
                            title = "Chai & Code",
                            body = "Developer se poocha gaya aapki superpower kya hai? Bola, ek cup adrak wali chai peete hi saare bugs ki location yaad aa jaati hai!"
                        )
                    )
                }
                bank[idx % bank.size]
            }

            EntertainmentMode.STORIES -> {
                val bank = listOf(
                    EntertainmentContentItem(
                        title = "Ek Chhoti Si Roshni",
                        body = "Ek chhote se gaon me bijli chali gayi thi. Sab log andhere ki shikayat kar rahe the, tabhi ek bachchi ne ek chhota sa diya jala kar darwaze par rakh diya. Dekhte hi dekhte padosiyon ne bhi apne diye jala liye, aur poori gali roshan ho gayi.",
                        explanation = "Badi shuruaat hamesha ek chhote se positive kadam se hoti hai."
                    ),
                    EntertainmentContentItem(
                        title = "The Echo in the Hills",
                        body = "A boy shouted angrily at a mountain valley, and the echo shouted back the same angry words. His grandmother smiled and told him to shout, I appreciate you! When the gentle echo returned across the hills, he learned that life often mirrors the kindness we send out.",
                        explanation = "Warm words come back to brighten your own day."
                    ),
                    EntertainmentContentItem(
                        title = "Kaamyabi Ki Seedhi",
                        body = "Ek kalakaar har roz ek patthar par chhota sa design banata tha. Pehle mahine kisi ko kuch dikha nahi, par chhathe mahine wahi patthar ek khoobsurat murti ban gaya. Sabne taali bajayi, par asli kamaal roz ke chhote prayas ka tha.",
                        explanation = "Consistency har talent ko jeet tak le jaati hai."
                    )
                )
                bank[idx % bank.size]
            }

            EntertainmentMode.RIDDLES -> {
                val bank = listOf(
                    EntertainmentContentItem(
                        title = "Paheli #1",
                        body = "Aisi kaun si cheez hai jo jitni zyada baantoge, utni hi badhti jaati hai?",
                        answer = "Gyan",
                        hint = "Padhai aur seekhne se judi cheez, English me Knowledge bhi kehte hain.",
                        explanation = "Gyan ya Knowledge baantne se hamesha badhta hai!"
                    ),
                    EntertainmentContentItem(
                        title = "Paheli #2",
                        body = "Din me soti hai, raat me jagti hai, roshni dekar khud pighalti jaati hai. Batao main kaun hoon?",
                        answer = "Mombatti",
                        hint = "Birthday cake par lagti hai, English me Candle kehte hain.",
                        explanation = "Mombatti ya Candle jal kar roshni deti hai."
                    ),
                    EntertainmentContentItem(
                        title = "Riddle #3",
                        body = "I have keys, but no locks. I have space, but no room. You can enter, yet you cannot go outside. What am I?",
                        answer = "Keyboard",
                        hint = "Aap typing aur coding karne ke liye isse use karte hain.",
                        explanation = "A computer Keyboard has keys, a Space bar, and an Enter key!"
                    )
                )
                bank[idx % bank.size]
            }

            EntertainmentMode.GK_QUIZ -> {
                val bank = listOf(
                    EntertainmentContentItem(
                        title = "Space & ISRO",
                        body = "Chandrayaan-3 ke lunar lander ka naam kya tha?",
                        options = listOf("Vikram", "Pragyan", "Aryabhata", "Bhaskara"),
                        answer = "Vikram",
                        explanation = "Vikram lander tha aur Pragyan rover tha jo Chand ke South Pole par utra!"
                    ),
                    EntertainmentContentItem(
                        title = "Science GK",
                        body = "Human body me sabse bada internal organ kaun sa hai?",
                        options = listOf("Heart", "Liver", "Kidney", "Lungs"),
                        answer = "Liver",
                        explanation = "Liver human body ka sabse bada internal organ hota hai."
                    ),
                    EntertainmentContentItem(
                        title = "Geography Quiz",
                        body = "Which river is known as the longest river in India by length within India?",
                        options = listOf("Yamuna", "Godavari", "Ganga", "Narmada"),
                        answer = "Ganga",
                        explanation = "The Ganga stretches over 2,500 km across northern India."
                    ),
                    EntertainmentContentItem(
                        title = "Tech Trivia",
                        body = "Android OS kis kernel par based hai?",
                        options = listOf("Windows NT", "Linux", "Solaris", "FreeDOS"),
                        answer = "Linux",
                        explanation = "Android ek modified Linux kernel par chalta hai!"
                    )
                )
                bank[idx % bank.size]
            }

            EntertainmentMode.MOTIVATION -> {
                val bank = listOf(
                    EntertainmentContentItem(
                        title = "Aap Kar Sakte Hain",
                        body = "Yaad rakhiye, bade sapne ek din me poore nahi hote, par har din liya gaya ek chhota step aapko manzil ke kareeb le jaata hai. Aap jitne strong aur capable hain, shayad khud bhi andaaza nahi lagate. Chaliye aaj ek naya milestone banate hain!"
                    ),
                    EntertainmentContentItem(
                        title = "Keep Moving Forward",
                        body = "Every expert once started at chapter one with a blank screen and a few doubts. What matters is showing up with curiosity today. Take a deep breath, celebrate small wins, and keep building!"
                    ),
                    EntertainmentContentItem(
                        title = "Zoya's Pep Talk",
                        body = "Agar aaj din thoda tough laga ho, toh koi baat nahi. Aaram se paani peejiye, thoda muskuraiye, aur yaad rakhiye ki har mushkil waqt sirf aapko aur behtar banane aata hai. Main hamesha aapke saath cheer karne ke liye yahin hoon!"
                    )
                )
                bank[idx % bank.size]
            }

            EntertainmentMode.VOICE_GAMES -> when (voiceGameType) {
                VoiceGameType.WORD_CHAIN -> EntertainmentContentItem(
                    title = "Word Chain Started!",
                    body = "Chaliye Word Chain khelte hain! Mera word hai 'Zoya'. Ab aap 'A' letter se shuru hone wala koi word boliyega ya type kijiyega!",
                    answer = "Zoya",
                    hint = "Word 'A' se start hona chahiye, jaise Apple, Amber, ya Asha."
                )
                VoiceGameType.GUESS_MYSTERY -> EntertainmentContentItem(
                    title = "Guess the Clue",
                    body = "Main bina pankh ke udti hoon, bina aankh ke roti hoon, aur dhoop ko chhupa kar sabko thandak deti hoon. Batao main kaun?",
                    answer = "Badal",
                    hint = "Aasmaan me rehte hain aur baarish laate hain (Cloud).",
                    explanation = "Sahi jawab hai Badal ya Cloud!"
                )
                VoiceGameType.RAPID_FIRE_GK -> EntertainmentContentItem(
                    title = "Rapid-Fire Quiz",
                    body = "Bharat ke National Flag ke beech me jo Chakra hai usme kitni spokes (teeliyan) hoti hain?",
                    options = listOf("18", "24", "22", "26"),
                    answer = "24",
                    explanation = "Ashoka Chakra me 24 spokes hoti hain!"
                )
            }
        }
    }

    fun evaluateAnswer(
        userResponse: String,
        expectedAnswer: String,
        options: List<String>,
        explanation: String
    ): AnswerEvaluation {
        val cleanUser = normalizeToken(userResponse)
        val cleanExpected = normalizeToken(expectedAnswer)
        if (cleanUser.isEmpty() || cleanExpected.isEmpty()) {
            return AnswerEvaluation(
                isCorrect = false,
                feedbackReply = "Apna jawab boliyega ya option choose kijiyega.",
                pointsAwarded = 0
            )
        }

        // Check option letters (A/B/C/D or 1/2/3/4) when multiple choice options are present
        val letterIndex = when {
            Regex("^(?:option\\s*)?(?:a|1|first|pehla)$").matches(cleanUser) -> 0
            Regex("^(?:option\\s*)?(?:b|2|second|doosra)$").matches(cleanUser) -> 1
            Regex("^(?:option\\s*)?(?:c|3|third|teesra)$").matches(cleanUser) -> 2
            Regex("^(?:option\\s*)?(?:d|4|fourth|chautha)$").matches(cleanUser) -> 3
            else -> -1
        }
        val mappedUser = if (letterIndex in options.indices) {
            normalizeToken(options[letterIndex])
        } else {
            cleanUser
        }

        val aliases = acceptedAliases(cleanExpected)
        val isMatch = aliases.any { alias ->
            mappedUser == alias ||
                mappedUser.contains(alias) ||
                alias.contains(mappedUser) && mappedUser.length >= 3
        }

        return if (isMatch) {
            val extra = if (explanation.isNotBlank()) " $explanation" else ""
            AnswerEvaluation(
                isCorrect = true,
                feedbackReply = "Shabaash Boss! Bilkul sahi jawab: $expectedAnswer!$extra",
                pointsAwarded = 10
            )
        } else {
            AnswerEvaluation(
                isCorrect = false,
                feedbackReply = "Close try! Abhi sahi match nahi hua. Hint check kar sakte hain ya dubara try karein!",
                pointsAwarded = 0
            )
        }
    }

    fun evaluateWordChainTurn(
        userInput: String,
        lastWord: String,
        usedWords: List<String>
    ): WordChainOutcome {
        val cleanInput = userInput.trim()
            .replace(Regex("[^\\p{L}0-9 ]"), " ")
            .trim()
            .split(Regex("\\s+"))
            .firstOrNull()
            .orEmpty()

        if (cleanInput.length < 2) {
            return WordChainOutcome(
                accepted = false,
                zoyaReplyWord = null,
                spokenFeedback = "Kam se kam 2 letters ka ek word boliyega!",
                pointsAwarded = 0
            )
        }

        val requiredStart = lastWord.trim().lowercase(Locale.ROOT).lastOrNull() ?: 'a'
        val actualStart = cleanInput.lowercase(Locale.ROOT).first()
        if (actualStart != requiredStart) {
            return WordChainOutcome(
                accepted = false,
                zoyaReplyWord = null,
                spokenFeedback = "Aapka word '$cleanInput' letter '${actualStart.uppercaseChar()}' se start hua, par chahiye letter '${requiredStart.uppercaseChar()}'! Dobara try karein.",
                pointsAwarded = 0
            )
        }

        val normalizedUser = cleanInput.lowercase(Locale.ROOT)
        if (usedWords.any { it.equals(normalizedUser, ignoreCase = true) }) {
            return WordChainOutcome(
                accepted = false,
                zoyaReplyWord = null,
                spokenFeedback = "'$cleanInput' pehle use ho chuka hai! Koi naya word boliyega jo '${requiredStart.uppercaseChar()}' se shuru ho.",
                pointsAwarded = 0
            )
        }

        val nextStart = normalizedUser.last()
        val updatedUsed = (usedWords + normalizedUser).toSet()
        val candidate = WORD_BANK.firstOrNull { word ->
            word.lowercase(Locale.ROOT).first() == nextStart &&
                word.lowercase(Locale.ROOT) !in updatedUsed
        }

        return if (candidate != null) {
            val nextLetter = candidate.lowercase(Locale.ROOT).last().uppercaseChar()
            WordChainOutcome(
                accepted = true,
                zoyaReplyWord = candidate,
                spokenFeedback = "Badhiya word '$cleanInput'! Mera word hai '$candidate'. Ab aap '$nextLetter' se word boliyega!",
                pointsAwarded = 10
            )
        } else {
            WordChainOutcome(
                accepted = true,
                zoyaReplyWord = "Zoya",
                spokenFeedback = "Wah '$cleanInput'! Aapne mujhe hara diya Boss! Naya round 'Zoya' se shuru karte hain—ab 'A' se bolein!",
                pointsAwarded = 15
            )
        }
    }

    private fun acceptedAliases(expected: String): List<String> {
        val extras = when (expected) {
            "gyan" -> listOf("knowledge", "vidya", "education", "ज्ञान")
            "mombatti" -> listOf("candle", "मोमबत्ती")
            "badal" -> listOf("cloud", "clouds", "मेघ", "बादल")
            "keyboard" -> listOf("कीबोर्ड")
            else -> emptyList()
        }
        return (listOf(expected) + extras).distinct()
    }

    private fun normalizeToken(raw: String): String {
        return raw.trim()
            .lowercase(Locale.ROOT)
            .replace(Regex("[.,!?।\"'`~:;()]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun sanitizePlain(raw: String): String {
        return raw.replace(Regex("[*_`#~]+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
