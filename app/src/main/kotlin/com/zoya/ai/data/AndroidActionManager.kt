package com.zoya.ai.data

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
import com.zoya.ai.model.AnimeExpression
import com.zoya.ai.model.CompanionActionInfo
import com.zoya.ai.model.InstalledAppSummary
import com.zoya.ai.service.ZoyaAccessibilityService
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class MediaControlAction {
    PAUSE,
    PLAY,
    NEXT,
    PREVIOUS,
    STOP
}

object AndroidActionManager {

    private val MUSIC_PACKAGE_PRIORITY = listOf(
        "com.google.android.apps.youtube.music",
        "com.spotify.music",
        "com.jio.media.jiobeats",
        "com.bsbportal.music",
        "com.gaana"
    )

    private const val YOUTUBE_PACKAGE = "com.google.android.youtube"

    fun buildSafeYouTubeSearchUrl(query: String): String {
        val clean = query.trim().replace(Regex("\\s+"), " ")
        val encoded = URLEncoder.encode(clean, Charsets.UTF_8.name())
        return "https://www.youtube.com/results?search_query=$encoded"
    }

    fun isPackageInstalled(context: Context, packageName: String): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(packageName, 0)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun askWhichYouTubeSongOutcome(): CompanionCommandOutcome {
        return CompanionCommandOutcome(
            spokenReply = "जी, कौन सा गाना? नाम या आर्टिस्ट बताइए, मैं YouTube पर खोज दूँगी।",
            expression = AnimeExpression.HAPPY,
            actionInfo = CompanionActionInfo("YouTube Music", "Ask Song Name")
        )
    }

    fun tellCurrentTime(): CompanionCommandOutcome {
        val now = Date()
        val timeText = SimpleDateFormat("h:mm a", Locale.getDefault()).format(now)
        return CompanionCommandOutcome(
            spokenReply = "अभी समय है $timeText।",
            expression = AnimeExpression.HAPPY,
            actionInfo = CompanionActionInfo("Current Time", timeText)
        )
    }

    fun tellCurrentDate(): CompanionCommandOutcome {
        val now = Date()
        val dateText = SimpleDateFormat("EEEE, d MMMM yyyy", Locale.getDefault()).format(now)
        return CompanionCommandOutcome(
            spokenReply = "आज तारीख है $dateText।",
            expression = AnimeExpression.HAPPY,
            actionInfo = CompanionActionInfo("Today's Date", dateText)
        )
    }

    fun openYouTube(context: Context, userName: String = "Rehan Boss"): CompanionCommandOutcome {
        return AppLauncher.openYouTubeApp(context, userName)
    }

    fun openYouTubeWebFallback(context: Context, userName: String = "Rehan Boss"): CompanionCommandOutcome {
        val bossName = userName.trim().ifBlank { "Rehan Boss" }
        val webYt = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com")).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return if (tryStartBrowserFallbackIntent(context, webYt)) {
            CompanionCommandOutcome(
                spokenReply = "जी $bossName, YouTube ऐप नहीं मिला, इसलिए मैंने ब्राउज़र में YouTube खोल दिया है।",
                expression = AnimeExpression.HAPPY,
                actionInfo = CompanionActionInfo("YouTube Web", "Browser")
            )
        } else {
            CompanionCommandOutcome(
                spokenReply = "माफ़ कीजिए $bossName, इस डिवाइस पर YouTube ऐप या ब्राउज़र नहीं खुल पाया।",
                expression = AnimeExpression.CARING
            )
        }
    }

    fun searchYouTube(
        context: Context,
        query: String,
        spokenLabel: String? = null,
        isSongRequest: Boolean = false
    ): CompanionCommandOutcome {
        val cleanQuery = query.trim().replace(Regex("\\s+"), " ")
        if (cleanQuery.isEmpty()) {
            return if (isSongRequest) askWhichYouTubeSongOutcome() else openYouTube(context)
        }
        val label = spokenLabel?.trim().takeIf { !it.isNullOrBlank() } ?: cleanQuery

        val uri = Uri.parse(buildSafeYouTubeSearchUrl(cleanQuery))
        val ytIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage(YOUTUBE_PACKAGE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (tryStartIntent(context, ytIntent)) {
            val reply = if (isSongRequest) {
                "जी, YouTube पर $label के गाने खोज रही हूँ।"
            } else {
                "जी, YouTube पर $label खोज रही हूँ।"
            }
            return CompanionCommandOutcome(
                spokenReply = reply,
                expression = AnimeExpression.HAPPY,
                actionInfo = CompanionActionInfo("YouTube Search", label)
            )
        }

        val browserIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val genericViewIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return if (tryStartBrowserFallbackIntent(context, browserIntent) ||
            tryStartBrowserFallbackIntent(context, genericViewIntent)
        ) {
            CompanionCommandOutcome(
                spokenReply = "YouTube ऐप उपलब्ध नहीं मिला, इसलिए मैंने ब्राउज़र में YouTube पर $label खोजा है।",
                expression = AnimeExpression.HAPPY,
                actionInfo = CompanionActionInfo("YouTube Browser", label)
            )
        } else {
            CompanionCommandOutcome(
                spokenReply = "इस डिवाइस पर YouTube ऐप या ब्राउज़र नहीं खुल पाया।",
                expression = AnimeExpression.CARING
            )
        }
    }

    fun playMusic(context: Context, query: String): CompanionCommandOutcome {
        val cleanQuery = query.trim()
        val searchIntent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
            putExtra(SearchManager.QUERY, cleanQuery)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (tryStartIntent(context, searchIntent)) {
            return CompanionCommandOutcome(
                spokenReply = "$cleanQuery खोजने के लिए म्यूज़िक प्लेयर खोल दिया है।",
                expression = AnimeExpression.PLAYFUL,
                actionInfo = CompanionActionInfo("Music Search", cleanQuery)
            )
        }

        val pm = context.packageManager
        for (pkg in MUSIC_PACKAGE_PRIORITY) {
            val appIntent = pm.getLaunchIntentForPackage(pkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (appIntent != null && tryStartIntent(context, appIntent)) {
                return CompanionCommandOutcome(
                    spokenReply = "म्यूज़िक ऐप खोल दिया है! आप $cleanQuery खोजकर सुन सकते हैं।",
                    expression = AnimeExpression.PLAYFUL,
                    actionInfo = CompanionActionInfo("Music App", pkg.substringAfterLast('.'))
                )
            }
        }

        if (cleanQuery.isNotEmpty()) {
            return searchYouTube(
                context = context,
                query = cleanQuery,
                spokenLabel = cleanQuery,
                isSongRequest = true
            )
        }

        return openYouTube(context)
    }

    fun controlMediaPlayback(context: Context, action: MediaControlAction): CompanionCommandOutcome {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return CompanionCommandOutcome(
                spokenReply = "Audio service abhi available nahi hai.",
                expression = AnimeExpression.CARING
            )

        val keyCode = when (action) {
            MediaControlAction.PAUSE -> KeyEvent.KEYCODE_MEDIA_PAUSE
            MediaControlAction.PLAY -> KeyEvent.KEYCODE_MEDIA_PLAY
            MediaControlAction.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT
            MediaControlAction.PREVIOUS -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            MediaControlAction.STOP -> KeyEvent.KEYCODE_MEDIA_STOP
        }

        return try {
            val isMusicCurrentlyActive = audioManager.isMusicActive
            val downEvent = KeyEvent(KeyEvent.ACTION_DOWN, keyCode)
            val upEvent = KeyEvent(KeyEvent.ACTION_UP, keyCode)
            audioManager.dispatchMediaKeyEvent(downEvent)
            audioManager.dispatchMediaKeyEvent(upEvent)

            val label = if (isMusicCurrentlyActive) {
                when (action) {
                    MediaControlAction.PAUSE -> "Active music player ko pause command bhej diya hai."
                    MediaControlAction.PLAY -> "Active music player ko play/resume command bhej diya hai."
                    MediaControlAction.NEXT -> "Active music player ko next track command bhej diya hai."
                    MediaControlAction.PREVIOUS -> "Active music player ko previous track command bhej diya hai."
                    MediaControlAction.STOP -> "Active music player ko stop command bhej diya hai."
                }
            } else {
                when (action) {
                    MediaControlAction.PLAY ->
                        "Abhi koi active music playback verified nahi hai; resume signal bhej diya hai, ya aap YouTube par gana search karne ko bol sakte hain."
                    else ->
                        "Abhi koi active music playback detect nahi hua, phir bhi ${action.name.lowercase(Locale.ROOT)} command bhej diya hai."
                }
            }
            CompanionCommandOutcome(
                spokenReply = label,
                expression = AnimeExpression.HAPPY,
                actionInfo = CompanionActionInfo("Media Control", action.name.lowercase(Locale.ROOT))
            )
        } catch (_: Exception) {
            CompanionCommandOutcome(
                spokenReply = "Active media session par control command nahi lag paaya.",
                expression = AnimeExpression.CARING
            )
        }
    }

    fun getMediaVolumePercent(context: Context): Int {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return 60
        val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return ((current * 100f) / max).toInt().coerceIn(0, 100)
    }

    fun setMediaVolumePercent(context: Context, percent: Int): CompanionCommandOutcome {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return CompanionCommandOutcome("Audio service available nahi hai.", AnimeExpression.CARING)
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val clampedPct = percent.coerceIn(0, 100)
        val targetIndex = ((clampedPct / 100f) * max).toInt().coerceIn(0, max)
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetIndex, AudioManager.FLAG_SHOW_UI)
        val actualPct = getMediaVolumePercent(context)
        return CompanionCommandOutcome(
            spokenReply = "Media volume $actualPct percent par set kar diya hai.",
            expression = AnimeExpression.HAPPY,
            actionInfo = CompanionActionInfo("Media Volume", "$actualPct%")
        )
    }

    fun stepMediaVolume(context: Context, increase: Boolean): CompanionCommandOutcome {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return CompanionCommandOutcome("Audio service available nahi hai.", AnimeExpression.CARING)
        val dir = if (increase) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI)
        val actualPct = getMediaVolumePercent(context)
        return CompanionCommandOutcome(
            spokenReply = "Media volume ab $actualPct percent par hai.",
            expression = AnimeExpression.HAPPY,
            actionInfo = CompanionActionInfo("Media Volume", "$actualPct%")
        )
    }

    fun setFlashlight(context: Context, enabled: Boolean): CompanionCommandOutcome {
        if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)) {
            return CompanionCommandOutcome(
                spokenReply = "Is device par camera flashlight hardware available nahi hai.",
                expression = AnimeExpression.CARING
            )
        }
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return CompanionCommandOutcome("Camera service available nahi hai.", AnimeExpression.CARING)

        return try {
            val flashCameraId = cameraManager.cameraIdList.firstOrNull { id ->
                val chars = cameraManager.getCameraCharacteristics(id)
                chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
            if (flashCameraId == null) {
                return CompanionCommandOutcome(
                    spokenReply = "Device par flashlight control support nahi mila.",
                    expression = AnimeExpression.CARING
                )
            }
            cameraManager.setTorchMode(flashCameraId, enabled)
            CompanionCommandOutcome(
                spokenReply = if (enabled) "Flashlight on kar di hai!" else "Flashlight band kar di hai.",
                expression = AnimeExpression.HAPPY,
                actionInfo = CompanionActionInfo("Flashlight", if (enabled) "ON" else "OFF")
            )
        } catch (_: Exception) {
            CompanionCommandOutcome(
                spokenReply = "Flashlight abhi toggle nahi ho saki (shayad camera kisi aur app me use ho raha hai).",
                expression = AnimeExpression.CARING
            )
        }
    }

    fun openCamera(context: Context, userName: String = "Rehan Boss"): CompanionCommandOutcome {
        return AppLauncher.openCameraDirect(context, userName)
    }

    fun openSystemSettings(context: Context, userName: String = "Rehan Boss"): CompanionCommandOutcome {
        return AppLauncher.openSettingsDirect(context, userName)
    }

    fun openWifiSettings(context: Context): CompanionCommandOutcome {
        val panelIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Intent(Settings.Panel.ACTION_WIFI).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val fallback = Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return if (tryStartIntent(context, panelIntent) || tryStartIntent(context, fallback)) {
            CompanionCommandOutcome(
                spokenReply = "Wi-Fi settings open kar di hain. Android security ki wajah se Wi-Fi toggle aap directly screen se kar sakte hain.",
                expression = AnimeExpression.HAPPY,
                actionInfo = CompanionActionInfo("Wi-Fi", "Settings Opened")
            )
        } else {
            CompanionCommandOutcome("Wi-Fi settings open nahi ho sakin.", AnimeExpression.CARING)
        }
    }

    fun openBluetoothSettings(context: Context): CompanionCommandOutcome {
        val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return if (tryStartIntent(context, intent)) {
            CompanionCommandOutcome(
                spokenReply = "Bluetooth settings open kar di hain.",
                expression = AnimeExpression.HAPPY,
                actionInfo = CompanionActionInfo("Bluetooth", "Settings Opened")
            )
        } else {
            CompanionCommandOutcome("Bluetooth settings open nahi ho sakin.", AnimeExpression.CARING)
        }
    }

    fun openAccessibilitySettings(context: Context): Boolean {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return tryStartIntent(context, intent)
    }

    fun requestScreenshot(
        context: Context,
        onResult: (CompanionCommandOutcome) -> Unit
    ) {
        val service = ZoyaAccessibilityService.instance
        if (service == null) {
            onResult(
                CompanionCommandOutcome(
                    spokenReply = "Screenshot lene ke liye pehle Android Accessibility Settings me ZOYA AI Accessibility enable karna zaroori hai. Kya main settings khol doon?",
                    expression = AnimeExpression.CARING,
                    actionInfo = CompanionActionInfo("Accessibility Needed", "Tap Apps > Accessibility")
                )
            )
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            onResult(
                CompanionCommandOutcome(
                    spokenReply = "Accessibility screenshot API Android 11 ya usse naye versions par supported hai.",
                    expression = AnimeExpression.CARING
                )
            )
            return
        }
        service.captureScreenshotToCache(context) { success, detail ->
            if (success) {
                onResult(
                    CompanionCommandOutcome(
                        spokenReply = "Screenshot capture ho gaya aur app cache me save ho gaya hai!",
                        expression = AnimeExpression.CELEBRATING,
                        actionInfo = CompanionActionInfo("Screenshot Saved", detail)
                    )
                )
            } else {
                onResult(
                    CompanionCommandOutcome(
                        spokenReply = "Screenshot capture nahi ho paaya: $detail",
                        expression = AnimeExpression.CARING
                    )
                )
            }
        }
    }

    fun performAccessibilityNavigation(globalAction: Int, label: String): CompanionCommandOutcome {
        val service = ZoyaAccessibilityService.instance
            ?: return CompanionCommandOutcome(
                spokenReply = "Navigation action ke liye ZOYA AI Accessibility Service enabled honi chahiye.",
                expression = AnimeExpression.CARING,
                actionInfo = CompanionActionInfo("Accessibility Needed", label)
            )
        val ok = service.performGlobalAction(globalAction)
        return if (ok) {
            CompanionCommandOutcome(
                spokenReply = "$label action perform kar diya hai.",
                expression = AnimeExpression.HAPPY,
                actionInfo = CompanionActionInfo("Accessibility Action", label)
            )
        } else {
            CompanionCommandOutcome(
                spokenReply = "$label action Android ne allow nahi kiya.",
                expression = AnimeExpression.CARING
            )
        }
    }

    fun listInstalledApps(context: Context): List<InstalledAppSummary> {
        return AppLauncher.listInstalledApps(context)
    }

    fun launchInstalledApp(
        context: Context,
        rawQuery: String,
        userName: String = "Rehan Boss"
    ): CompanionCommandOutcome {
        return AppLauncher.launchInstalledApp(context, rawQuery, userName)
    }

    private fun tryStartIntent(context: Context, intent: Intent): Boolean {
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

    private fun tryStartBrowserFallbackIntent(context: Context, intent: Intent): Boolean {
        if (tryStartIntent(context, intent)) return true
        return try {
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
