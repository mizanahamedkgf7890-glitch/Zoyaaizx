package com.zoya.ai.service

import android.Manifest
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.zoya.ai.MainActivity
import com.zoya.ai.R
import com.zoya.ai.controller.ZoyaAssistantController
import com.zoya.ai.model.ZoyaState
import com.zoya.ai.voice.OfflineWakeWordEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Foreground microphone service for hands-free "Hey Zoya" wake detection.
 * Delegates to OfflineWakeWordEngine (zero streaming to Gemini), obeys user Start/Stop,
 * pauses cleanly during active conversation/TTS, and reports OS background mic restrictions honestly.
 */
class WakeWordForegroundService : Service() {

    private lateinit var controller: ZoyaAssistantController
    private lateinit var wakeEngine: OfflineWakeWordEngine
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var isServiceActive = false
    private var stateObserverJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        controller = ZoyaAssistantController.getInstance(application)
        wakeEngine = OfflineWakeWordEngine(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val wakePrefs = getSharedPreferences("zoya_wake_prefs", Context.MODE_PRIVATE)

        if (intent?.action == ACTION_STOP) {
            wakePrefs.edit().putBoolean(KEY_USER_ENABLED, false).apply()
            stopWakeServiceSafely("Stopped by user", restrictionNotice = null)
            return START_NOT_STICKY
        }

        if (intent?.action == ACTION_START) {
            wakePrefs.edit().putBoolean(KEY_USER_ENABLED, true).apply()
        } else if (!wakePrefs.getBoolean(KEY_USER_ENABLED, false)) {
            stopWakeServiceSafely("Stopped", restrictionNotice = null)
            return START_NOT_STICKY
        }

        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasMic) {
            val msg = "Microphone permission is required for \"Hello Zoya\" / \"Hey Zoya\" listening. Grant mic access in app settings."
            controller.reportWakeRestriction(msg)
            stopWakeServiceSafely("Microphone permission required", restrictionNotice = msg)
            return START_NOT_STICKY
        }

        val caps = wakeEngine.inspectCapabilities()
        controller.updateWakeEngineLabel(caps.engineLabel)
        if (!caps.isAvailable) {
            val msg = "No SpeechRecognizer engine found on this device. Install or update Google Speech Services."
            controller.reportWakeRestriction(msg)
            stopWakeServiceSafely("Speech recognizer unavailable", restrictionNotice = msg)
            return START_NOT_STICKY
        }

        if (isServiceActive) {
            controller.updateWakeServiceStatus(true, "Listening for \"Hello Zoya\" / \"Hey Zoya\"")
            updateNotification("Listening for \"Hello Zoya\" / \"Hey Zoya\" (${caps.engineLabel})")
            return START_STICKY
        }

        val notification = buildNotification("Listening for \"Hello Zoya\" / \"Hey Zoya\" (${caps.engineLabel})")
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (ex: Exception) {
            val blockedMsg = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && ex is ForegroundServiceStartNotAllowedException) {
                "Android blocked background microphone service launch while app was inactive. Open ZOYA AI and tap Start Listener, or exempt ZOYA from Battery Optimization."
            } else {
                "Android restricted microphone foreground service (${ex.message ?: "SecurityException"}). Re-open ZOYA AI or use Floating tap-to-talk."
            }
            controller.updateWakeServiceStatus(false, "Blocked by Android background restriction")
            controller.reportWakeRestriction(blockedMsg)
            stopSelf()
            return START_NOT_STICKY
        }

        isServiceActive = true
        controller.reportWakeRestriction(null)
        controller.updateWakeServiceStatus(true, "Listening for \"Hello Zoya\" / \"Hey Zoya\"")

        wakeEngine.start(
            languageLocale = controller.uiState.value.language.speechLocale,
            onWakeDetected = { match ->
                controller.updateWakeServiceStatus(true, "Detected \"${match.triggerPhrase}\"")
                updateNotification("Conversation active · Speak naturally")
                controller.handleHandsFreeWakeTrigger(match)
            },
            onStopDetected = { stopPhrase ->
                controller.handleConversationStopPhrase(stopPhrase)
            },
            onStatusChanged = { label ->
                controller.updateWakeServiceStatus(true, label)
            },
            onRestricted = { reason ->
                controller.reportWakeRestriction(reason)
                stopWakeService("Mic restricted", restrictionNotice = reason)
            }
        )

        observeControllerState()
        return START_STICKY
    }

    private fun observeControllerState() {
        stateObserverJob?.cancel()
        stateObserverJob = serviceScope.launch {
            var lastPausedState: Boolean? = null
            var lastLocale: String? = null
            controller.uiState.collectLatest { ui ->
                if (!isServiceActive) return@collectLatest

                val shouldPauseWake = ui.system.isContinuousConversation ||
                    ui.isWakeGreeting ||
                    ui.state == ZoyaState.LISTENING ||
                    ui.state == ZoyaState.THINKING ||
                    ui.state == ZoyaState.SPEAKING
                val locale = ui.language.speechLocale

                if (shouldPauseWake == lastPausedState && (shouldPauseWake || locale == lastLocale)) {
                    return@collectLatest
                }
                lastPausedState = shouldPauseWake
                lastLocale = locale

                if (shouldPauseWake) {
                    wakeEngine.pause()
                    val statusText = if (ui.system.isContinuousConversation) {
                        "Continuous chat active · Say \"Stop Zoya\" when done"
                    } else {
                        "Paused during Zoya voice session"
                    }
                    controller.updateWakeServiceStatus(true, statusText)
                    updateNotification(statusText)
                } else {
                    wakeEngine.resume(locale)
                    controller.updateWakeServiceStatus(true, "Listening for \"Hello Zoya\" / \"Hey Zoya\"")
                    updateNotification("Listening for \"Hello Zoya\" / \"Hey Zoya\" (Offline)")
                }
            }
        }
    }

    private fun stopWakeServiceSafely(reason: String, restrictionNotice: String?) {
        if (!isServiceActive) {
            try {
                val standbyNotif = buildNotification("ZOYA AI · Standby")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val hasMic = ContextCompat.checkSelfPermission(
                        this,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    if (hasMic) {
                        startForeground(
                            NOTIFICATION_ID,
                            standbyNotif,
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                        )
                    } else {
                        startForeground(NOTIFICATION_ID, standbyNotif)
                    }
                } else {
                    startForeground(NOTIFICATION_ID, standbyNotif)
                }
            } catch (_: Exception) {
            }
        }
        stopWakeService(reason, restrictionNotice)
    }

    private fun stopWakeService(reason: String, restrictionNotice: String?) {
        isServiceActive = false
        stateObserverJob?.cancel()
        wakeEngine.stop()
        controller.updateWakeServiceStatus(false, reason)
        if (restrictionNotice != null) {
            controller.reportWakeRestriction(restrictionNotice)
        }
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        }
        stopSelf()
    }

    override fun onDestroy() {
        isServiceActive = false
        stateObserverJob?.cancel()
        wakeEngine.stop()
        serviceScope.cancel()
        controller.updateWakeServiceStatus(false, "Stopped")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "ZOYA Hands-Free Mic Listener",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Persistent notification while offline Hey Zoya wake-word listener is active"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun updateNotification(text: String) {
        if (!isServiceActive) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        try {
            manager.notify(NOTIFICATION_ID, buildNotification(text))
        } catch (_: Exception) {
        }
    }

    private fun buildNotification(statusText: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val openPending = PendingIntent.getActivity(
            this,
            101,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, WakeWordForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            102,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("ZOYA AI · Microphone Active")
            .setContentText(statusText)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPending)
            .addAction(0, "Stop Listening", stopPending)
            .build()
    }

    companion object {
        const val ACTION_START = "com.zoya.ai.action.WAKE_START"
        const val ACTION_STOP = "com.zoya.ai.action.WAKE_STOP"
        private const val KEY_USER_ENABLED = "wake_service_user_enabled"
        private const val CHANNEL_ID = "zoya_wake_channel"
        private const val NOTIFICATION_ID = 4102
    }
}
