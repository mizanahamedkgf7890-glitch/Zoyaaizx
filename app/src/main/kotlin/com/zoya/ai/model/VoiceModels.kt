package com.zoya.ai.model

enum class ZoyaState {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING,
    ERROR
}

enum class ZoyaLanguage(
    val displayName: String,
    val speechLocale: String,
    val ttsLocaleTag: String,
    val previewSample: String
) {
    HINGLISH(
        displayName = "Hinglish",
        speechLocale = "en-IN",
        ttsLocaleTag = "en-IN",
        previewSample = "Namaste Rehan Boss! Main Zoya hoon. Bataiye, aaj kya baatein karni hain?"
    ),
    HINDI(
        displayName = "हिन्दी",
        speechLocale = "hi-IN",
        ttsLocaleTag = "hi-IN",
        previewSample = "नमस्ते Rehan Boss! मैं ज़ोया हूँ। बताइए, आज आपका दिन कैसा रहा?"
    ),
    ENGLISH(
        displayName = "English",
        speechLocale = "en-IN",
        ttsLocaleTag = "en-IN",
        previewSample = "Hi Rehan Boss! I am Zoya. Tell me how your day is going whenever you want to chat."
    )
}

enum class AiProvider(
    val displayName: String,
    val subtitle: String
) {
    GOOGLE_GEMINI(
        displayName = "Google Gemini",
        subtitle = "Direct HTTPS · generativelanguage.googleapis.com"
    ),
    CUSTOM_PROXY(
        displayName = "Custom API Provider",
        subtitle = "HTTPS Backend Proxy · Server-side secret manager"
    )
}

data class GeminiModelOption(
    val id: String,
    val label: String,
    val tierLabel: String
)

val SUPPORTED_GEMINI_MODELS: List<GeminiModelOption> = listOf(
    GeminiModelOption(
        id = "gemini-4-hydrogen",
        label = "Gemini 4 Hydrogen (Flash)",
        tierLabel = "Fast Voice, Hindi/English & Coding"
    ),
    GeminiModelOption(
        id = "gemini-3.1-flash-lite",
        label = "Gemini 3.1 Flash Lite",
        tierLabel = "Ultra-Low Latency Conversational"
    ),
    GeminiModelOption(
        id = "gemini-2.5-flash",
        label = "Gemini 2.5 Flash",
        tierLabel = "Balanced General Assistant"
    ),
    GeminiModelOption(
        id = "gemini-4-neon",
        label = "Gemini 4 Neon (Pro)",
        tierLabel = "Advanced Coding & Complex Reasoning"
    ),
    GeminiModelOption(
        id = "gemini-2.5-pro",
        label = "Gemini 2.5 Pro",
        tierLabel = "Deep Analysis & Software Engineering"
    )
)

enum class ApiConnectionStatus(val label: String) {
    NOT_CONFIGURED("Not Configured"),
    SAVED_UNVERIFIED("Saved (Not Tested)"),
    TESTING("Testing Connection..."),
    CONNECTED("Connected"),
    FAILED("Connection Failed")
}

data class ApiConfiguration(
    val provider: AiProvider = AiProvider.GOOGLE_GEMINI,
    val hasSavedKey: Boolean = false,
    val maskedKey: String = "",
    val selectedModel: String = "gemini-4-hydrogen",
    val customEndpointUrl: String = "",
    val connectionStatus: ApiConnectionStatus = ApiConnectionStatus.NOT_CONFIGURED,
    val connectionMessage: String = "Add your Gemini API key or configure a secure HTTPS backend proxy.",
    val lastTestedAt: String = "Never",
    val lastLatencyMs: Long? = null,
    val usageRequestCount: Int = 0
)

data class ApiSettingsUiState(
    val isOpen: Boolean = false,
    val apiKeyInput: String = "",
    val isKeyRevealed: Boolean = false,
    val customEndpointInput: String = "",
    val isTestingConnection: Boolean = false,
    val statusFeedback: String? = null,
    val config: ApiConfiguration = ApiConfiguration()
)

data class ConversationTurn(
    val role: String,
    val text: String
)

data class FemaleVoiceOption(
    val id: String,
    val displayName: String,
    val localeTag: String,
    val qualityLabel: String,
    val qualityScore: Int,
    val isOffline: Boolean,
    val isRecommendedFemale: Boolean
)

data class VoiceEngineOption(
    val packageName: String,
    val label: String,
    val isSystemDefault: Boolean = false
)

data class VoiceSettings(
    val selectedVoiceId: String? = null,
    val selectedVoiceName: String? = null,
    val selectedEnginePackage: String? = null,
    val selectedEngineLabel: String? = null,
    val fallbackEnginePackage: String? = null,
    val voiceLocked: Boolean = false,
    val autoVoiceFallback: Boolean = true,
    val geminiNativeAudioDisabled: Boolean = true,
    val speed: Float = DEFAULT_SPEED,
    val pitch: Float = DEFAULT_PITCH,
    val preferredGeminiVoice: String = DEFAULT_GEMINI_VOICE
) {
    companion object {
        const val DEFAULT_GEMINI_VOICE = "Kore"
        const val DEFAULT_SPEED = 0.92f
        const val DEFAULT_PITCH = 1.06f
        const val MIN_SPEED = 0.70f
        const val MAX_SPEED = 1.25f
        const val MIN_PITCH = 0.85f
        const val MAX_PITCH = 1.30f
    }
}

data class PendingVoiceChange(
    val voiceId: String? = null,
    val voiceName: String,
    val enginePackage: String? = null,
    val engineLabel: String? = null,
    val isEngineChange: Boolean = false
)

enum class AnimeExpression(val label: String) {
    NEUTRAL("Calm"),
    HAPPY("Happy"),
    CARING("Caring"),
    PLAYFUL("Playful"),
    CELEBRATING("Celebrating")
}

data class CompanionMemoryState(
    val memoryEnabled: Boolean = true,
    val wakeGreetingEnabled: Boolean = true,
    val userName: String = "Rehan Boss",
    val favoriteMusic: String = "",
    val codingFocus: String = "",
    val notes: List<String> = emptyList()
)

data class CompanionActionInfo(
    val title: String,
    val subtitle: String
)

data class ContactCandidate(
    val id: String,
    val displayName: String,
    val phoneNumber: String,
    val phoneTypeLabel: String
)

data class PendingCallConfirmation(
    val spokenQuery: String,
    val candidates: List<ContactCandidate>,
    val selectedContact: ContactCandidate? = null
)

data class InstalledAppSummary(
    val label: String,
    val packageName: String
)

enum class ActiveHomeDestination {
    HOME,
    ENTERTAINMENT,
    DAILY_CARE,
    CODING_WORKSPACE,
    APPS_CONTROLS,
    API_SETTINGS
}

enum class ZoyaActionIntent {
    OPEN_APP,
    PLAY_YOUTUBE_SEARCH,
    SEARCH_YOUTUBE,
    CALL_CONTACT,
    GENERAL_CONVERSATION
}

enum class HandsFreeListeningPhase(val label: String) {
    STANDBY("Standby"),
    LISTENING_FOR_WAKE("Listening for Hey Zoya"),
    WAKE_DETECTED("Wake word detected"),
    LISTENING_TO_COMMAND("Listening to command"),
    THINKING("Thinking"),
    SPEAKING("Speaking")
}

enum class CareReminderType(
    val label: String,
    val defaultTime: String,
    val defaultTitle: String,
    val defaultMessage: String
) {
    MORNING_GREETING(
        label = "Morning Greeting",
        defaultTime = "08:30",
        defaultTitle = "Good Morning Check-In",
        defaultMessage = "Good morning! Aaj ka din pyara aur peaceful ho. Taiyar hokar paani zaroor peena."
    ),
    EVENING_CHECKIN(
        label = "Evening Check-In",
        defaultTime = "20:30",
        defaultTitle = "Evening Day Check-In",
        defaultMessage = "Shaam ho gayi hai! Aaj tumhara din kaisa raha, aur khana khaya?"
    ),
    WATER_BREAK(
        label = "Water & Break",
        defaultTime = "11:00",
        defaultTitle = "Hydration & Eye Break",
        defaultMessage = "Ek glass paani pee lo aur 2 minute screen se aankhon ko rest de do."
    ),
    STUDY_WORK(
        label = "Study & Work",
        defaultTime = "16:00",
        defaultTitle = "Focus Study / Work Reminder",
        defaultMessage = "Ab focus time shuru karne ka waqt hai. Main yahin hoon agar koi help chahiye."
    ),
    BIRTHDAY_EVENT(
        label = "Birthday / Date",
        defaultTime = "09:00",
        defaultTitle = "Important Date Reminder",
        defaultMessage = "Aaj ek special din hai! Wish karna aur celebrate karna mat bhoolna."
    ),
    MOTIVATION(
        label = "Motivation Boost",
        defaultTime = "14:00",
        defaultTitle = "Daily Encouragement",
        defaultMessage = "Chhote steps bhi badi progress banate hain. Tum bahut achha kar rahe ho!"
    )
}

data class CareReminder(
    val id: String,
    val type: CareReminderType,
    val title: String,
    val message: String,
    val timeLabel: String,
    val dateLabel: String = "",
    val repeatMinutes: Int = 0,
    val enabled: Boolean = true
)

data class PendingReminderConfirmation(
    val type: CareReminderType,
    val title: String,
    val message: String,
    val timeLabel: String,
    val dateLabel: String = "",
    val repeatMinutes: Int = 0
)

data class DailyCareState(
    val reminders: List<CareReminder> = emptyList(),
    val pendingConfirmation: PendingReminderConfirmation? = null,
    val motivationQuote: String = "Har din perfect hona zaroori nahi hai—bas apna best dena aur apna khayal rakhna kaafi hai.",
    val statusMessage: String = "Zoya asks your permission before scheduling any reminder or notification."
)

enum class EntertainmentMode(val label: String, val subtitle: String) {
    JOKES("Funny Jokes", "Lighthearted Hindi, Hinglish & English comedy"),
    STORIES("Interesting Stories", "Short uplifting, mystery & fun tales"),
    RIDDLES("Riddles & Paheli", "Guess the clue by voice or text"),
    GK_QUIZ("GK Trivia Game", "Multiple-choice General Knowledge rounds"),
    VOICE_GAMES("Voice Games", "Word Chain & interactive spoken challenges"),
    MOTIVATION("Motivation", "Warm encouragement & positive energy")
}

enum class VoiceGameType(val label: String, val hint: String) {
    WORD_CHAIN("Word Chain", "Say a word starting with the last letter of Zoya's word!"),
    GUESS_MYSTERY("Guess the Clue", "Zoya gives clues—guess the person, place, or thing!"),
    RAPID_FIRE_GK("Rapid-Fire Quiz", "Quick-fire questions to test your streak by voice!")
}

data class EntertainmentState(
    val selectedMode: EntertainmentMode = EntertainmentMode.JOKES,
    val voiceGameType: VoiceGameType = VoiceGameType.WORD_CHAIN,
    val promptTitle: String = "Zoya Entertainment Lounge",
    val promptText: String = "Chaliye thodi masti karein! Koi mode choose karein ya 'Ek joke sunao' bolein.",
    val options: List<String> = emptyList(),
    val expectedAnswer: String = "",
    val hintText: String = "",
    val explanationText: String = "",
    val isHintRevealed: Boolean = false,
    val isAnswerRevealed: Boolean = false,
    val feedbackText: String = "",
    val score: Int = 0,
    val streak: Int = 0,
    val roundNumber: Int = 0,
    val wordChainLastWord: String = "Zoya",
    val usedWords: List<String> = listOf("zoya"),
    val isLoading: Boolean = false,
    val sourceLabel: String = "Ready"
)

enum class CodingLanguageOption(
    val label: String,
    val extension: String,
    val defaultFilePath: String
) {
    KOTLIN("Kotlin", "kt", "src/Main.kt"),
    JAVA("Java", "java", "src/Main.java"),
    PYTHON("Python", "py", "main.py"),
    WEB("HTML / CSS / JS", "html", "index.html"),
    ANDROID_PROJECT("Android Project", "kt", "app/src/main/kotlin/MainActivity.kt"),
    GITHUB_ACTIONS("GitHub Actions", "yml", ".github/workflows/android-ci.yml")
}

data class WorkspaceFileEntry(
    val relativePath: String,
    val sizeBytes: Long
)

data class CodingWorkspaceState(
    val isGenerating: Boolean = false,
    val selectedLanguage: CodingLanguageOption = CodingLanguageOption.KOTLIN,
    val promptInput: String = "",
    val errorInput: String = "",
    val files: List<WorkspaceFileEntry> = emptyList(),
    val activeFilePath: String = "",
    val editorContent: String = "",
    val explanationText: String = "",
    val generatedPreview: String = "",
    val pendingFilesToWrite: Map<String, String> = emptyMap(),
    val pendingOverwritePaths: List<String> = emptyList(),
    val statusMessage: String = "Ready inside app-private zoya_workspace"
)

enum class StandbyMode(val label: String, val description: String) {
    WAKE_STANDBY(
        label = "Hey Zoya Standby",
        description = "Return to offline \"Hey Zoya\" wake-word listening after stopping conversation."
    ),
    MANUAL_IDLE(
        label = "Manual Standby",
        description = "Pause hands-free wake listening until you enable it again."
    )
}

data class VoiceDiagnosticsState(
    val wakeTestStatus: String = "Not tested",
    val sttTestStatus: String = "Not tested",
    val geminiTestStatus: String = "Not tested",
    val ttsTestStatus: String = "Not tested",
    val isRunningSttTest: Boolean = false,
    val isRunningGeminiTest: Boolean = false
)

data class OverlayAndSystemState(
    val hasMicPermission: Boolean = false,
    val hasOverlayPermission: Boolean = false,
    val hasContactsPermission: Boolean = false,
    val hasCallPhonePermission: Boolean = false,
    val hasNotificationPermission: Boolean = true,
    val isFloatingOverlayActive: Boolean = false,
    val isFloatingMinimized: Boolean = false,
    val isWakeServiceRunning: Boolean = false,
    val wakeWordUserDisabled: Boolean = false,
    val isContinuousConversation: Boolean = false,
    val handsFreePhase: HandsFreeListeningPhase = HandsFreeListeningPhase.STANDBY,
    val wakeServiceStatus: String = "Standby",
    val wakeEngineModeLabel: String = "Offline Wake Engine Ready",
    val standbyMode: StandbyMode = StandbyMode.WAKE_STANDBY,
    val wakeRestrictionNotice: String? = null,
    val isBatteryOptimizationIgnored: Boolean = false,
    val isAccessibilityServiceEnabled: Boolean = false,
    val isFlashlightOn: Boolean = false,
    val mediaVolumePercent: Int = 60,
    val installedApps: List<InstalledAppSummary> = emptyList(),
    val wakePrivacyDialogOpen: Boolean = false,
    val diagnostics: VoiceDiagnosticsState = VoiceDiagnosticsState()
)

data class ZoyaDebugTelemetry(
    val micStatus: String = "Checking permission",
    val recordingStatus: String = "Idle",
    val transcriptionResult: String = "None",
    val geminiResponse: String = "None",
    val ttsStatus: String = "Initializing",
    val playbackStatus: String = "Idle",
    val wakeLatencyMs: Long? = null,
    val sttLatencyMs: Long? = null,
    val commandExecLatencyMs: Long? = null,
    val geminiFirstChunkMs: Long? = null,
    val firstAudioLatencyMs: Long? = null
)

data class ZoyaUiState(
    val state: ZoyaState = ZoyaState.IDLE,
    val destination: ActiveHomeDestination = ActiveHomeDestination.HOME,
    val expression: AnimeExpression = AnimeExpression.HAPPY,
    val language: ZoyaLanguage = ZoyaLanguage.HINGLISH,
    val audioLevel: Float = 0f,
    val userTranscript: String = "",
    val assistantReply: String = "हेलो! बताओ, आज तुम्हारा दिन कैसा रहा?",
    val hasPlayableReply: Boolean = false,
    val statusDetail: String = "Standby · Say \"Hey Zoya\"",
    val activeVoiceLabel: String = "Female Voice Initializing",
    val activeVoiceEngineLabel: String = "System Default TTS",
    val voiceSettings: VoiceSettings = VoiceSettings(),
    val pendingVoiceChange: PendingVoiceChange? = null,
    val availableVoices: List<FemaleVoiceOption> = emptyList(),
    val availableVoiceEngines: List<VoiceEngineOption> = emptyList(),
    val voiceQualityNotice: String? = null,
    val voiceFallbackNotice: String? = null,
    val rateLimitCooldownSec: Int = 0,
    val rateLimitMessage: String? = null,
    val voiceSettingsOpen: Boolean = false,
    val companionPanelOpen: Boolean = false,
    val chatOverlayOpen: Boolean = false,
    val settingsOverlayOpen: Boolean = false,
    val companionMemory: CompanionMemoryState = CompanionMemoryState(),
    val pendingMemoryFact: String? = null,
    val pendingCall: PendingCallConfirmation? = null,
    val pendingYouTubeSongPrompt: Boolean = false,
    val codeSnippet: String? = null,
    val companionAction: CompanionActionInfo? = null,
    val isTestingVoice: Boolean = false,
    val isWakeGreeting: Boolean = false,
    val debugEnabled: Boolean = false,
    val debug: ZoyaDebugTelemetry = ZoyaDebugTelemetry(),
    val apiSettings: ApiSettingsUiState = ApiSettingsUiState(),
    val system: OverlayAndSystemState = OverlayAndSystemState(),
    val coding: CodingWorkspaceState = CodingWorkspaceState(),
    val entertainment: EntertainmentState = EntertainmentState(),
    val dailyCare: DailyCareState = DailyCareState()
)
