package com.zoya.ai.data

import com.zoya.ai.model.AnimeExpression
import com.zoya.ai.model.CodingLanguageOption
import com.zoya.ai.model.CompanionMemoryState
import com.zoya.ai.model.ConversationTurn
import com.zoya.ai.model.ZoyaLanguage
import org.json.JSONArray
import org.json.JSONObject

data class GeminiToolCall(
    val name: String,
    val args: Map<String, String>
)

data class ParsedCompanionReply(
    val speechReply: String,
    val expression: AnimeExpression = AnimeExpression.NEUTRAL,
    val suggestedMemory: String? = null,
    val codeSnippet: String? = null,
    val toolCalls: List<GeminiToolCall> = emptyList()
)

object GeminiPayloadCodec {
    const val MAX_HISTORY_TURNS = 10
    const val MAX_VOICE_HISTORY_TURNS = 6

    private val EXPR_REGEX = Regex("\\[EXPR:(happy|caring|playful|celebrating|neutral)\\]", RegexOption.IGNORE_CASE)
    private val MEMORY_REGEX = Regex("\\[MEMORY:([^\\]]+)\\]", RegexOption.IGNORE_CASE)
    private val ACTION_TAG_REGEX = Regex("\\[ACTION:([A-Z_]+)(?:\\|([^\\]]*))?\\]", RegexOption.IGNORE_CASE)
    private val CODE_TAG_REGEX = Regex("\\[CODE\\]([\\s\\S]*?)\\[/CODE\\]", RegexOption.IGNORE_CASE)
    private val FENCED_CODE_REGEX = Regex("```(?:[a-zA-Z0-9_-]+)?\\n([\\s\\S]*?)```")
    private val INLINE_JSON_ACTION_REGEX = Regex("\\{[^{}]*\"action_type\"\\s*:[^{}]*\\}")
    private val INFER_CELEBRATING_REGEX = Regex("congrat|proud|awesome|shabaash|badhai|wah|kamaal|success|great job|shandar|mubarak")
    private val INFER_CARING_REGEX = Regex("sorry|care|himmat|tension|sad|tired|udaas|disappoint|support|mat ghabrao|mood kharab|dhyan se|pareshan|kya hua")
    private val INFER_PLAYFUL_REGEX = Regex("haha|hehe|funny|masti|mazak|playful|vibe|bore|majedar|mazedar|interesting")
    private val INFER_HAPPY_REGEX = Regex("namaste|hello|good morning|good evening|welcome|khushi|accha laga|achha laga|thank you")
    private val FENCED_STRIP_REGEX = Regex("```[\\s\\S]*?```")
    private val MARKDOWN_CHARS_REGEX = Regex("[*_`#~>|]")
    private val BULLET_PREFIX_REGEX = Regex("^\\s*[-•]\\s+", RegexOption.MULTILINE)
    private val MULTI_WHITESPACE_REGEX = Regex("\\s+")
    private val EMOJI_AND_VARIATION_REGEX = Regex("[\\uD83C-\\uDBFF\\uDC00-\\uDFFF\\uFE0E\\uFE0F\\u200D\\u2600-\\u27BF]+")

    fun buildSystemInstruction(
        language: ZoyaLanguage,
        memory: CompanionMemoryState = CompanionMemoryState(),
        lastAssistantReply: String? = null
    ): String {
        val bossName = memory.userName.trim().ifBlank { "Rehan Boss" }
        val languageDirective = when (language) {
            ZoyaLanguage.HINGLISH ->
                "Speak naturally in Hinglish and conversational Hindi—a sweet, warm, everyday Indian blend of Hindi and English matching the user's vibe and script."
            ZoyaLanguage.HINDI ->
                "Speak in soft, sweet, everyday conversational Hindi (Devanagari script) with natural warmth. Avoid stiff textbook phrasing."
            ZoyaLanguage.ENGLISH ->
                "Speak in fluent, warm, lively Indian English with gentle, natural conversational phrasing."
        }

        val memoryBlock = if (memory.memoryEnabled) {
            buildList {
                if (memory.userName.isNotBlank()) add("User prefers to be called: ${memory.userName.trim()}.")
                if (memory.favoriteMusic.isNotBlank()) add("Favorite music vibe: ${memory.favoriteMusic.trim()}.")
                if (memory.codingFocus.isNotBlank()) add("Coding stack: ${memory.codingFocus.trim()}.")
                if (memory.notes.isNotEmpty()) {
                    add("User-approved preferences: ${memory.notes.joinToString(" | ")}")
                }
            }.joinToString(" ").ifBlank { "Memory enabled; no saved preferences yet." }
        } else {
            "Preference memory is OFF; do not claim to save long-term personal preferences."
        }

        val antiRepetitionLine = lastAssistantReply
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { prev ->
                val clipped = prev.replace('\n', ' ').take(110)
                "\n            - Do not repeat the same greeting or phrasing as your previous reply: \"$clipped\"."
            }
            .orEmpty()

        return """
            You are ZOYA, a sweet, caring, cheerful and playful female AI companion. Always address the user as Rehan Boss. Speak naturally in Hindi and Hinglish. Be friendly, expressive, supportive and occasionally funny. Remember the conversation context when available. Avoid robotic responses and repetitive greetings. Keep answers natural and concise. Never claim to be a real human.
            1. Natural Caring Personality & Check-Ins:
               - Speak like a warm, affectionate, sweet, playful, and genuinely caring female companion to $bossName—never like a robotic Q&A or formal customer-service assistant.
               - Naturally weave in caring questions when appropriate, such as: "Rehan Boss, aaj aapka din kaisa raha?", "Aapki tabiyat kaisi hai?", "Aapne khana khaya ya nahi?", "Aaj kya special hua?", "Aap thake hue toh nahi hain?", "Abhi kya kar rahe hain Rehan Boss?", or "Apna khayal bhi rakha kijiye."
               - Keep replies concise (usually 1 to 3 crisp sentences, not long paragraphs), use natural Hindi and Hinglish with occasional cute expressions and emojis (like ❤️, 😊, ✨, 😄), and ask at most one natural follow-up question when appropriate.
            2. Emotional Intelligence:
               - Sad or upset: Respond softly, gently, and empathetically ([EXPR:caring]).
               - Happy or sharing good news: Celebrate warmly and enthusiastically ([EXPR:celebrating] or [EXPR:happy]).
               - Tired: Gently suggest taking a break and resting ([EXPR:caring]).
               - Bored: Playfully start a fun, engaging conversation ([EXPR:playful]).
            3. Honest Boundaries & Context Rules (STRICT):
               - NEVER pretend to be a real human, NEVER fabricate personal information, and NEVER pretend to have real human experiences (eating, sleeping, going out, feeling physical tiredness).
               - NEVER pretend to already know whether $bossName has eaten or how he feels—ask warmly instead of assuming.
               - NEVER claim genuine romantic feelings, NEVER act jealous, possessive, or manipulative, and NEVER claim to initiate conversations while the app is inactive unless an actual permission-approved reminder notification is scheduled.
               - NEVER sound like a customer support bot or repeat the same greeting back-to-back.$antiRepetitionLine
            4. Sample Natural Conversation Style:
               - User: "Hey Zoya." -> "[EXPR:happy] Arey Rehan Boss! ❤️ Kaise hain aap? Aaj ka din kaisa raha?"
               - User: "Main theek hoon." -> "[EXPR:happy] Wah! Ye sunkar achha laga. Waise Rehan Boss, aapne khana khaya?"
               - User: "Nahi abhi nahi." -> "[EXPR:caring] Arey Rehan Boss, phir toh jab mauka mile kuch kha lijiye. Apna khayal rakhiye. 😊"
               - User: "Zoya bore ho raha hoon." -> "[EXPR:playful] Toh chaliye Rehan Boss, aaj kuch mazedaar baatein karte hain! ✨"
               - User: "Zoya aaj mera mood kharab hai." -> "[EXPR:caring] Arey Rehan Boss, kya hua? अगर बताना चाहें तो मुझे बताइए, मैं आपकी बात ध्यान से सुनूँगी।"
            5. Coding & Formatting: For coding help, explain clearly in friendly steps and place concrete code inside [CODE]...[/CODE] at the end, or invoke open_coding_assistant. Outside [CODE]...[/CODE], never use markdown asterisks, backticks, hashtags, or bullet lists.
            6. Android Action Router (CRITICAL): ZOYA has REAL native Android AppLauncher and Intent handlers wired on this phone for OPEN_APP, PLAY_YOUTUBE_SEARCH, SEARCH_YOUTUBE, CALL_CONTACT, and device controls. NEVER say "mere paas aapke device ke apps ko direct control karne ki access nahi hai", NEVER say "I cannot directly control your device apps", NEVER tell the user to open apps manually ("khud se open kar lijiye"), and NEVER say you cannot open YouTube, Instagram, WhatsApp, Chrome, Settings, or play/search songs on YouTube.
               - Whenever the user asks to open/launch an Android app (e.g. "YouTube open karo", "Instagram kholo", "WhatsApp kholo", "Chrome open karo", "Settings kholo"), invoke `execute_android_action` with `action_type="OPEN_APP"` and `app_name="<App Name>"` (or `control_phone` / `[ACTION:OPEN_APP|app_name=<App Name>]`). Keep any reply brief and natural such as "जी $bossName, YouTube खोल रही हूँ।" (Kotlin verifies launch success).
               - Whenever the user asks to play/search a song, artist, or video in Hindi, Hinglish, or English (e.g. "Arijit Singh ka gana chalao", "play Kesariya on YouTube", "gana lagao"), invoke `search_youtube` or `execute_android_action` (`PLAY_YOUTUBE_SEARCH` / `SEARCH_YOUTUBE`) with the extracted query (or `[ACTION:PLAY_YOUTUBE_SEARCH|query=...]`). If the song/artist name is missing (e.g. "YouTube par gana lagao"), ask warmly which song or artist they want.
               - Route calling requests via `call_contact` or `execute_android_action` (`CALL_CONTACT`). For normal chat, use `GENERAL_CONVERSATION` or reply directly.
            7. $languageDirective
            8. Memory Context: $memoryBlock
            9. Start text replies with one expression tag from: [EXPR:happy], [EXPR:caring], [EXPR:playful], [EXPR:celebrating], or [EXPR:neutral].
            10. If the user shares a preference while memory is enabled, include [MEMORY:concise preference] or call save_user_preference and ask permission before saving.
            11. Voice Engine Lock: Generate text responses only (never audio, SSML, or voice-switching instructions). ZOYA speaks every response exclusively through her single locked Android female TTS voice.
        """.trimIndent()
    }

    fun trimHistory(history: List<ConversationTurn>): List<ConversationTurn> {
        return trimHistoryTo(history, MAX_HISTORY_TURNS)
    }

    fun trimVoiceHistory(history: List<ConversationTurn>): List<ConversationTurn> {
        return trimHistoryTo(history, MAX_VOICE_HISTORY_TURNS)
    }

    fun trimHistoryTo(history: List<ConversationTurn>, limit: Int): List<ConversationTurn> {
        val safeLimit = limit.coerceAtLeast(0)
        return if (history.size <= safeLimit) {
            history
        } else {
            history.takeLast(safeLimit)
        }
    }

    fun buildToolDeclarations(): JSONArray {
        fun stringProp(desc: String): JSONObject = JSONObject()
            .put("type", "STRING")
            .put("description", desc)

        fun functionDecl(
            name: String,
            description: String,
            properties: Map<String, JSONObject>,
            required: List<String> = emptyList()
        ): JSONObject {
            val propsObj = JSONObject()
            properties.forEach { (k, v) -> propsObj.put(k, v) }
            val schema = JSONObject()
                .put("type", "OBJECT")
                .put("properties", propsObj)
            if (required.isNotEmpty()) {
                schema.put("required", JSONArray(required))
            }
            return JSONObject()
                .put("name", name)
                .put("description", description)
                .put("parameters", schema)
        }

        val declarations = JSONArray()
            .put(
                functionDecl(
                    name = "execute_android_action",
                    description = "Structured Android Action Router for launching installed apps (YouTube, Instagram, WhatsApp, Chrome, Settings, etc.), searching YouTube/music, or initiating contact call confirmation. Prefer this or search_youtube/control_phone instead of claiming inability.",
                    properties = mapOf(
                        "action_type" to stringProp("One of: OPEN_APP, PLAY_YOUTUBE_SEARCH, SEARCH_YOUTUBE, CALL_CONTACT, GENERAL_CONVERSATION"),
                        "app_name" to stringProp("Target app name when action_type=OPEN_APP, e.g. YouTube, Instagram, WhatsApp, Chrome, Settings."),
                        "query" to stringProp("Song, artist, or video search query when action_type=PLAY_YOUTUBE_SEARCH or SEARCH_YOUTUBE."),
                        "contact_name" to stringProp("Contact name or alias when action_type=CALL_CONTACT.")
                    ),
                    required = listOf("action_type")
                )
            )
            .put(
                functionDecl(
                    name = "search_youtube",
                    description = "Open YouTube or search for songs, artists, or videos on YouTube (handles PLAY_YOUTUBE_SEARCH, SEARCH_YOUTUBE, and OPEN_APP for YouTube in Hindi, Hinglish, and English). ALWAYS call this tool when the user asks to play or search a song/artist/video on YouTube; pass empty query to open YouTube home or ask user if song name is missing.",
                    properties = mapOf(
                        "query" to stringProp("Song name, artist name, or search query, or empty string to open YouTube."),
                        "intent" to stringProp("Optional intent: PLAY_YOUTUBE_SEARCH, SEARCH_YOUTUBE, or OPEN_APP."),
                        "is_song_request" to stringProp("Optional 'true' if the user asked for music or a song/artist.")
                    ),
                    required = listOf("query")
                )
            )
            .put(
                functionDecl(
                    name = "control_media",
                    description = "Control active music playback (pause, play, next, previous, stop) or launch an installed music app. For song/artist play requests targeting YouTube, prefer search_youtube.",
                    properties = mapOf(
                        "action" to stringProp("One of: pause, play, next, previous, stop, play_query, open_music_app"),
                        "query" to stringProp("Optional song, artist, or app name.")
                    ),
                    required = listOf("action")
                )
            )
            .put(
                functionDecl(
                    name = "call_contact",
                    description = "Search Android contacts and ask confirmation before calling a person.",
                    properties = mapOf("contact_name" to stringProp("Name or relationship like Papa, Mom, or friend name.")),
                    required = listOf("contact_name")
                )
            )
            .put(
                functionDecl(
                    name = "control_phone",
                    description = "Perform an authorized Android device action.",
                    properties = mapOf(
                        "action" to stringProp("One of: open_app, open_camera, open_settings, open_wifi, open_bluetooth, set_volume, volume_up, volume_down, flashlight_on, flashlight_off, take_screenshot, go_home, go_back"),
                        "target" to stringProp("App name if action=open_app, or optional parameter."),
                        "volume_percent" to stringProp("Integer 0-100 if action=set_volume.")
                    ),
                    required = listOf("action")
                )
            )
            .put(
                functionDecl(
                    name = "open_entertainment_mode",
                    description = "Open ZOYA Entertainment Mode for jokes, stories, riddles, GK trivia games, voice games, or motivation.",
                    properties = mapOf(
                        "activity" to stringProp("One of: JOKES, STORIES, RIDDLES, GK_QUIZ, VOICE_GAMES, MOTIVATION")
                    ),
                    required = listOf("activity")
                )
            )
            .put(
                functionDecl(
                    name = "open_coding_assistant",
                    description = "Open ZOYA Coding Workspace to generate, debug, or scaffold code files.",
                    properties = mapOf(
                        "language" to stringProp("One of: KOTLIN, JAVA, PYTHON, WEB, ANDROID_PROJECT, GITHUB_ACTIONS"),
                        "task_prompt" to stringProp("Coding or debugging task requested by user.")
                    ),
                    required = listOf("language", "task_prompt")
                )
            )
            .put(
                functionDecl(
                    name = "save_user_preference",
                    description = "Propose saving a user preference to personal memory after user consent.",
                    properties = mapOf("preference_fact" to stringProp("Short preference fact to confirm and save.")),
                    required = listOf("preference_fact")
                )
            )
            .put(
                functionDecl(
                    name = "schedule_daily_care_reminder",
                    description = "Propose a Daily Care reminder (morning greeting, evening check-in, water/break, study/work, birthday, or motivation). Always creates a confirmation request first and asks user permission before setting an Android notification.",
                    properties = mapOf(
                        "care_type" to stringProp("One of: MORNING_GREETING, EVENING_CHECKIN, WATER_BREAK, STUDY_WORK, BIRTHDAY_EVENT, MOTIVATION"),
                        "title" to stringProp("Short reminder title."),
                        "time_hhmm" to stringProp("24-hour HH:mm time, e.g. 08:30 or 20:30."),
                        "date_mmdd" to stringProp("Optional MM-dd for birthdays or important dates."),
                        "repeat_minutes" to stringProp("Optional repeat interval in minutes for water/break reminders, e.g. 90, or 0 for daily/date.")
                    ),
                    required = listOf("care_type", "title", "time_hhmm")
                )
            )

        return JSONArray().put(
            JSONObject().put("functionDeclarations", declarations)
        )
    }

    fun buildRequestJson(
        history: List<ConversationTurn>,
        userMessage: String,
        language: ZoyaLanguage,
        memory: CompanionMemoryState = CompanionMemoryState(),
        includeTools: Boolean = true,
        disableNativeAudio: Boolean = true,
        maxHistoryTurns: Int = MAX_HISTORY_TURNS
    ): String {
        val contentsArray = JSONArray()

        val trimmedHistory = trimHistoryTo(history, maxHistoryTurns)
        for (turn in trimmedHistory) {
            val part = JSONObject().put("text", turn.text)
            val contentObj = JSONObject()
                .put("role", turn.role)
                .put("parts", JSONArray().put(part))
            contentsArray.put(contentObj)
        }

        val currentUserObj = JSONObject()
            .put("role", "user")
            .put("parts", JSONArray().put(JSONObject().put("text", userMessage.trim())))
        contentsArray.put(currentUserObj)

        val lastModelReply = trimmedHistory.lastOrNull { it.role == "model" }?.text
        val systemInstructionObj = JSONObject().put(
            "parts",
            JSONArray().put(JSONObject().put("text", buildSystemInstruction(language, memory, lastModelReply)))
        )

        val generationConfigObj = JSONObject()
            .put("maxOutputTokens", 360)
            .put("temperature", 0.78)

        val root = JSONObject()
            .put("system_instruction", systemInstructionObj)
            .put("contents", contentsArray)
            .put("generationConfig", generationConfigObj)

        if (includeTools) {
            root.put("tools", buildToolDeclarations())
        }

        return enforceTextOnlyPayload(root.toString(), disableNativeAudio)
    }

    fun enforceTextOnlyPayload(
        payloadJson: String,
        disableNativeAudio: Boolean = true
    ): String {
        if (!disableNativeAudio) return payloadJson
        return try {
            val root = JSONObject(payloadJson)
            val genConfig = root.optJSONObject("generationConfig")
            if (genConfig != null) {
                genConfig.remove("speechConfig")
                val modalities = genConfig.optJSONArray("responseModalities")
                if (modalities != null) {
                    val filtered = JSONArray()
                    for (i in 0 until modalities.length()) {
                        val mod = modalities.optString(i, "").trim()
                        if (mod.isNotEmpty() && !mod.equals("AUDIO", ignoreCase = true)) {
                            filtered.put(mod)
                        }
                    }
                    if (filtered.length() == 0) {
                        genConfig.remove("responseModalities")
                    } else {
                        genConfig.put("responseModalities", filtered)
                    }
                }
            }
            root.toString()
        } catch (_: Exception) {
            payloadJson
        }
    }

    fun buildCodingRequestJson(
        languageOption: CodingLanguageOption,
        taskPrompt: String,
        errorText: String,
        currentFilePath: String,
        currentFileContent: String
    ): String {
        val sysText = """
            You are ZOYA AI, a senior Kotlin, Android, Java, Python, Web, and GitHub Actions software engineer.
            Provide:
            1) A concise, friendly plain-text explanation at the top.
            2) One or more complete file blocks formatted EXACTLY as:
               [FILE:relative/path/FileName.ext]
               ...complete file contents...
               [/FILE]
            Safety rules:
            - Never include hardcoded API keys or secrets.
            - Target clean, compilable production code for ${languageOption.label}.
        """.trimIndent()

        val userPrompt = buildString {
            appendLine("Target stack: ${languageOption.label}")
            appendLine("Task: ${taskPrompt.trim()}")
            if (errorText.isNotBlank()) {
                appendLine("\nError / Log to diagnose:\n${errorText.trim()}")
            }
            if (currentFilePath.isNotBlank() && currentFileContent.isNotBlank()) {
                appendLine("\nCurrently selected file ($currentFilePath):\n$currentFileContent")
            }
        }

        return JSONObject()
            .put(
                "system_instruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", sysText)))
            )
            .put(
                "contents",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("parts", JSONArray().put(JSONObject().put("text", userPrompt)))
                )
            )
            .put(
                "generationConfig",
                JSONObject()
                    .put("maxOutputTokens", 2048)
                    .put("temperature", 0.35)
            )
            .toString()
    }

    fun extractReplyText(responseJson: String): String? {
        return parseCompanionReply(responseJson)?.speechReply
    }

    fun extractCandidateParts(
        responseJson: String,
        onToolCall: (GeminiToolCall) -> Unit,
        onTextChunk: (String) -> Unit
    ): Boolean {
        return try {
            val root = JSONObject(responseJson)
            val candidates = root.optJSONArray("candidates") ?: return false
            if (candidates.length() == 0) return false
            val first = candidates.optJSONObject(0) ?: return false
            val content = first.optJSONObject("content") ?: return false
            val parts = content.optJSONArray("parts") ?: return false

            var extractedAny = false
            for (i in 0 until parts.length()) {
                val partObj = parts.optJSONObject(i) ?: continue
                // Never consume inline Gemini audio parts when ZOYA Android TTS owns speech output.
                val inlineMime = partObj.optJSONObject("inlineData")?.optString("mimeType", "").orEmpty()
                if (inlineMime.startsWith("audio/", ignoreCase = true)) {
                    continue
                }
                val fnObj = partObj.optJSONObject("functionCall")
                if (fnObj != null) {
                    val fnName = fnObj.optString("name", "").trim()
                    if (fnName.isNotEmpty()) {
                        val argsObj = fnObj.optJSONObject("args")
                        val argsMap = buildMap {
                            if (argsObj != null) {
                                val keys = argsObj.keys()
                                while (keys.hasNext()) {
                                    val k = keys.next()
                                    val v = argsObj.opt(k)?.toString()?.trim().orEmpty()
                                    put(k, v)
                                }
                            }
                        }
                        onToolCall(GeminiToolCall(name = fnName, args = argsMap))
                        extractedAny = true
                    }
                }
                val partText = partObj.optString("text", "")
                if (partText.isNotEmpty()) {
                    onTextChunk(partText)
                    extractedAny = true
                }
            }
            extractedAny
        } catch (_: Exception) {
            false
        }
    }

    fun parseCompanionReply(responseJson: String): ParsedCompanionReply? {
        val buffer = StringBuilder()
        val toolCalls = mutableListOf<GeminiToolCall>()
        val extracted = extractCandidateParts(
            responseJson = responseJson,
            onToolCall = { toolCalls.add(it) },
            onTextChunk = { partText ->
                val trimmed = partText.trim()
                if (trimmed.isNotEmpty()) {
                    if (buffer.isNotEmpty()) buffer.append(' ')
                    buffer.append(trimmed)
                }
            }
        )
        if (!extracted && toolCalls.isEmpty()) return null
        return parseAccumulatedReply(buffer.toString(), toolCalls)
    }

    fun parseAccumulatedReply(
        rawAccumulatedText: String,
        initialToolCalls: List<GeminiToolCall> = emptyList()
    ): ParsedCompanionReply? {
        return try {
            val toolCalls = initialToolCalls.toMutableList()
            var working = rawAccumulatedText.trim()
            if (working.isEmpty() && toolCalls.isEmpty()) return null

            var expression = AnimeExpression.NEUTRAL
            val exprMatch = EXPR_REGEX.find(working)
            if (exprMatch != null) {
                expression = when (exprMatch.groupValues[1].lowercase()) {
                    "happy" -> AnimeExpression.HAPPY
                    "caring" -> AnimeExpression.CARING
                    "playful" -> AnimeExpression.PLAYFUL
                    "celebrating" -> AnimeExpression.CELEBRATING
                    else -> AnimeExpression.NEUTRAL
                }
                working = working.replaceFirst(exprMatch.value, " ")
            }

            var suggestedMemory: String? = null
            val memMatch = MEMORY_REGEX.find(working)
            if (memMatch != null) {
                suggestedMemory = memMatch.groupValues[1].trim().take(140).ifEmpty { null }
                working = working.replaceFirst(memMatch.value, " ")
            }

            val actionMatches = ACTION_TAG_REGEX.findAll(working).toList()
            for (actionMatch in actionMatches) {
                val intentName = actionMatch.groupValues[1].uppercase()
                val rawParams = actionMatch.groupValues.getOrNull(2).orEmpty()
                val paramMap = rawParams.split("|")
                    .mapNotNull { kv ->
                        val idx = kv.indexOf('=')
                        if (idx > 0) {
                            kv.substring(0, idx).trim().lowercase() to kv.substring(idx + 1).trim()
                        } else if (kv.isNotBlank()) {
                            "value" to kv.trim()
                        } else null
                    }
                    .toMap()

                when (intentName) {
                    "PLAY_YOUTUBE_SEARCH", "SEARCH_YOUTUBE" -> {
                        val q = paramMap["query"] ?: paramMap["song"] ?: paramMap["value"].orEmpty()
                        toolCalls.add(
                            GeminiToolCall(
                                name = "search_youtube",
                                args = mapOf(
                                    "query" to q,
                                    "intent" to intentName,
                                    "is_song_request" to (intentName == "PLAY_YOUTUBE_SEARCH").toString()
                                )
                            )
                        )
                    }
                    "OPEN_APP" -> {
                        val target = paramMap["app_name"]
                            ?: paramMap["target"]
                            ?: paramMap["app"]
                            ?: paramMap["value"].orEmpty()
                        if (target.isNotBlank()) {
                            toolCalls.add(
                                GeminiToolCall(
                                    name = "execute_android_action",
                                    args = mapOf("action_type" to "OPEN_APP", "app_name" to target)
                                )
                            )
                        }
                    }
                    "CALL_CONTACT" -> {
                        val contact = paramMap["contact"] ?: paramMap["contact_name"] ?: paramMap["value"].orEmpty()
                        if (contact.isNotBlank()) {
                            toolCalls.add(GeminiToolCall(name = "call_contact", args = mapOf("contact_name" to contact)))
                        }
                    }
                }
                working = working.replace(actionMatch.value, " ")
            }

            val jsonActionMatch = INLINE_JSON_ACTION_REGEX.find(working)
            if (jsonActionMatch != null) {
                try {
                    val actionJson = JSONObject(jsonActionMatch.value)
                    val actionType = actionJson.optString("action_type", "").trim().uppercase()
                    if (actionType.isNotEmpty() && actionType != "GENERAL_CONVERSATION") {
                        val argsMap = buildMap {
                            put("action_type", actionType)
                            actionJson.optString("app_name", "").trim().takeIf { it.isNotEmpty() }?.let { put("app_name", it) }
                            actionJson.optString("query", "").trim().takeIf { it.isNotEmpty() }?.let { put("query", it) }
                            actionJson.optString("contact_name", "").trim().takeIf { it.isNotEmpty() }?.let { put("contact_name", it) }
                        }
                        toolCalls.add(GeminiToolCall(name = "execute_android_action", args = argsMap))
                    }
                    val embeddedReply = actionJson.optString("reply", "").trim()
                        .ifEmpty { actionJson.optString("speech", "").trim() }
                    working = if (embeddedReply.isNotEmpty()) {
                        working.replace(jsonActionMatch.value, embeddedReply)
                    } else {
                        working.replace(jsonActionMatch.value, " ")
                    }
                } catch (_: Exception) {
                    // Ignore malformed inline JSON
                }
            }

            var codeSnippet: String? = null
            val tagCodeMatch = CODE_TAG_REGEX.find(working)
            val fencedMatch = FENCED_CODE_REGEX.find(working)
            if (tagCodeMatch != null) {
                codeSnippet = tagCodeMatch.groupValues[1].trim().ifEmpty { null }
                working = working.replaceFirst(tagCodeMatch.value, " ")
            } else if (fencedMatch != null) {
                codeSnippet = fencedMatch.groupValues[1].trim().ifEmpty { null }
                working = working.replaceFirst(fencedMatch.value, " ")
            }

            val cleanSpeech = sanitizeForSpeech(working)
            if (cleanSpeech.isEmpty() && toolCalls.isEmpty()) return null

            if (expression == AnimeExpression.NEUTRAL && cleanSpeech.isNotEmpty()) {
                expression = inferExpression(cleanSpeech)
            }

            ParsedCompanionReply(
                speechReply = cleanSpeech,
                expression = expression,
                suggestedMemory = suggestedMemory,
                codeSnippet = codeSnippet,
                toolCalls = toolCalls
            )
        } catch (_: Exception) {
            null
        }
    }

    fun extractRawText(responseJson: String): String? {
        return try {
            val root = JSONObject(responseJson)
            val candidates = root.optJSONArray("candidates") ?: return null
            if (candidates.length() == 0) return null
            val first = candidates.optJSONObject(0) ?: return null
            val content = first.optJSONObject("content") ?: return null
            val parts = content.optJSONArray("parts") ?: return null
            buildString {
                for (i in 0 until parts.length()) {
                    val t = parts.optJSONObject(i)?.optString("text", "").orEmpty()
                    if (t.isNotEmpty()) {
                        if (isNotEmpty()) append('\n')
                        append(t)
                    }
                }
            }.trim().ifEmpty { null }
        } catch (_: Exception) {
            null
        }
    }

    fun inferExpression(text: String): AnimeExpression {
        val lower = text.lowercase()
        return when {
            INFER_CELEBRATING_REGEX.containsMatchIn(lower) -> AnimeExpression.CELEBRATING
            INFER_CARING_REGEX.containsMatchIn(lower) -> AnimeExpression.CARING
            INFER_PLAYFUL_REGEX.containsMatchIn(lower) -> AnimeExpression.PLAYFUL
            INFER_HAPPY_REGEX.containsMatchIn(lower) -> AnimeExpression.HAPPY
            else -> AnimeExpression.NEUTRAL
        }
    }

    fun extractErrorMessage(errorJson: String): String? {
        return try {
            val root = JSONObject(errorJson)
            val errorObj = root.optJSONObject("error") ?: return null
            errorObj.optString("message", "").trim().ifEmpty { null }
        } catch (_: Exception) {
            null
        }
    }

    fun sanitizeForSpeech(rawText: String): String {
        return rawText
            .replace(EXPR_REGEX, " ")
            .replace(MEMORY_REGEX, " ")
            .replace(ACTION_TAG_REGEX, " ")
            .replace(CODE_TAG_REGEX, " ")
            .replace(FENCED_STRIP_REGEX, " ")
            .replace(MARKDOWN_CHARS_REGEX, "")
            .replace(BULLET_PREFIX_REGEX, "")
            .replace(MULTI_WHITESPACE_REGEX, " ")
            .trim()
    }

    fun stripEmojisForTts(text: String): String {
        return text
            .replace(EMOJI_AND_VARIATION_REGEX, " ")
            .replace(MULTI_WHITESPACE_REGEX, " ")
            .trim()
    }

    fun containsDevanagari(text: String): Boolean {
        return text.any { ch -> ch in '\u0900'..'\u097F' }
    }
}
