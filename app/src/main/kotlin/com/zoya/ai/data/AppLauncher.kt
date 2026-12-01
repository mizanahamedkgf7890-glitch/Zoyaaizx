package com.zoya.ai.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.MediaStore
import android.provider.Settings
import com.zoya.ai.model.AnimeExpression
import com.zoya.ai.model.CompanionActionInfo
import com.zoya.ai.model.InstalledAppSummary
import java.util.Locale

data class AppLaunchResult(
    val launched: Boolean,
    val appDisplayName: String,
    val packageName: String? = null,
    val errorReason: String? = null
)

/**
 * Trusted native Android application launcher using PackageManager and verified launch Intents.
 * Confirms success only after startActivity() succeeds without error and never executes shell commands.
 */
object AppLauncher {

    private val HINDI_APP_ALIASES: Map<String, String> = mapOf(
        "यूट्यूब" to "youtube",
        "यूट्यूब म्यूजिक" to "youtube music",
        "व्हाट्सऐप" to "whatsapp",
        "व्हाट्सएप" to "whatsapp",
        "इंस्टाग्राम" to "instagram",
        "क्रोम" to "chrome",
        "गूगल क्रोम" to "chrome",
        "सेटिंग्स" to "settings",
        "सेटिंग" to "settings",
        "कैमरा" to "camera",
        "गूगल मैप्स" to "google maps",
        "मैप्स" to "maps",
        "टेलीग्राम" to "telegram",
        "स्पॉटिफाई" to "spotify",
        "जीमेल" to "gmail",
        "कैलकुलेटर" to "calculator",
        "फेसबुक" to "facebook",
        "स्नैपचैट" to "snapchat",
        "फोनपे" to "phonepe",
        "पेटीएम" to "paytm",
        "गूगल पे" to "google pay",
        "फ्लिपकार्ट" to "flipkart",
        "अमेज़न" to "amazon"
    )

    internal val KNOWN_PACKAGES: Map<String, String> = linkedMapOf(
        "youtube music" to "com.google.android.apps.youtube.music",
        "yt music" to "com.google.android.apps.youtube.music",
        "youtube" to "com.google.android.youtube",
        "whatsapp business" to "com.whatsapp.w4b",
        "whatsapp" to "com.whatsapp",
        "instagram" to "com.instagram.android",
        "insta" to "com.instagram.android",
        "google chrome" to "com.android.chrome",
        "chrome" to "com.android.chrome",
        "google maps" to "com.google.android.apps.maps",
        "maps" to "com.google.android.apps.maps",
        "google pay" to "com.google.android.apps.nbu.paisa.user",
        "gpay" to "com.google.android.apps.nbu.paisa.user",
        "play store" to "com.android.vending",
        "google play" to "com.android.vending",
        "phonepe" to "com.phonepe.app",
        "paytm" to "net.one97.paytm",
        "spotify" to "com.spotify.music",
        "wynk" to "com.bsbportal.music",
        "jiosaavn" to "com.jio.media.jiobeats",
        "gaana" to "com.gaana",
        "gmail" to "com.google.android.gm",
        "calendar" to "com.google.android.calendar",
        "telegram" to "org.telegram.messenger",
        "calculator" to "com.google.android.calculator",
        "clock" to "com.google.android.deskclock",
        "dialer" to "com.google.android.dialer",
        "phone" to "com.google.android.dialer",
        "facebook" to "com.facebook.katana",
        "snapchat" to "com.snapchat.android",
        "netflix" to "com.netflix.mediaclient",
        "amazon" to "in.amazon.mShop.android.shopping",
        "flipkart" to "com.flipkart.android",
        "messages" to "com.google.android.apps.messaging",
        "contacts" to "com.google.android.contacts",
        "files" to "com.google.android.apps.nbu.files"
    )

    private val DISPLAY_NAMES: Map<String, String> = mapOf(
        "com.google.android.youtube" to "YouTube",
        "com.google.android.apps.youtube.music" to "YouTube Music",
        "com.whatsapp" to "WhatsApp",
        "com.whatsapp.w4b" to "WhatsApp Business",
        "com.instagram.android" to "Instagram",
        "com.android.chrome" to "Chrome",
        "com.spotify.music" to "Spotify",
        "com.google.android.gm" to "Gmail",
        "com.google.android.apps.maps" to "Google Maps",
        "org.telegram.messenger" to "Telegram",
        "com.phonepe.app" to "PhonePe",
        "net.one97.paytm" to "Paytm",
        "com.google.android.apps.nbu.paisa.user" to "Google Pay"
    )

    fun normalizeAppQuery(rawQuery: String): String {
        var clean = rawQuery.trim()
            .replace(Regex("[।.!?]+$"), "")
            .replace(Regex("^(?:the|my|mere\\s+phone\\s+me|mere\\s+phone\\s+ka)\\s+", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+(?:app|application|ऐप)$", RegexOption.IGNORE_CASE), "")
            .trim()
            .lowercase(Locale.ROOT)
        HINDI_APP_ALIASES[clean]?.let { clean = it }
        return clean
    }

    fun resolveKnownPackage(rawQuery: String): String? {
        val normalized = normalizeAppQuery(rawQuery)
        if (normalized.isEmpty()) return null
        KNOWN_PACKAGES[normalized]?.let { return it }
        return KNOWN_PACKAGES.entries
            .sortedByDescending { it.key.length }
            .firstOrNull { (key, _) -> normalized.contains(key) }
            ?.value
    }

    fun listInstalledApps(context: Context): List<InstalledAppSummary> {
        val pm = context.packageManager
        val launcherQuery = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return try {
            pm.queryIntentActivities(launcherQuery, 0)
                .mapNotNull { info ->
                    val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                    if (pkg == context.packageName) return@mapNotNull null
                    val label = info.loadLabel(pm)?.toString()?.trim().orEmpty()
                    if (label.isEmpty()) return@mapNotNull null
                    InstalledAppSummary(label = label, packageName = pkg)
                }
                .distinctBy { it.packageName }
                .sortedBy { it.label.lowercase(Locale.ROOT) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun launchInstalledApp(
        context: Context,
        rawQuery: String,
        userName: String = "Rehan Boss"
    ): CompanionCommandOutcome {
        val cleanQuery = rawQuery.trim()
            .replace(Regex("\\s+(?:app|application|ऐप)$", RegexOption.IGNORE_CASE), "")
            .trim()
        val normalized = normalizeAppQuery(cleanQuery)
        if (normalized.isEmpty()) {
            return CompanionCommandOutcome("कौन-सा ऐप खोलना है?", AnimeExpression.HAPPY)
        }

        val bossName = userName.trim().ifBlank { "Rehan Boss" }

        when (normalized) {
            "settings", "android settings", "system settings" -> return AndroidActionManager.openSystemSettings(context, bossName)
            "wifi", "wi-fi", "wifi settings" -> return AndroidActionManager.openWifiSettings(context)
            "bluetooth", "bluetooth settings" -> return AndroidActionManager.openBluetoothSettings(context)
            "camera" -> return AndroidActionManager.openCamera(context, bossName)
            "youtube" -> return openYouTubeApp(context, bossName)
        }

        val knownPackage = resolveKnownPackage(cleanQuery)
        if (knownPackage != null) {
            val preferredLabel = DISPLAY_NAMES[knownPackage] ?: cleanQuery
            val launchResult = launchByPackage(context, knownPackage, preferredLabel)
            if (launchResult.launched) {
                return CompanionCommandOutcome(
                    spokenReply = "जी $bossName, ${launchResult.appDisplayName} खोल रही हूँ।",
                    expression = AnimeExpression.HAPPY,
                    actionInfo = CompanionActionInfo("Opened App", launchResult.appDisplayName)
                )
            }
        }

        val installed = listInstalledApps(context)
        val matched = installed.firstOrNull {
            it.label.equals(normalized, ignoreCase = true)
        } ?: installed.firstOrNull {
            it.label.lowercase(Locale.ROOT).contains(normalized) ||
                normalized.contains(it.label.lowercase(Locale.ROOT))
        }

        if (matched != null) {
            val launchResult = launchByPackage(context, matched.packageName, matched.label)
            if (launchResult.launched) {
                return CompanionCommandOutcome(
                    spokenReply = "जी $bossName, ${launchResult.appDisplayName} खोल रही हूँ।",
                    expression = AnimeExpression.HAPPY,
                    actionInfo = CompanionActionInfo("Opened App", launchResult.appDisplayName)
                )
            }
        }

        val category = when (normalized) {
            "calculator", "calc" -> Intent.CATEGORY_APP_CALCULATOR
            "calendar" -> Intent.CATEGORY_APP_CALENDAR
            "messages", "sms" -> Intent.CATEGORY_APP_MESSAGING
            "gmail", "email", "mail" -> Intent.CATEGORY_APP_EMAIL
            "browser", "chrome" -> Intent.CATEGORY_APP_BROWSER
            "music", "spotify" -> Intent.CATEGORY_APP_MUSIC
            "contacts" -> Intent.CATEGORY_APP_CONTACTS
            "maps", "google maps" -> Intent.CATEGORY_APP_MAPS
            else -> null
        }
        if (category != null) {
            val selectorIntent = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, category).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (startActivityIfResolvable(context, selectorIntent)) {
                val label = cleanQuery.replaceFirstChar { it.uppercaseChar() }
                return CompanionCommandOutcome(
                    spokenReply = "जी $bossName, $label खोल रही हूँ।",
                    expression = AnimeExpression.HAPPY,
                    actionInfo = CompanionActionInfo("Opened App", label)
                )
            }
        }

        return CompanionCommandOutcome(
            spokenReply = "माफ़ कीजिए $bossName, मुझे इस डिवाइस पर $cleanQuery ऐप इंस्टॉल नहीं मिला।",
            expression = AnimeExpression.CARING,
            actionInfo = CompanionActionInfo("App Not Found", cleanQuery)
        )
    }

    fun openYouTubeApp(context: Context, userName: String = "Rehan Boss"): CompanionCommandOutcome {
        val bossName = userName.trim().ifBlank { "Rehan Boss" }
        val ytResult = launchByPackage(context, "com.google.android.youtube", "YouTube")
        if (ytResult.launched) {
            return CompanionCommandOutcome(
                spokenReply = "जी $bossName, YouTube खोल रही हूँ।",
                expression = AnimeExpression.HAPPY,
                actionInfo = CompanionActionInfo("YouTube", "App Opened")
            )
        }
        return AndroidActionManager.openYouTubeWebFallback(context, bossName)
    }

    fun launchByPackage(
        context: Context,
        packageName: String,
        fallbackLabel: String
    ): AppLaunchResult {
        val pm = context.packageManager
        val directIntent = pm.getLaunchIntentForPackage(packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (directIntent != null && startActivitySafely(context, directIntent)) {
            return AppLaunchResult(
                launched = true,
                appDisplayName = resolveAppLabel(pm, packageName, fallbackLabel),
                packageName = packageName
            )
        }

        val mainQuery = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            setPackage(packageName)
        }
        val resolved = try {
            pm.queryIntentActivities(mainQuery, 0).firstOrNull()
        } catch (_: Exception) {
            null
        }
        val activityInfo = resolved?.activityInfo
        if (activityInfo != null) {
            val componentIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                component = ComponentName(activityInfo.packageName, activityInfo.name)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            }
            if (startActivitySafely(context, componentIntent)) {
                val resolvedLabel = resolved.loadLabel(pm)?.toString()?.trim().orEmpty()
                    .ifBlank { fallbackLabel }
                return AppLaunchResult(
                    launched = true,
                    appDisplayName = resolvedLabel,
                    packageName = packageName
                )
            }
        }

        return AppLaunchResult(
            launched = false,
            appDisplayName = fallbackLabel,
            packageName = packageName,
            errorReason = "Launch intent unavailable for $packageName"
        )
    }

    fun openCameraDirect(context: Context, userName: String = "Rehan Boss"): CompanionCommandOutcome {
        val bossName = userName.trim().ifBlank { "Rehan Boss" }
        val intent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return if (startActivityIfResolvable(context, intent)) {
            CompanionCommandOutcome(
                spokenReply = "जी $bossName, Camera खोल रही हूँ।",
                expression = AnimeExpression.PLAYFUL,
                actionInfo = CompanionActionInfo("Camera", "Opened")
            )
        } else {
            CompanionCommandOutcome("इस डिवाइस पर Camera ऐप नहीं खुल पाया।", AnimeExpression.CARING)
        }
    }

    fun openSettingsDirect(context: Context, userName: String = "Rehan Boss"): CompanionCommandOutcome {
        val bossName = userName.trim().ifBlank { "Rehan Boss" }
        val intent = Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return if (startActivityIfResolvable(context, intent)) {
            CompanionCommandOutcome(
                spokenReply = "जी $bossName, Settings खोल रही हूँ।",
                expression = AnimeExpression.HAPPY,
                actionInfo = CompanionActionInfo("Settings", "System Settings")
            )
        } else {
            CompanionCommandOutcome("Android Settings नहीं खुल सकीं।", AnimeExpression.CARING)
        }
    }

    private fun resolveAppLabel(pm: PackageManager, packageName: String, fallback: String): String {
        DISPLAY_NAMES[packageName]?.let { return it }
        return try {
            val info = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(info)?.toString()?.trim()?.ifBlank { fallback } ?: fallback
        } catch (_: Exception) {
            fallback
        }
    }

    private fun startActivityIfResolvable(context: Context, intent: Intent): Boolean {
        return try {
            if (intent.resolveActivity(context.packageManager) != null) {
                context.startActivity(intent)
                true
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun startActivitySafely(context: Context, intent: Intent): Boolean {
        return try {
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
