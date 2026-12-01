package com.zoya.ai.voice

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.zoya.ai.data.WakeGreetingMatcher
import com.zoya.ai.data.WakeWordCommandMatch

data class WakeEngineCapabilities(
    val isAvailable: Boolean,
    val usesOnDeviceRecognizerApi: Boolean,
    val engineLabel: String
)

/**
 * Dedicated lightweight offline wake-word detection engine.
 * - Uses Android 12+ on-device SpeechRecognizer when available, or offline-preferred SpeechRecognizer.
 * - Never streams continuous audio to Gemini or cloud LLM endpoints.
 * - Releases the microphone immediately when a wake phrase or pause signal occurs.
 */
class OfflineWakeWordEngine(context: Context) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private var recognizer: SpeechRecognizer? = null
    private var recognizerUsesOnDeviceApi = false
    private var forceStandardOfflineFallback = false
    private var isRunning = false
    private var isPaused = false
    private var isRestartScheduled = false
    private var lastTriggerMs = 0L
    private var consecutiveBusyCount = 0

    private var activeLanguageLocale: String = "en-IN"
    private var onWakeCallback: ((WakeWordCommandMatch) -> Unit)? = null
    private var onStopCallback: ((String) -> Unit)? = null
    private var onStateChanged: ((String) -> Unit)? = null
    private var onFatalRestriction: ((String) -> Unit)? = null

    private val restartRunnable = Runnable {
        isRestartScheduled = false
        if (isRunning && !isPaused) {
            startBurst()
        }
    }

    fun inspectCapabilities(): WakeEngineCapabilities {
        val onDeviceApi = !forceStandardOfflineFallback && if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)
            } catch (_: Exception) {
                false
            }
        } else {
            false
        }
        val standardAvailable = SpeechRecognizer.isRecognitionAvailable(appContext)
        val label = when {
            onDeviceApi -> "On-Device Neural Engine (API ${Build.VERSION.SDK_INT})"
            standardAvailable -> "Offline SpeechRecognizer (EXTRA_PREFER_OFFLINE)"
            else -> "Unavailable on device"
        }
        return WakeEngineCapabilities(
            isAvailable = onDeviceApi || standardAvailable,
            usesOnDeviceRecognizerApi = onDeviceApi,
            engineLabel = label
        )
    }

    fun start(
        languageLocale: String,
        onWakeDetected: (WakeWordCommandMatch) -> Unit,
        onStopDetected: (String) -> Unit,
        onStatusChanged: (String) -> Unit,
        onRestricted: (String) -> Unit
    ) {
        mainHandler.post {
            activeLanguageLocale = languageLocale
            onWakeCallback = onWakeDetected
            onStopCallback = onStopDetected
            onStateChanged = onStatusChanged
            onFatalRestriction = onRestricted
            forceStandardOfflineFallback = false

            val caps = inspectCapabilities()
            if (!caps.isAvailable) {
                onRestricted("Device offline speech recognizer is unavailable.")
                return@post
            }

            isRunning = true
            isPaused = false
            consecutiveBusyCount = 0
            onStatusChanged("Listening (${caps.engineLabel})")
            scheduleBurst(40L)
        }
    }

    fun pause() {
        mainHandler.post {
            if (!isPaused) {
                isPaused = true
                mainHandler.removeCallbacks(restartRunnable)
                isRestartScheduled = false
                destroyRecognizer()
            }
        }
    }

    fun resume(languageLocale: String) {
        mainHandler.post {
            activeLanguageLocale = languageLocale
            if (isRunning && isPaused) {
                isPaused = false
                consecutiveBusyCount = 0
                val caps = inspectCapabilities()
                onStateChanged?.invoke("Listening (${caps.engineLabel})")
                scheduleBurst(180L)
            }
        }
    }

    fun stop() {
        mainHandler.post {
            isRunning = false
            isPaused = false
            forceStandardOfflineFallback = false
            mainHandler.removeCallbacks(restartRunnable)
            isRestartScheduled = false
            destroyRecognizer()
        }
    }

    private fun scheduleBurst(delayMs: Long) {
        if (!isRunning || isPaused || isRestartScheduled) return
        isRestartScheduled = true
        mainHandler.postDelayed(restartRunnable, delayMs)
    }

    private fun createOfflineRecognizer(): Pair<SpeechRecognizer, Boolean>? {
        if (!forceStandardOfflineFallback && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                if (SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)) {
                    return SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext) to true
                }
            } catch (_: Exception) {
            }
        }
        return try {
            if (SpeechRecognizer.isRecognitionAvailable(appContext)) {
                SpeechRecognizer.createSpeechRecognizer(appContext) to false
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun ensureRecognizer(): Pair<SpeechRecognizer, Boolean>? {
        val existing = recognizer
        if (existing != null) {
            return existing to recognizerUsesOnDeviceApi
        }
        val created = createOfflineRecognizer() ?: return null
        val (instance, isOnDeviceApi) = created
        recognizer = instance
        recognizerUsesOnDeviceApi = isOnDeviceApi
        attachRecognitionListener(instance)
        return created
    }

    private fun attachRecognitionListener(instance: SpeechRecognizer) {
        instance.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                if (partial.isEmpty()) return

                val stopPhrase = WakeGreetingMatcher.matchStopCommand(partial)
                if (stopPhrase != null) {
                    emitStop(stopPhrase)
                    return
                }

                val wake = WakeGreetingMatcher.matchWakeOrCommand(partial, enabled = true)
                if (wake != null && wake.inlineCommand == null) {
                    emitWake(wake)
                }
            }

            override fun onResults(results: Bundle?) {
                consecutiveBusyCount = 0
                val transcript = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                if (transcript.isNotEmpty()) {
                    val stopPhrase = WakeGreetingMatcher.matchStopCommand(transcript)
                    if (stopPhrase != null) {
                        emitStop(stopPhrase)
                        return
                    }
                    val wake = WakeGreetingMatcher.matchWakeOrCommand(transcript, enabled = true)
                    if (wake != null) {
                        emitWake(wake)
                        return
                    }
                }
                scheduleBurst(IDLE_RELISTEN_DELAY_MS)
            }

            override fun onError(error: Int) {
                if (shouldFallbackToStandardOffline(error, recognizerUsesOnDeviceApi) &&
                    SpeechRecognizer.isRecognitionAvailable(appContext)
                ) {
                    forceStandardOfflineFallback = true
                    destroyRecognizer()
                    onStateChanged?.invoke("Switched to Offline SpeechRecognizer")
                    scheduleBurst(240L)
                    return
                }

                when (error) {
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                        isRunning = false
                        destroyRecognizer()
                        onFatalRestriction?.invoke("Microphone permission revoked or denied by Android.")
                    }
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                    SpeechRecognizer.ERROR_AUDIO -> {
                        consecutiveBusyCount++
                        destroyRecognizer()
                        val backoff = calculateErrorBackoffMs(consecutiveBusyCount)
                        if (error == SpeechRecognizer.ERROR_AUDIO && consecutiveBusyCount >= 3) {
                            onStateChanged?.invoke("Mic standby · Retrying (check battery saver if screen off)")
                        } else if (consecutiveBusyCount >= 5) {
                            onStateChanged?.invoke("Mic busy in another app · Retrying safely")
                        }
                        scheduleBurst(backoff)
                    }
                    SpeechRecognizer.ERROR_CLIENT -> {
                        destroyRecognizer()
                        scheduleBurst(550L)
                    }
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                        consecutiveBusyCount = 0
                        // Reuse the existing recognizer instance to save RAM and binder churn.
                        scheduleBurst(IDLE_RELISTEN_DELAY_MS)
                    }
                    else -> {
                        destroyRecognizer()
                        scheduleBurst(1100L)
                    }
                }
            }
        })
    }

    private fun startBurst() {
        if (!isRunning || isPaused) return

        val ready = ensureRecognizer()
        if (ready == null) {
            isRunning = false
            onFatalRestriction?.invoke("Offline SpeechRecognizer service could not be created.")
            return
        }
        val (instance, isOnDeviceApi) = ready

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, activeLanguageLocale)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1100L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 850L)
            if (isOnDeviceApi && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                putExtra(RecognizerIntent.EXTRA_HIDE_PARTIAL_TRAILING_PUNCTUATION, true)
            }
        }

        try {
            instance.startListening(intent)
        } catch (ex: SecurityException) {
            isRunning = false
            destroyRecognizer()
            onFatalRestriction?.invoke("Android blocked background microphone start: ${ex.message ?: "Restricted"}")
        } catch (_: Exception) {
            destroyRecognizer()
            scheduleBurst(1400L)
        }
    }

    private fun emitWake(match: WakeWordCommandMatch) {
        val now = System.currentTimeMillis()
        if (now - lastTriggerMs < 2000L) return
        lastTriggerMs = now
        pause()
        onWakeCallback?.invoke(match)
    }

    private fun emitStop(phrase: String) {
        val now = System.currentTimeMillis()
        if (now - lastTriggerMs < 1500L) return
        lastTriggerMs = now
        pause()
        onStopCallback?.invoke(phrase)
    }

    private fun destroyRecognizer() {
        try {
            recognizer?.cancel()
            recognizer?.destroy()
        } catch (_: Exception) {
        } finally {
            recognizer = null
            recognizerUsesOnDeviceApi = false
        }
    }

    companion object {
        const val IDLE_RELISTEN_DELAY_MS = 220L
        private const val ERROR_SERVER_DISCONNECTED_CODE = 11
        private const val ERROR_LANGUAGE_NOT_SUPPORTED_CODE = 12
        private const val ERROR_LANGUAGE_UNAVAILABLE_CODE = 13
        private const val ERROR_CANNOT_CHECK_SUPPORT_CODE = 14

        fun shouldFallbackToStandardOffline(errorCode: Int, usingOnDeviceApi: Boolean): Boolean {
            if (!usingOnDeviceApi) return false
            return errorCode == SpeechRecognizer.ERROR_SERVER ||
                errorCode == ERROR_SERVER_DISCONNECTED_CODE ||
                errorCode == ERROR_LANGUAGE_NOT_SUPPORTED_CODE ||
                errorCode == ERROR_LANGUAGE_UNAVAILABLE_CODE ||
                errorCode == ERROR_CANNOT_CHECK_SUPPORT_CODE
        }

        fun calculateErrorBackoffMs(consecutiveFailures: Int): Long {
            val safeCount = consecutiveFailures.coerceAtLeast(1)
            return when (safeCount) {
                1 -> 900L
                2 -> 1800L
                3 -> 3200L
                else -> 5000L
            }
        }
    }
}
