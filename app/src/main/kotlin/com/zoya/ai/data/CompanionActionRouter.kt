package com.zoya.ai.data

import android.accessibilityservice.AccessibilityService
import android.content.Context
import com.zoya.ai.model.AnimeExpression
import com.zoya.ai.model.CareReminderType
import com.zoya.ai.model.CodingLanguageOption
import com.zoya.ai.model.CompanionActionInfo
import com.zoya.ai.model.EntertainmentMode
import com.zoya.ai.model.PendingReminderConfirmation
import com.zoya.ai.model.ZoyaActionIntent
import java.util.Locale

sealed class ParsedVoiceCommand {
    data class YouTubeOpen(val unused: Boolean = true) : ParsedVoiceCommand()
    data class YouTubeSearch(
        val query: String,
        val displayQuery: String = query,
        val isSongRequest: Boolean = false
    ) : ParsedVoiceCommand()
    data object AskYouTubeSongQuery : ParsedVoiceCommand()
    data class PlayMusic(val query: String) : ParsedVoiceCommand()
    data class MediaControl(val action: MediaControlAction) : ParsedVoiceCommand()
    data class CallContact(val contactQuery: String) : ParsedVoiceCommand()
    data class LaunchApp(val appQuery: String) : ParsedVoiceCommand()
    data class Flashlight(val enabled: Boolean) : ParsedVoiceCommand()
    data class SetVolume(val percent: Int) : ParsedVoiceCommand()
    data class StepVolume(val increase: Boolean) : ParsedVoiceCommand()
    data object OpenCamera : ParsedVoiceCommand()
    data object OpenSettings : ParsedVoiceCommand()
    data object OpenWifi : ParsedVoiceCommand()
    data object OpenBluetooth : ParsedVoiceCommand()
    data object TellTime : ParsedVoiceCommand()
    data object TellDate : ParsedVoiceCommand()
    data object TakeScreenshot : ParsedVoiceCommand()
    data class AccessibilityNav(val globalAction: Int, val label: String) : ParsedVoiceCommand()
    data class OpenCoding(val language: CodingLanguageOption, val prompt: String) : ParsedVoiceCommand()
    data class OpenEntertainment(val mode: EntertainmentMode? = null) : ParsedVoiceCommand()
    data object OpenDailyCare : ParsedVoiceCommand()
    data class DailyCareCheckIn(val isMorning: Boolean) : ParsedVoiceCommand()
    data class ProposeCareReminder(val draft: PendingReminderConfirmation) : ParsedVoiceCommand()
    data class SaveMemoryCandidate(val fact: String) : ParsedVoiceCommand()
}

data class CompanionCommandOutcome(
    val spokenReply: String,
    val expression: AnimeExpression,
    val actionInfo: CompanionActionInfo? = null,
    val pendingMemoryFact: String? = null
)

object CompanionActionRouter {

    private val FILLER_PREFIX_REGEX = Regex(
        "^(?:hey\\s+zoya|hello\\s+zoya|hi\\s+zoya|zoya|ज़ोया|जोया|ab|अब|achha|अच्छा|zara|ज़रा|please|प्लीज़|ok|okay|suno|सुनो|अरे)[\\s,:\\-]+",
        RegexOption.IGNORE_CASE
    )
    private val YT_OPEN_REGEX = Regex(
        "^(?:(?:can|could|will|would)\\s+you\\s+(?:please\\s+)?)?(?:(?:youtube|यूट्यूब)\\s+(?:kholo|khol\\s*do|open\\s+karo|open\\s+kar\\s*do|chalu\\s+karo|chala\\s*do|चलाओ|खोलो|खोल\\s*दो|ओपन\\s+करो)|(?:open|launch|start|kholo|khol\\s*do|खोलो|खोल\\s*दो)\\s+(?:youtube|यूट्यूब)(?:\\s+app)?)$",
        RegexOption.IGNORE_CASE
    )
    private val YT_MUSIC_OPEN_REGEX = Regex(
        "^(?:(?:can|could|will|would)\\s+you\\s+(?:please\\s+)?)?(?:(?:youtube\\s+music|yt\\s+music)\\s+(?:kholo|khol\\s*do|open\\s+karo|open\\s+kar\\s*do|chalao|चलाओ|खोलो|खोल\\s*दो)|(?:open|launch|start|kholo|खोलो)\\s+(?:youtube\\s+music|yt\\s+music)(?:\\s+app)?)$",
        RegexOption.IGNORE_CASE
    )
    private val YT_SUFFIX_REGEX = Regex(
        "^(?:(?:play|search|open|find|chalao|sunao|lagao|bajao|खोजो|चलाओ|लगाओ|सुनाओ|बजाओ|सर्च\\s+करो)\\s+)?(.+?)\\s+(?:on|in|pe|par|पर)\\s+(?:youtube(?:\\s+music)?|यूट्यूब)(?:\\s+(?:search\\s+karo|play\\s+karo|chala\\s*do|laga\\s*do|chalao|lagao|bajao|sunao|kholo|please|pls|खोजो|सर्च\\s+करो|चलाओ|लगाओ|बजाओ|सुनाओ|करो|karo))*$",
        RegexOption.IGNORE_CASE
    )
    private val YT_PREFIX_REGEX = Regex(
        "^(?:youtube(?:\\s+music)?|यूट्यूब)\\s+(?:pe|par|पर|in|on|search|play|सर्च)\\s+(.+?)$",
        RegexOption.IGNORE_CASE
    )
    private val HINDI_SONG_SEARCH_REGEX = Regex(
        "^(.+?)\\s+(?:ka\\s+song|का\\s+गाना|का\\s+सॉन्ग|song|गाना|video|वीडियो)\\s+(?:search\\s+karo|खोजो|सर्च\\s+करो|चलाओ)$",
        RegexOption.IGNORE_CASE
    )
    private val HINDI_SONG_PLAY_REGEX = Regex(
        "^(.+?)\\s+(?:(ka|ke|ki|का|के|की)\\s+)?(gana|gaana|gane|gaane|song|songs|music|track|गाना|गाने|सॉन्ग|म्यूजिक)\\s+(?:chalao|chala\\s*do|lagao|laga\\s*do|bajao|baja\\s*do|sunao|suna\\s*do|play\\s*karo|play|search\\s*karo|kholo|चलाओ|चला\\s*दो|लगाओ|लगा\\s*दो|बजाओ|बजा\\s*दो|सुनाओ|सुना\\s*दो|खोजो|सर्च\\s*करो)$",
        RegexOption.IGNORE_CASE
    )
    private val MISSING_SONG_ONLY_REGEX = Regex(
        "^(?:(?:koi|ek|a|an|some|kuch|achha|acha|accha|good|कोई|एक|कुछ|अच्छा)\\s+)*(?:gana|gaana|gane|gaane|song|songs|music|video|गाना|गाने|सॉन्ग)(?:\\s+(?:chalao|chala\\s*do|lagao|laga\\s*do|bajao|baja\\s*do|sunao|suna\\s*do|play\\s*karo|play|search\\s*karo|चलाओ|लगाओ|बजाओ|सुनाओ|खोजो))?$|^(?:play|sunao|chalao|lagao|bajao|सुनाओ|बजाओ|चलाओ|लगाओ)\\s+(?:a|an|some|ek|koi|kuch|कोई|एक|कुछ)?\\s*(?:gana|gaana|gane|gaane|song|songs|music|गाना|गाने|सॉन्ग)$",
        RegexOption.IGNORE_CASE
    )
    private val HINDI_GENERIC_SEARCH_REGEX = Regex(
        "^(.+?)\\s+(?:खोजो|सर्च\\s+करो|search\\s+karo)$",
        RegexOption.IGNORE_CASE
    )
    private val ENGLISH_SEARCH_REGEX = Regex(
        "^(?:search|find)\\s+(?:for\\s+)?(.+?)$",
        RegexOption.IGNORE_CASE
    )
    private val MUSIC_PAUSE_REGEX = Regex(
        "(?:music|song|gaana|gana|audio|media|गाना|संगीत|म्यूजिक)\\s+(?:pause|rok|roko|band|रोको|बंद|पॉज़)\\s*(?:karo|do|करो)?|(?:pause|stop)\\s+(?:music|song|gaana|gana|playback)",
        RegexOption.IGNORE_CASE
    )
    private val MUSIC_PLAY_RESUME_REGEX = Regex(
        "^(?:music|song|gaana|gana|media|गाना|संगीत|म्यूजिक)\\s+(?:resume|chalu|चालू)\\s*(?:karo|do|करो)?$|^resume\\s+(?:music|song|music\\s+playback)$",
        RegexOption.IGNORE_CASE
    )
    private val MUSIC_NEXT_REGEX = Regex(
        "(?:next|agla|अगला)\\s+(?:song|gaana|gana|track|गाना)|(?:song|gaana|gana|गाना)\\s+(?:change|badlo|next|बदलो)",
        RegexOption.IGNORE_CASE
    )
    private val MUSIC_PREV_REGEX = Regex(
        "(?:previous|pichla|पिछला)\\s+(?:song|gaana|gana|track|गाना)",
        RegexOption.IGNORE_CASE
    )
    private val MUSIC_PLAY_QUERY_REGEX = Regex(
        "^(?:play|sunao|chalao|lagao|बजाओ|सुनाओ|चलाओ)\\s+(?:some\\s+|ek\\s+)?(.+?(?:music|playlist|lofi|lo-fi|beats|संगीत).*)$",
        RegexOption.IGNORE_CASE
    )
    private val CALL_HINDI_REGEX = Regex(
        "^(.+?)\\s+(?:ko|को)\\s+(?:call|phone|कॉल|फ़ोन|फोन)\\s+(?:karo|laga\\s*do|lagao|milao|करो|लगाओ|मिलाओ)$",
        RegexOption.IGNORE_CASE
    )
    private val CALL_ENGLISH_REGEX = Regex(
        "^(?:call|dial|phone)\\s+(.+?)(?:\\s+please)?$",
        RegexOption.IGNORE_CASE
    )
    private val TORCH_ON_REGEX = Regex(
        "(?:torch|flashlight|flash\\s*light|टॉर्च|फ्लैशलाइट)\\s+(?:on|chalu|jalao|ऑन|जलाओ|चालू)\\s*(?:karo|do|करो)?|(?:turn\\s+on|enable)\\s+(?:torch|flashlight)",
        RegexOption.IGNORE_CASE
    )
    private val TORCH_OFF_REGEX = Regex(
        "(?:torch|flashlight|flash\\s*light|टॉर्च|फ्लैशलाइट)\\s+(?:off|band|bujhao|ऑफ|बंद|बुझाओ)\\s*(?:karo|do|करो)?|(?:turn\\s+off|disable)\\s+(?:torch|flashlight)",
        RegexOption.IGNORE_CASE
    )
    private val VOLUME_PERCENT_REGEX = Regex(
        "(?:volume|awaz|sound|आवाज़|वॉल्यूम).*?(\\d{1,3})\\s*(?:%|percent|प्रतिशत)?",
        RegexOption.IGNORE_CASE
    )
    private val VOLUME_UP_REGEX = Regex(
        "(?:volume|awaz|आवाज़|वॉल्यूम)\\s+(?:badhao|up|zyada|high|increase|बढ़ाओ|तेज़)|increase\\s+volume|volume\\s+up",
        RegexOption.IGNORE_CASE
    )
    private val VOLUME_DOWN_REGEX = Regex(
        "(?:volume|awaz|आवाज़|वॉल्यूम)\\s+(?:kam|down|low|decrease|कम|धीमा)|decrease\\s+volume|volume\\s+down",
        RegexOption.IGNORE_CASE
    )
    private val WIFI_REGEX = Regex("(?:wi-?fi|wifi|वाई-?फाई)\\s+(?:settings|kholo|खोलो|open|on|off)", RegexOption.IGNORE_CASE)
    private val BLUETOOTH_REGEX = Regex("(?:bluetooth|ब्लूटूथ)\\s+(?:settings|kholo|खोलो|open|on|off)", RegexOption.IGNORE_CASE)
    private val TIME_REGEX = Regex(
        "^(?:(?:ab|अब|abhi|अभी|please|प्लीज़)\\s+)?(?:(?:samay|time|टाइम|समय)\\s+(?:batao|bata\\s*do|kya\\s+hua(?:\\s+hai)?|बताओ|बता\\s*दो|क्या\\s+हुआ(?:\\s+है)?)|kitne\\s+baje(?:\\s+hain)?|कितने\\s+बजे(?:\\s+हैं)?|(?:tell|what(?:'s|\\s+is))\\s+(?:the\\s+)?(?:current\\s+)?time)$",
        RegexOption.IGNORE_CASE
    )
    private val DATE_REGEX = Regex(
        "^(?:(?:aaj|आज)(?:\\s+(?:ki|की))?\\s+)?(?:(?:tarikh|tareekh|date|तारीख|दिनांक)\\s+(?:batao|bata\\s*do|kya\\s+hai|बताओ|बता\\s*दो|क्या\\s+है)|aaj\\s+kaun\\s+sa\\s+din\\s+hai|आज\\s+कौन\\s*सा\\s+दिन\\s+है|(?:what(?:'s|\\s+is)\\s+(?:today'?s\\s+)?date|tell\\s+(?:me\\s+)?today'?s\\s+date))$",
        RegexOption.IGNORE_CASE
    )
    private val SCREENSHOT_REGEX = Regex("(?:screenshot|स्क्रीनशॉट)\\s+(?:lo|lelo|capture|nikalo|लो|ले\\s*लो)|take\\s+(?:a\\s+)?screenshot", RegexOption.IGNORE_CASE)
    private val CAMERA_REGEX = Regex("^(?:open\\s+camera|(?:camera|कैमरा)\\s+(?:kholo|khol\\s*do|खोलो|खोल\\s*दो|open\\s+karo|open\\s+kar\\s*do|chalu\\s+karo))$", RegexOption.IGNORE_CASE)
    private val SETTINGS_REGEX = Regex("^(?:open\\s+(?:system\\s+|android\\s+|phone\\s+)?settings|(?:settings|सेटिंग्स|सेटिंग)\\s+(?:kholo|khol\\s*do|खोलो|खोल\\s*दो|open\\s+karo|open\\s+kar\\s*do|chalu\\s+karo))$", RegexOption.IGNORE_CASE)
    private val ENTERTAINMENT_OPEN_REGEX = Regex(
        "(?:entertainment\\s*(?:mode)?|fun\\s*mode|games?\\s*mode|मस्ती|मनोरंजन)\\s*(?:kholo|open|start|chalu|खोलो)?$|^open\\s+(?:entertainment|games)$",
        RegexOption.IGNORE_CASE
    )
    private val JOKE_CMD_REGEX = Regex("(?:tell\\s+(?:me\\s+)?a\\s+joke|joke\\s+sunao|chutkula\\s+sunao|कोई\\s+चुटकुला|जोक\\s+सुनाओ|हंसाओ)", RegexOption.IGNORE_CASE)
    private val STORY_CMD_REGEX = Regex("(?:tell\\s+(?:me\\s+)?a\\s+story|kahani\\s+sunao|story\\s+sunao|कहानी\\s+सुनाओ)", RegexOption.IGNORE_CASE)
    private val RIDDLE_CMD_REGEX = Regex("(?:ask\\s+(?:me\\s+)?a\\s+riddle|paheli\\s+pucho|paheli\\s+batao|पहेली\\s+पूछो|पहेली\\s+सुनाओ)", RegexOption.IGNORE_CASE)
    private val QUIZ_CMD_REGEX = Regex("(?:gk\\s+quiz|gk\\s+game|play\\s+quiz|quiz\\s+khelo|trivia\\s+game|क्विज़\\s+खेलो|जीके\\s+गेम)", RegexOption.IGNORE_CASE)
    private val VOICE_GAME_CMD_REGEX = Regex("(?:word\\s+chain|voice\\s+game|game\\s+khelo|play\\s+a\\s+game|गेम\\s+खेलो)", RegexOption.IGNORE_CASE)
    private val MOTIVATE_CMD_REGEX = Regex("(?:motivate\\s+me|motivation\\s+do|himmat\\s+badhao|प्रेरणा\\s+दो|मोटिवेट\\s+करो)", RegexOption.IGNORE_CASE)

    private val DAILY_CARE_OPEN_REGEX = Regex(
        "(?:daily\\s*care\\s*(?:mode)?|care\\s*mode|डेली\\s*केयर)\\s*(?:kholo|open|start|chalu|खोलो)?$|^open\\s+(?:daily\\s*care|care\\s*mode)$",
        RegexOption.IGNORE_CASE
    )
    private val WATER_REMINDER_REGEX = Regex(
        "(?:paani|pani|water|hydration|break|आराम|पानी).*?(?:reminder|yaad|alarm|alert|लगाओ|बनाओ|set\\s+karo|remind)",
        RegexOption.IGNORE_CASE
    )
    private val STUDY_REMINDER_REGEX = Regex(
        "(?:study|padhai|पढ़ाई|work|kaam|काम).*?(?:reminder|yaad|alarm|लगाओ|बनाओ|set\\s+karo|remind)",
        RegexOption.IGNORE_CASE
    )
    private val BIRTHDAY_REMINDER_REGEX = Regex(
        "(?:birthday|जन्मदिन|anniversary|important\\s+date).*?(?:reminder|yaad|save|add|लगाओ|बनाओ|set\\s+karo|remind)",
        RegexOption.IGNORE_CASE
    )
    private val MORNING_CHECKIN_REGEX = Regex("^(?:good\\s*morning\\s*zoya|morning\\s*greeting|morning\\s*check-?in|सुप्रभात\\s*ज़ोया)$", RegexOption.IGNORE_CASE)
    private val EVENING_CHECKIN_REGEX = Regex("^(?:evening\\s*check-?in|sham\\s*ka\\s*check-?in|आज\\s*का\\s*चेक-?इन)$", RegexOption.IGNORE_CASE)

    private val DIRECT_SONG_PLAY_REGEX = Regex(
        "^(?:play|sunao|bajao|सुनाओ|बजाओ)\\s+(.+?)$",
        RegexOption.IGNORE_CASE
    )
    private val DIRECT_SONG_SUFFIX_REGEX = Regex(
        "^(.+?)\\s+(?:bajao|sunao|बजाओ|सुनाओ)$",
        RegexOption.IGNORE_CASE
    )

    private val OPEN_APP_REGEX = Regex(
        "^(?:(?:can|could|will|would)\\s+you\\s+(?:please\\s+)?)?(?:open|launch|start|kholo|khol\\s*do|open\\s+karo|खोलो|खोल\\s*दो|ओपन\\s+करो)\\s+([\\p{L}0-9 ._-]{2,36})$",
        RegexOption.IGNORE_CASE
    )
    private val OPEN_APP_HINDI_REGEX = Regex(
        "^([\\p{L}0-9 ._-]{2,36})\\s+(?:kholo|khol\\s*do|open\\s+karo|open\\s+kar\\s*do|chalu\\s+karo|chalu\\s+kar\\s*do|chala\\s*do|launch\\s+karo|start\\s+karo|खोलो|खोल\\s*दो|ओपन\\s+करो|ओपन\\s+कर\\s*दो|चालू\\s+करो)$",
        RegexOption.IGNORE_CASE
    )
    private val OPEN_KNOWN_APP_CHALAO_REGEX = Regex(
        "^([\\p{L}0-9 ._-]{2,30})\\s+(?:chalao|चलाओ)$",
        RegexOption.IGNORE_CASE
    )
    private val MEMORY_REGEX = Regex(
        "(?:remember\\s+(?:that\\s+)?|yaad\\s+rakhna\\s+(?:ki\\s+)?|save\\s+to\\s+memory[:\\s]+)(.+)$",
        RegexOption.IGNORE_CASE
    )

    private val GENERIC_SONG_TOKENS = setOf(
        "gana", "gaana", "gane", "gaane", "song", "songs", "music", "track", "video", "videos",
        "koi", "kuch", "ek", "a", "an", "the", "some", "acha", "achha", "accha", "badhiya",
        "mera", "meri", "mere", "my", "pasandida", "favorite", "favourite",
        "please", "pls", "na", "yaar", "ji", "ka", "ke", "ki", "ko", "par", "pe", "in", "on",
        "lagao", "chalao", "bajao", "sunao", "play", "search", "find", "open", "karo", "do",
        "गाना", "गाने", "सॉन्ग", "वीडियो", "म्यूजिक", "कोई", "कुछ", "एक", "अच्छा",
        "मेरा", "मेरी", "मेरे", "पसंदीदा",
        "का", "के", "की", "को", "पर", "लगाओ", "चलाओ", "बजाओ", "सुनाओ", "खोजो", "सर्च", "करो", "दो"
    )

    private val TRAILING_PUNCT_REGEX = Regex("[।.!?]+$")
    private val PLURAL_SONG_REGEX = Regex("(?:^|(?<=[\\s,।.!?]))(?:songs|gane|gaane|गाने)(?=$|[\\s,।.!?])", RegexOption.IGNORE_CASE)
    private val HINDI_POSSESSIVE_REGEX = Regex("(?:^|(?<=[\\s,।.!?]))(?:ka|ke|ki|का|के|की)(?=$|[\\s,।.!?])", RegexOption.IGNORE_CASE)
    private val MUSICAL_HINT_REGEX = Regex("(?:^|(?<=[\\s,।.!?]))(?:songs?|gana|gaana|gane|gaane|music|lofi|lo-fi|beats|गाना|गाने|सॉन्ग)(?=$|[\\s,।.!?])", RegexOption.IGNORE_CASE)
    private val EXPLICIT_PLAY_PREFIX_REGEX = Regex("^(?:play|chalao|lagao|sunao|bajao|चलाओ|लगाओ|सुनाओ|बजाओ)(?=$|[\\s,।.!?])", RegexOption.IGNORE_CASE)
    private val EXPLICIT_PLAY_WORD_REGEX = Regex("(?:^|(?<=[\\s,।.!?]))(?:lagao|chalao|bajao|sunao|लगाओ|चलाओ|बजाओ|सुनाओ)(?=$|[\\s,।.!?])", RegexOption.IGNORE_CASE)
    private val SETTINGS_WORD_REGEX = Regex("(?:^|(?<=[\\s,।.!?]))(?:settings|सेटिंग्स|सेटिंग)(?=$|[\\s,।.!?])", RegexOption.IGNORE_CASE)
    private val CAMERA_WORD_REGEX = Regex("(?:^|(?<=[\\s,।.!?]))(?:camera|कैमरा)(?=$|[\\s,।.!?])", RegexOption.IGNORE_CASE)
    private val YT_OR_SONG_WORD_REGEX = Regex("(?:^|(?<=[\\s,।.!?]))(?:youtube|यूट्यूब|gana|gaana|gane|gaane|song|songs|music|गाना|गाने|सॉन्ग)(?=$|[\\s,।.!?])", RegexOption.IGNORE_CASE)
    private val REFUSAL_ACTION_REGEX = Regex(
        "(?:cannot|can't|unable|not\\s+able|don't\\s+have\\s+access|do\\s+not\\s+have\\s+access|no\\s+direct\\s+access|direct\\s+control|access\\s+nahi|access\\s+nahin|control\\s+nahi|nahi\\s+kar\\s+sakt|nahin\\s+kar\\s+sakt|nahi\\s+chala\\s+sakt|nahi\\s+khol\\s+sakt|khud\\s+se|open\\s+kar\\s+lijiye|manually\\s+open|नहीं\\s+कर\\s+सकती|नहीं\\s+चला\\s+सकती|नहीं\\s+खोल\\s+सकती|असमर्थ|support\\s+nahi)",
        RegexOption.IGNORE_CASE
    )
    private val WHITESPACE_SPLIT_REGEX = Regex("[\\s,]+")

    private val TRAILING_YT_ACTION_REGEX = Regex(
        "\\s+(?:search\\s+karo|play\\s+karo|chala\\s*do|laga\\s*do|baja\\s*do|suna\\s*do|chalao|lagao|bajao|sunao|kholo|play|search|please|pls|खोजो|सर्च\\s+करो|चलाओ|चला\\s*दो|लगाओ|लगा\\s*दो|बजाओ|सुनाओ)$",
        RegexOption.IGNORE_CASE
    )
    private val LEADING_YT_ACTION_REGEX = Regex(
        "^(?:play|search|find|open|chalao|lagao|sunao|bajao|खोजो|चलाओ|लगाओ|सुनाओ|बजाओ)\\s+",
        RegexOption.IGNORE_CASE
    )
    private val TRAILING_POSSESSIVE_SONG_REGEX = Regex(
        "^(.+?)\\s+(?:(?:ka|ke|ki|का|के|की)\\s+)?(?:gana|gaana|gane|gaane|song|songs|गाना|गाने|सॉन्ग)$",
        RegexOption.IGNORE_CASE
    )

    private fun cleanSubjectForYouTube(raw: String): ParsedVoiceCommand {
        var working = raw.trim().replace(TRAILING_PUNCT_REGEX, "").trim()
        while (LEADING_YT_ACTION_REGEX.containsMatchIn(working)) {
            working = working.replaceFirst(LEADING_YT_ACTION_REGEX, "").trim()
        }
        while (TRAILING_YT_ACTION_REGEX.containsMatchIn(working)) {
            working = working.replaceFirst(TRAILING_YT_ACTION_REGEX, "").trim()
        }

        if (isGenericSongPlaceholder(working)) {
            return ParsedVoiceCommand.AskYouTubeSongQuery
        }

        val possessiveMatch = TRAILING_POSSESSIVE_SONG_REGEX.find(working)
        if (possessiveMatch != null) {
            val subject = possessiveMatch.groupValues[1].trim()
            if (isGenericSongPlaceholder(subject)) {
                return ParsedVoiceCommand.AskYouTubeSongQuery
            }
            val hasPluralHint = PLURAL_SONG_REGEX.containsMatchIn(working)
            val hasHindiPossessive = HINDI_POSSESSIVE_REGEX.containsMatchIn(working)
            return if (hasHindiPossessive) {
                ParsedVoiceCommand.YouTubeSearch(
                    query = "$subject song",
                    displayQuery = subject,
                    isSongRequest = true
                )
            } else {
                val searchLabel = if (hasPluralHint) "$subject songs" else working
                ParsedVoiceCommand.YouTubeSearch(
                    query = searchLabel,
                    displayQuery = searchLabel,
                    isSongRequest = true
                )
            }
        }

        val looksMusical = MUSICAL_HINT_REGEX.containsMatchIn(raw)
        return ParsedVoiceCommand.YouTubeSearch(
            query = working,
            displayQuery = working,
            isSongRequest = looksMusical
        )
    }

    private fun isGenericSongPlaceholder(text: String): Boolean {
        val tokens = text.trim()
            .lowercase(Locale.ROOT)
            .split(WHITESPACE_SPLIT_REGEX)
            .filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return true
        return tokens.all { it in GENERIC_SONG_TOKENS }
    }

    fun classifyActionIntent(transcript: String): ZoyaActionIntent {
        return when (val cmd = parseCommand(transcript)) {
            is ParsedVoiceCommand.YouTubeOpen,
            is ParsedVoiceCommand.LaunchApp,
            ParsedVoiceCommand.OpenCamera,
            ParsedVoiceCommand.OpenSettings,
            ParsedVoiceCommand.OpenWifi,
            ParsedVoiceCommand.OpenBluetooth,
            is ParsedVoiceCommand.OpenCoding,
            is ParsedVoiceCommand.OpenEntertainment,
            ParsedVoiceCommand.OpenDailyCare -> ZoyaActionIntent.OPEN_APP

            is ParsedVoiceCommand.AskYouTubeSongQuery,
            is ParsedVoiceCommand.PlayMusic -> ZoyaActionIntent.PLAY_YOUTUBE_SEARCH

            is ParsedVoiceCommand.YouTubeSearch ->
                if (cmd.isSongRequest) ZoyaActionIntent.PLAY_YOUTUBE_SEARCH else ZoyaActionIntent.SEARCH_YOUTUBE

            is ParsedVoiceCommand.CallContact -> ZoyaActionIntent.CALL_CONTACT

            else -> ZoyaActionIntent.GENERAL_CONVERSATION
        }
    }

    fun parseCommand(transcript: String): ParsedVoiceCommand? {
        var clean = transcript.trim().replace(TRAILING_PUNCT_REGEX, "").trim()
        while (FILLER_PREFIX_REGEX.containsMatchIn(clean)) {
            clean = clean.replaceFirst(FILLER_PREFIX_REGEX, "").trim()
        }
        if (clean.isEmpty()) return null

        if (YT_MUSIC_OPEN_REGEX.matches(clean)) {
            return ParsedVoiceCommand.LaunchApp("youtube music")
        }

        if (YT_OPEN_REGEX.matches(clean)) {
            return ParsedVoiceCommand.YouTubeOpen()
        }

        val ytMatch = YT_SUFFIX_REGEX.find(clean) ?: YT_PREFIX_REGEX.find(clean)
        val ytRaw = ytMatch?.groupValues?.getOrNull(1)?.trim().orEmpty()
        if (ytRaw.isNotEmpty()) {
            val cleaned = cleanSubjectForYouTube(ytRaw)
            if (cleaned is ParsedVoiceCommand.YouTubeSearch) {
                val explicitPlayVerb = EXPLICIT_PLAY_PREFIX_REGEX.containsMatchIn(clean) ||
                    EXPLICIT_PLAY_WORD_REGEX.containsMatchIn(clean)
                return cleaned.copy(isSongRequest = cleaned.isSongRequest || explicitPlayVerb)
            }
            return cleaned
        }

        if (MISSING_SONG_ONLY_REGEX.matches(clean)) {
            return ParsedVoiceCommand.AskYouTubeSongQuery
        }

        val songSearchMatch = HINDI_SONG_SEARCH_REGEX.find(clean)
        val songQuery = songSearchMatch?.groupValues?.getOrNull(1)?.trim().orEmpty()
        if (songQuery.isNotEmpty()) {
            return if (isGenericSongPlaceholder(songQuery)) {
                ParsedVoiceCommand.AskYouTubeSongQuery
            } else {
                ParsedVoiceCommand.YouTubeSearch(
                    query = "$songQuery song",
                    displayQuery = songQuery,
                    isSongRequest = true
                )
            }
        }

        val songPlayMatch = HINDI_SONG_PLAY_REGEX.find(clean)
        if (songPlayMatch != null) {
            val subject = songPlayMatch.groupValues[1].trim()
            val possessive = songPlayMatch.groupValues[2].trim()
            val noun = songPlayMatch.groupValues[3].trim()
            if (isGenericSongPlaceholder(subject)) {
                return ParsedVoiceCommand.AskYouTubeSongQuery
            }
            val isPlural = noun.equals("songs", ignoreCase = true) ||
                noun.equals("gane", ignoreCase = true) ||
                noun.equals("gaane", ignoreCase = true) ||
                noun == "गाने"
            val query = if (possessive.isEmpty() && isPlural) "$subject songs" else "$subject song"
            val display = if (possessive.isEmpty() && isPlural) "$subject songs" else subject
            return ParsedVoiceCommand.YouTubeSearch(
                query = query,
                displayQuery = display,
                isSongRequest = true
            )
        }

        val genericSearchMatch = HINDI_GENERIC_SEARCH_REGEX.find(clean)
        val genericQuery = genericSearchMatch?.groupValues?.getOrNull(1)?.trim().orEmpty()
        if (genericQuery.isNotEmpty()) {
            return cleanSubjectForYouTube(genericQuery)
        }

        if (MUSIC_PAUSE_REGEX.containsMatchIn(clean)) {
            return ParsedVoiceCommand.MediaControl(MediaControlAction.PAUSE)
        }
        if (MUSIC_PLAY_RESUME_REGEX.matches(clean)) {
            return ParsedVoiceCommand.MediaControl(MediaControlAction.PLAY)
        }
        if (MUSIC_NEXT_REGEX.containsMatchIn(clean)) {
            return ParsedVoiceCommand.MediaControl(MediaControlAction.NEXT)
        }
        if (MUSIC_PREV_REGEX.containsMatchIn(clean)) {
            return ParsedVoiceCommand.MediaControl(MediaControlAction.PREVIOUS)
        }

        val musicMatch = MUSIC_PLAY_QUERY_REGEX.find(clean)
        val musicQuery = musicMatch?.groupValues?.getOrNull(1)?.trim().orEmpty()
        if (musicQuery.isNotEmpty()) {
            return ParsedVoiceCommand.PlayMusic(musicQuery)
        }

        val callHindi = CALL_HINDI_REGEX.find(clean)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        if (callHindi.isNotEmpty()) {
            return ParsedVoiceCommand.CallContact(callHindi)
        }
        val callEn = CALL_ENGLISH_REGEX.find(clean)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        if (callEn.isNotEmpty()) {
            return ParsedVoiceCommand.CallContact(callEn)
        }

        if (TORCH_ON_REGEX.containsMatchIn(clean)) {
            return ParsedVoiceCommand.Flashlight(true)
        }
        if (TORCH_OFF_REGEX.containsMatchIn(clean)) {
            return ParsedVoiceCommand.Flashlight(false)
        }
        val volNum = VOLUME_PERCENT_REGEX.find(clean)?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (volNum != null) {
            return ParsedVoiceCommand.SetVolume(volNum.coerceIn(0, 100))
        }
        if (VOLUME_UP_REGEX.containsMatchIn(clean)) {
            return ParsedVoiceCommand.StepVolume(true)
        }
        if (VOLUME_DOWN_REGEX.containsMatchIn(clean)) {
            return ParsedVoiceCommand.StepVolume(false)
        }
        if (WIFI_REGEX.containsMatchIn(clean)) {
            return ParsedVoiceCommand.OpenWifi
        }
        if (BLUETOOTH_REGEX.containsMatchIn(clean)) {
            return ParsedVoiceCommand.OpenBluetooth
        }
        if (TIME_REGEX.matches(clean)) {
            return ParsedVoiceCommand.TellTime
        }
        if (DATE_REGEX.matches(clean)) {
            return ParsedVoiceCommand.TellDate
        }
        if (SCREENSHOT_REGEX.containsMatchIn(clean)) {
            return ParsedVoiceCommand.TakeScreenshot
        }
        if (CAMERA_REGEX.matches(clean)) {
            return ParsedVoiceCommand.OpenCamera
        }
        if (SETTINGS_REGEX.matches(clean)) {
            return ParsedVoiceCommand.OpenSettings
        }

        if (ENTERTAINMENT_OPEN_REGEX.containsMatchIn(clean)) {
            return ParsedVoiceCommand.OpenEntertainment(null)
        }
        if (JOKE_CMD_REGEX.containsMatchIn(clean)) {
            return ParsedVoiceCommand.OpenEntertainment(EntertainmentMode.JOKES)
        }
        if (STORY_CMD_REGEX.containsMatchIn(clean)) {
            return ParsedVoiceCommand.OpenEntertainment(EntertainmentMode.STORIES)
        }
        if (RIDDLE_CMD_REGEX.containsMatchIn(clean)) {
            return ParsedVoiceCommand.OpenEntertainment(EntertainmentMode.RIDDLES)
        }
        if (QUIZ_CMD_REGEX.containsMatchIn(clean)) {
            return ParsedVoiceCommand.OpenEntertainment(EntertainmentMode.GK_QUIZ)
        }
        if (VOICE_GAME_CMD_REGEX.containsMatchIn(clean)) {
            return ParsedVoiceCommand.OpenEntertainment(EntertainmentMode.VOICE_GAMES)
        }
        if (MOTIVATE_CMD_REGEX.containsMatchIn(clean)) {
            return ParsedVoiceCommand.OpenEntertainment(EntertainmentMode.MOTIVATION)
        }
        if (DAILY_CARE_OPEN_REGEX.containsMatchIn(clean)) {
            return ParsedVoiceCommand.OpenDailyCare
        }
        if (MORNING_CHECKIN_REGEX.matches(clean)) {
            return ParsedVoiceCommand.DailyCareCheckIn(isMorning = true)
        }
        if (EVENING_CHECKIN_REGEX.matches(clean)) {
            return ParsedVoiceCommand.DailyCareCheckIn(isMorning = false)
        }
        if (WATER_REMINDER_REGEX.containsMatchIn(clean)) {
            return ParsedVoiceCommand.ProposeCareReminder(
                PendingReminderConfirmation(
                    type = CareReminderType.WATER_BREAK,
                    title = CareReminderType.WATER_BREAK.defaultTitle,
                    message = CareReminderType.WATER_BREAK.defaultMessage,
                    timeLabel = CareReminderType.WATER_BREAK.defaultTime,
                    repeatMinutes = 90
                )
            )
        }
        if (STUDY_REMINDER_REGEX.containsMatchIn(clean)) {
            return ParsedVoiceCommand.ProposeCareReminder(
                PendingReminderConfirmation(
                    type = CareReminderType.STUDY_WORK,
                    title = CareReminderType.STUDY_WORK.defaultTitle,
                    message = CareReminderType.STUDY_WORK.defaultMessage,
                    timeLabel = CareReminderType.STUDY_WORK.defaultTime,
                    repeatMinutes = 0
                )
            )
        }
        if (BIRTHDAY_REMINDER_REGEX.containsMatchIn(clean)) {
            return ParsedVoiceCommand.ProposeCareReminder(
                PendingReminderConfirmation(
                    type = CareReminderType.BIRTHDAY_EVENT,
                    title = clean.take(60),
                    message = CareReminderType.BIRTHDAY_EVENT.defaultMessage,
                    timeLabel = CareReminderType.BIRTHDAY_EVENT.defaultTime,
                    dateLabel = "",
                    repeatMinutes = 0
                )
            )
        }

        val lower = clean.lowercase(Locale.ROOT)
        if (lower == "go home" || lower == "home screen" || lower == "home jao" || lower == "होम जाओ") {
            return ParsedVoiceCommand.AccessibilityNav(AccessibilityService.GLOBAL_ACTION_HOME, "Home")
        }
        if (lower == "go back" || lower == "back jao" || lower == "piche jao" || lower == "पीछे जाओ") {
            return ParsedVoiceCommand.AccessibilityNav(AccessibilityService.GLOBAL_ACTION_BACK, "Back")
        }

        val directSongMatch = DIRECT_SONG_PLAY_REGEX.find(clean) ?: DIRECT_SONG_SUFFIX_REGEX.find(clean)
        val directSongRaw = directSongMatch?.groupValues?.getOrNull(1)?.trim().orEmpty()
        if (directSongRaw.isNotEmpty() &&
            !directSongRaw.contains("game", ignoreCase = true) &&
            !directSongRaw.contains("quiz", ignoreCase = true) &&
            !directSongRaw.contains("contact", ignoreCase = true)
        ) {
            val cleaned = cleanSubjectForYouTube(directSongRaw)
            if (cleaned is ParsedVoiceCommand.YouTubeSearch) {
                return cleaned.copy(isSongRequest = true)
            }
            return cleaned
        }

        val englishSearchMatch = ENGLISH_SEARCH_REGEX.find(clean)
        val englishSearchTarget = englishSearchMatch?.groupValues?.getOrNull(1)?.trim().orEmpty()
        if (englishSearchTarget.isNotEmpty() &&
            !englishSearchTarget.contains("contact", ignoreCase = true) &&
            !englishSearchTarget.contains("settings", ignoreCase = true)
        ) {
            return cleanSubjectForYouTube(englishSearchTarget)
        }

        val openMatch = OPEN_APP_REGEX.find(clean) ?: OPEN_APP_HINDI_REGEX.find(clean)
        val appTarget = openMatch?.groupValues?.getOrNull(1)?.trim().orEmpty()
        if (appTarget.isNotEmpty()) {
            val normalizedApp = AppLauncher.normalizeAppQuery(appTarget)
            return when (normalizedApp) {
                "youtube" -> ParsedVoiceCommand.YouTubeOpen()
                "camera" -> ParsedVoiceCommand.OpenCamera
                "settings", "android settings", "system settings" -> ParsedVoiceCommand.OpenSettings
                else -> ParsedVoiceCommand.LaunchApp(appTarget)
            }
        }

        val knownAppChalao = OPEN_KNOWN_APP_CHALAO_REGEX.find(clean)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        if (knownAppChalao.isNotEmpty() && AppLauncher.resolveKnownPackage(knownAppChalao) != null) {
            val normalizedKnown = AppLauncher.normalizeAppQuery(knownAppChalao)
            return if (normalizedKnown == "youtube") {
                ParsedVoiceCommand.YouTubeOpen()
            } else {
                ParsedVoiceCommand.LaunchApp(knownAppChalao)
            }
        }

        val memMatch = MEMORY_REGEX.find(clean)
        val fact = memMatch?.groupValues?.getOrNull(1)?.trim().orEmpty()
        if (fact.length >= 3) {
            return ParsedVoiceCommand.SaveMemoryCandidate(fact.take(140))
        }

        return null
    }

    fun extractFollowUpSongQuery(replyText: String): ParsedVoiceCommand {
        var clean = replyText.trim().replace(TRAILING_PUNCT_REGEX, "").trim()
        while (FILLER_PREFIX_REGEX.containsMatchIn(clean)) {
            clean = clean.replaceFirst(FILLER_PREFIX_REGEX, "").trim()
        }
        if (clean.isEmpty() || isGenericSongPlaceholder(clean)) {
            return ParsedVoiceCommand.AskYouTubeSongQuery
        }
        val parsed = parseCommand(clean)
        if (parsed is ParsedVoiceCommand.YouTubeSearch || parsed is ParsedVoiceCommand.AskYouTubeSongQuery) {
            return parsed
        }
        return cleanSubjectForYouTube(clean).let { res ->
            if (res is ParsedVoiceCommand.YouTubeSearch) res.copy(isSongRequest = true) else res
        }
    }

    fun fallbackYouTubeIntentIfGeminiRefused(
        userTranscript: String,
        geminiReply: String
    ): ParsedVoiceCommand? {
        return fallbackActionIntentIfGeminiRefused(userTranscript, geminiReply)
    }

    fun fallbackActionIntentIfGeminiRefused(
        userTranscript: String,
        geminiReply: String
    ): ParsedVoiceCommand? {
        val refusesAction = REFUSAL_ACTION_REGEX.containsMatchIn(geminiReply)
        if (!refusesAction) return null

        val parsed = parseCommand(userTranscript)
        if (parsed != null && parsed !is ParsedVoiceCommand.SaveMemoryCandidate) {
            return parsed
        }

        val normalizedWords = userTranscript.lowercase(Locale.ROOT)
        if (SETTINGS_WORD_REGEX.containsMatchIn(normalizedWords)) {
            return ParsedVoiceCommand.OpenSettings
        }
        if (CAMERA_WORD_REGEX.containsMatchIn(normalizedWords)) {
            return ParsedVoiceCommand.OpenCamera
        }
        val mentionedKnownApp = AppLauncher.KNOWN_PACKAGES.keys
            .sortedByDescending { it.length }
            .firstOrNull { key ->
                Regex("\\b${Regex.escape(key)}\\b", RegexOption.IGNORE_CASE).containsMatchIn(userTranscript)
            }
        if (mentionedKnownApp != null) {
            return if (mentionedKnownApp == "youtube") {
                ParsedVoiceCommand.YouTubeOpen()
            } else {
                ParsedVoiceCommand.LaunchApp(mentionedKnownApp)
            }
        }

        val mentionsYtOrSong = YT_OR_SONG_WORD_REGEX.containsMatchIn(userTranscript)
        if (mentionsYtOrSong) {
            return ParsedVoiceCommand.AskYouTubeSongQuery
        }

        return null
    }

    fun buildSafeYouTubeSearchUrl(query: String): String = AndroidActionManager.buildSafeYouTubeSearchUrl(query)

    fun executeCommand(
        context: Context,
        command: ParsedVoiceCommand,
        userName: String = "Rehan Boss"
    ): CompanionCommandOutcome {
        return when (command) {
            is ParsedVoiceCommand.YouTubeOpen -> AndroidActionManager.openYouTube(context, userName)
            is ParsedVoiceCommand.YouTubeSearch -> AndroidActionManager.searchYouTube(
                context = context,
                query = command.query,
                spokenLabel = command.displayQuery,
                isSongRequest = command.isSongRequest
            )
            ParsedVoiceCommand.AskYouTubeSongQuery -> AndroidActionManager.askWhichYouTubeSongOutcome()
            is ParsedVoiceCommand.PlayMusic -> AndroidActionManager.playMusic(context, command.query)
            is ParsedVoiceCommand.MediaControl -> AndroidActionManager.controlMediaPlayback(context, command.action)
            is ParsedVoiceCommand.LaunchApp -> AndroidActionManager.launchInstalledApp(context, command.appQuery, userName)
            is ParsedVoiceCommand.Flashlight -> AndroidActionManager.setFlashlight(context, command.enabled)
            is ParsedVoiceCommand.SetVolume -> AndroidActionManager.setMediaVolumePercent(context, command.percent)
            is ParsedVoiceCommand.StepVolume -> AndroidActionManager.stepMediaVolume(context, command.increase)
            ParsedVoiceCommand.OpenCamera -> AndroidActionManager.openCamera(context, userName)
            ParsedVoiceCommand.OpenSettings -> AndroidActionManager.openSystemSettings(context, userName)
            ParsedVoiceCommand.OpenWifi -> AndroidActionManager.openWifiSettings(context)
            ParsedVoiceCommand.OpenBluetooth -> AndroidActionManager.openBluetoothSettings(context)
            ParsedVoiceCommand.TellTime -> AndroidActionManager.tellCurrentTime()
            ParsedVoiceCommand.TellDate -> AndroidActionManager.tellCurrentDate()
            is ParsedVoiceCommand.AccessibilityNav ->
                AndroidActionManager.performAccessibilityNavigation(command.globalAction, command.label)
            is ParsedVoiceCommand.SaveMemoryCandidate -> CompanionCommandOutcome(
                spokenReply = "Kya main aapki memory me yeh preference save kar loon: ${command.fact}?",
                expression = AnimeExpression.HAPPY,
                pendingMemoryFact = command.fact
            )
            else -> CompanionCommandOutcome(
                spokenReply = "Command ready hai.",
                expression = AnimeExpression.HAPPY
            )
        }
    }
}
