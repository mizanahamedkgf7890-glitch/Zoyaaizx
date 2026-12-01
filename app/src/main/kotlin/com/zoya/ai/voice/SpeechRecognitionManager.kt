package com.zoya.ai.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.zoya.ai.model.ZoyaLanguage

class SpeechRecognitionManager(context: Context) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var latestPartial: String = ""
    private var hasDeliveredTerminalEvent = false
    private var listenStartNanoMs: Long = 0L
    private var speechEndNanoMs: Long = 0L

    @Volatile
    var lastSttLatencyMs: Long = 0L
        private set

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(appContext)

    fun startListening(
        language: ZoyaLanguage,
        onReady: () -> Unit,
        onRmsNormalized: (Float) -> Unit,
        onPartialTranscript: (String) -> Unit,
        onFinalTranscript: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        mainHandler.post {
            if (!isAvailable()) {
                onError("Speech recognition service is not available on this device.")
                return@post
            }

            destroyInternal()
            latestPartial = ""
            hasDeliveredTerminalEvent = false
            listenStartNanoMs = System.nanoTime() / 1_000_000L
            speechEndNanoMs = 0L

            val instance = SpeechRecognizer.createSpeechRecognizer(appContext)
            recognizer = instance

            instance.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    listenStartNanoMs = System.nanoTime() / 1_000_000L
                    onReady()
                }

                override fun onBeginningOfSpeech() = Unit

                override fun onRmsChanged(rmsdB: Float) {
                    val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                    onRmsNormalized(normalized)
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    speechEndNanoMs = System.nanoTime() / 1_000_000L
                    onRmsNormalized(0.08f)
                }

                private fun recordLatencyNow() {
                    val nowMs = System.nanoTime() / 1_000_000L
                    val base = if (speechEndNanoMs > 0L) speechEndNanoMs else listenStartNanoMs
                    lastSttLatencyMs = (nowMs - base).coerceAtLeast(1L)
                }

                override fun onError(error: Int) {
                    if (hasDeliveredTerminalEvent) return
                    val message = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                            if (latestPartial.isNotBlank()) {
                                hasDeliveredTerminalEvent = true
                                recordLatencyNow()
                                onFinalTranscript(latestPartial)
                                return
                            }
                            "No speech detected. Tap the mic and speak clearly."
                        }
                        SpeechRecognizer.ERROR_AUDIO -> "Microphone audio capture error."
                        SpeechRecognizer.ERROR_CLIENT -> "Speech client error."
                        SpeechRecognizer.ERROR_NETWORK -> "Network error during speech recognition."
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech recognition network timed out."
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer is busy. Please retry."
                        SpeechRecognizer.ERROR_SERVER -> "Speech recognition server error."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required."
                        else -> "Voice recognition failed (error code $error)."
                    }
                    hasDeliveredTerminalEvent = true
                    onError(message)
                }

                override fun onResults(results: Bundle?) {
                    if (hasDeliveredTerminalEvent) return
                    hasDeliveredTerminalEvent = true
                    recordLatencyNow()
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val transcript = matches?.firstOrNull()?.trim().orEmpty()
                    if (transcript.isNotEmpty()) {
                        onFinalTranscript(transcript)
                    } else if (latestPartial.isNotBlank()) {
                        onFinalTranscript(latestPartial)
                    } else {
                        onError("No speech recognized. Please speak again.")
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val partial = matches?.firstOrNull()?.trim().orEmpty()
                    if (partial.isNotEmpty()) {
                        latestPartial = partial
                        onPartialTranscript(partial)
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.speechLocale)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 950L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 750L)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
            }

            try {
                instance.startListening(intent)
            } catch (ex: Exception) {
                hasDeliveredTerminalEvent = true
                onError("Failed to start microphone recognition: ${ex.message ?: "Unknown error"}")
            }
        }
    }

    fun stopListening() {
        mainHandler.post {
            recognizer?.stopListening()
        }
    }

    fun cancel() {
        mainHandler.post {
            hasDeliveredTerminalEvent = true
            recognizer?.cancel()
        }
    }

    fun destroy() {
        mainHandler.post {
            destroyInternal()
        }
    }

    private fun destroyInternal() {
        hasDeliveredTerminalEvent = true
        recognizer?.destroy()
        recognizer = null
    }
}
