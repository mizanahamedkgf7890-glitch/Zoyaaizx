package com.zoya.ai.data

import android.os.SystemClock
import com.zoya.ai.model.AiProvider
import com.zoya.ai.model.CompanionMemoryState
import com.zoya.ai.model.ConversationTurn
import com.zoya.ai.model.ZoyaLanguage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import kotlin.coroutines.coroutineContext
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.pow

data class ApiRuntimeCredentials(
    val provider: AiProvider,
    val apiKey: String,
    val modelName: String,
    val customEndpointUrl: String = ""
)

data class ApiConnectionTestResult(
    val modelUsed: String,
    val latencyMs: Long
)

data class GeminiStreamResult(
    val reply: ParsedCompanionReply,
    val firstChunkLatencyMs: Long?,
    val totalLatencyMs: Long,
    val usedStreaming: Boolean
)

class GeminiRateLimitException(
    val cooldownSec: Int,
    val hindiMessage: String,
    message: String
) : IllegalStateException(message)

class GeminiVoiceClient {

    private val voiceRequestMutex = Mutex()

    @Volatile
    private var rateLimitUntilMs: Long = 0L

    @Volatile
    private var consecutive429Count: Int = 0

    fun getRemainingCooldownSeconds(): Int {
        val remainingMs = rateLimitUntilMs - System.currentTimeMillis()
        return if (remainingMs > 0L) ceil(remainingMs / 1000.0).toInt().coerceAtLeast(1) else 0
    }

    fun resetCooldownStateForTestsOrEngineReset() {
        consecutive429Count = 0
        rateLimitUntilMs = 0L
    }

    suspend fun testConnection(
        credentials: ApiRuntimeCredentials
    ): Result<ApiConnectionTestResult> = withContext(Dispatchers.IO) {
        val validationError = validateCredentials(credentials)
        if (validationError != null) {
            return@withContext Result.failure(IllegalStateException(validationError))
        }

        val payload = JSONObject()
            .put(
                "contents",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("parts", JSONArray().put(JSONObject().put("text", "Reply with OK.")))
                )
            )
            .put(
                "generationConfig",
                JSONObject().put("maxOutputTokens", 12)
            )
            .toString()

        val targetModel = credentials.modelName.ifBlank { "gemini-4-hydrogen" }
        val startedAt = SystemClock.elapsedRealtime()
        executeWithMutexAndCooldown(
            credentials = credentials,
            candidateModels = listOf(targetModel),
            payloadJson = payload,
            timeoutMs = 12_000,
            defaultFailureMessage = "Connection test did not complete."
        ) { body, usedModel ->
            val latencyMs = (SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(1L)
            val parsedReply = GeminiPayloadCodec.extractReplyText(body)
                ?: return@executeWithMutexAndCooldown Result.failure(
                    IllegalStateException("Connected to endpoint, but response payload format was unexpected.")
                )
            if (parsedReply.isBlank()) {
                return@executeWithMutexAndCooldown Result.failure(
                    IllegalStateException("Connected to endpoint, but response payload was empty.")
                )
            }
            Result.success(
                ApiConnectionTestResult(
                    modelUsed = usedModel,
                    latencyMs = latencyMs
                )
            )
        }
    }

    suspend fun streamGenerateReply(
        userTranscript: String,
        history: List<ConversationTurn>,
        language: ZoyaLanguage,
        credentials: ApiRuntimeCredentials,
        memory: CompanionMemoryState = CompanionMemoryState(),
        disableNativeAudio: Boolean = true,
        onFirstChunkLatency: (Long) -> Unit = {},
        onSentenceChunk: suspend (String) -> Unit = {}
    ): Result<GeminiStreamResult> = withContext(Dispatchers.IO) {
        val validationError = validateCredentials(credentials)
        if (validationError != null) {
            return@withContext Result.failure(IllegalStateException(validationError))
        }

        val cleanTranscript = userTranscript.trim()
        if (cleanTranscript.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Empty voice transcript."))
        }

        val useTools = credentials.provider == AiProvider.GOOGLE_GEMINI
        val payload = GeminiPayloadCodec.buildRequestJson(
            history = history,
            userMessage = cleanTranscript,
            language = language,
            memory = memory,
            includeTools = useTools,
            disableNativeAudio = disableNativeAudio,
            maxHistoryTurns = GeminiPayloadCodec.MAX_VOICE_HISTORY_TURNS
        )
        val primaryModel = credentials.modelName.ifBlank { "gemini-4-hydrogen" }
        val candidateModels = if (credentials.provider == AiProvider.CUSTOM_PROXY) {
            listOf(primaryModel)
        } else {
            listOf(primaryModel, "gemini-4-hydrogen", "gemini-3.1-flash-lite").distinct()
        }

        val preLockCooldown = getRemainingCooldownSeconds()
        if (preLockCooldown > 0) {
            return@withContext Result.failure(
                GeminiRateLimitException(
                    cooldownSec = preLockCooldown,
                    hindiMessage = formatHindiCooldown(preLockCooldown),
                    message = "Gemini API rate limit cooldown active (${preLockCooldown}s remaining)."
                )
            )
        }

        voiceRequestMutex.withLock {
            val lockedCooldown = getRemainingCooldownSeconds()
            if (lockedCooldown > 0) {
                return@withLock Result.failure(
                    GeminiRateLimitException(
                        cooldownSec = lockedCooldown,
                        hindiMessage = formatHindiCooldown(lockedCooldown),
                        message = "Gemini API rate limit cooldown active (${lockedCooldown}s remaining)."
                    )
                )
            }

            if (credentials.provider == AiProvider.CUSTOM_PROXY) {
                val startedAt = SystemClock.elapsedRealtime()
                val bodyRes = executeModelsWithRetriesLocked(
                    credentials = credentials,
                    candidateModels = candidateModels,
                    payloadJson = payload,
                    timeoutMs = 20_000,
                    defaultFailureMessage = "Gemini request did not complete."
                ) { body, _ ->
                    val parsed = GeminiPayloadCodec.parseCompanionReply(body)
                        ?: return@executeModelsWithRetriesLocked Result.failure(
                            IllegalStateException("Zoya could not parse a voice reply.")
                        )
                    Result.success(parsed)
                }
                return@withLock bodyRes.map { reply ->
                    val total = (SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(1L)
                    onFirstChunkLatency(total)
                    GeminiStreamResult(
                        reply = reply,
                        firstChunkLatencyMs = total,
                        totalLatencyMs = total,
                        usedStreaming = false
                    )
                }
            }

            var lastFailure: Throwable = IllegalStateException("Gemini request did not complete.")
            for (targetModel in candidateModels) {
                var shouldTryNextModel = false
                for (attempt in 0..2) {
                    coroutineContext.ensureActive()
                    val startedAt = SystemClock.elapsedRealtime()
                    val streamResult = executeStreamingSseRequest(
                        credentials = credentials,
                        targetModel = targetModel,
                        payloadJson = payload,
                        timeoutMs = 22_000,
                        startedAtElapsedMs = startedAt,
                        onFirstChunkLatency = onFirstChunkLatency,
                        onSentenceChunk = onSentenceChunk
                    )

                    var completed: Result<GeminiStreamResult>? = null
                    streamResult.fold(
                        onSuccess = { outcome ->
                            consecutive429Count = 0
                            rateLimitUntilMs = 0L
                            completed = Result.success(outcome)
                        },
                        onFailure = { ex ->
                            if (ex is CancellationException) throw ex
                            lastFailure = ex
                            if (ex is GeminiRateLimitException) {
                                completed = Result.failure(ex)
                                return@fold
                            }
                            val msg = ex.message.orEmpty()
                            if (msg.contains("HTTP 404") || msg.contains("not found", ignoreCase = true) || ex is SocketTimeoutException || msg.contains("Timeout", ignoreCase = true)) {
                                shouldTryNextModel = true
                                return@fold
                            }
                            if (msg.contains("HTTP 503") && attempt < 2) {
                                val delayMs = computeRetryDelayWithJitterMs(attempt)
                                kotlinx.coroutines.delay(delayMs)
                                return@fold
                            }
                            completed = Result.failure(ex)
                        }
                    )
                    if (completed != null) {
                        return@withLock completed!!
                    }
                    if (shouldTryNextModel) {
                        break
                    }
                }
                if (!shouldTryNextModel) break
            }

            Result.failure(lastFailure)
        }
    }

    suspend fun generateReply(
        userTranscript: String,
        history: List<ConversationTurn>,
        language: ZoyaLanguage,
        credentials: ApiRuntimeCredentials,
        memory: CompanionMemoryState = CompanionMemoryState(),
        disableNativeAudio: Boolean = true
    ): Result<ParsedCompanionReply> = withContext(Dispatchers.IO) {
        val validationError = validateCredentials(credentials)
        if (validationError != null) {
            return@withContext Result.failure(IllegalStateException(validationError))
        }

        val cleanTranscript = userTranscript.trim()
        if (cleanTranscript.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Empty voice transcript."))
        }

        val useTools = credentials.provider == AiProvider.GOOGLE_GEMINI
        val payload = GeminiPayloadCodec.buildRequestJson(
            history = history,
            userMessage = cleanTranscript,
            language = language,
            memory = memory,
            includeTools = useTools,
            disableNativeAudio = disableNativeAudio,
            maxHistoryTurns = GeminiPayloadCodec.MAX_VOICE_HISTORY_TURNS
        )
        val primaryModel = credentials.modelName.ifBlank { "gemini-4-hydrogen" }
        val candidateModels = if (credentials.provider == AiProvider.CUSTOM_PROXY) {
            listOf(primaryModel)
        } else {
            listOf(primaryModel, "gemini-4-hydrogen", "gemini-3.1-flash-lite").distinct()
        }

        executeWithMutexAndCooldown(
            credentials = credentials,
            candidateModels = candidateModels,
            payloadJson = payload,
            timeoutMs = 20_000,
            defaultFailureMessage = "Gemini request did not complete."
        ) { body, _ ->
            val parsed = GeminiPayloadCodec.parseCompanionReply(body)
                ?: return@executeWithMutexAndCooldown Result.failure(
                    IllegalStateException("Zoya could not parse a voice reply.")
                )
            Result.success(parsed)
        }
    }

    suspend fun generateCodingSolution(
        credentials: ApiRuntimeCredentials,
        payloadJson: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val validationError = validateCredentials(credentials)
        if (validationError != null) {
            return@withContext Result.failure(IllegalStateException(validationError))
        }

        val primaryModel = credentials.modelName.ifBlank { "gemini-4-hydrogen" }
        val candidateModels = if (credentials.provider == AiProvider.CUSTOM_PROXY) {
            listOf(primaryModel)
        } else {
            listOf(primaryModel, "gemini-4-neon", "gemini-4-hydrogen").distinct()
        }

        executeWithMutexAndCooldown(
            credentials = credentials,
            candidateModels = candidateModels,
            payloadJson = payloadJson,
            timeoutMs = 28_000,
            defaultFailureMessage = "Coding request did not complete."
        ) { body, _ ->
            val rawText = GeminiPayloadCodec.extractRawText(body)
                ?: return@executeWithMutexAndCooldown Result.failure(
                    IllegalStateException("Gemini returned an empty coding response.")
                )
            Result.success(rawText)
        }
    }

    suspend fun generateStructuredText(
        credentials: ApiRuntimeCredentials,
        payloadJson: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val validationError = validateCredentials(credentials)
        if (validationError != null) {
            return@withContext Result.failure(IllegalStateException(validationError))
        }

        val primaryModel = credentials.modelName.ifBlank { "gemini-4-hydrogen" }
        val candidateModels = if (credentials.provider == AiProvider.CUSTOM_PROXY) {
            listOf(primaryModel)
        } else {
            listOf(primaryModel, "gemini-4-hydrogen", "gemini-3.1-flash-lite").distinct()
        }

        executeWithMutexAndCooldown(
            credentials = credentials,
            candidateModels = candidateModels,
            payloadJson = payloadJson,
            timeoutMs = 18_000,
            defaultFailureMessage = "Entertainment request did not complete."
        ) { body, _ ->
            val rawText = GeminiPayloadCodec.extractRawText(body)
                ?: return@executeWithMutexAndCooldown Result.failure(
                    IllegalStateException("Gemini returned an empty entertainment response.")
                )
            Result.success(rawText)
        }
    }

    private suspend fun <T> executeWithMutexAndCooldown(
        credentials: ApiRuntimeCredentials,
        candidateModels: List<String>,
        payloadJson: String,
        timeoutMs: Int,
        defaultFailureMessage: String,
        parser: (body: String, modelUsed: String) -> Result<T>
    ): Result<T> {
        val preLockCooldown = getRemainingCooldownSeconds()
        if (preLockCooldown > 0) {
            return Result.failure(
                GeminiRateLimitException(
                    cooldownSec = preLockCooldown,
                    hindiMessage = formatHindiCooldown(preLockCooldown),
                    message = "Gemini API rate limit cooldown active (${preLockCooldown}s remaining)."
                )
            )
        }

        return voiceRequestMutex.withLock {
            val lockedCooldown = getRemainingCooldownSeconds()
            if (lockedCooldown > 0) {
                return@withLock Result.failure(
                    GeminiRateLimitException(
                        cooldownSec = lockedCooldown,
                        hindiMessage = formatHindiCooldown(lockedCooldown),
                        message = "Gemini API rate limit cooldown active (${lockedCooldown}s remaining)."
                    )
                )
            }

            executeModelsWithRetriesLocked(
                credentials = credentials,
                candidateModels = candidateModels,
                payloadJson = payloadJson,
                timeoutMs = timeoutMs,
                defaultFailureMessage = defaultFailureMessage,
                parser = parser
            )
        }
    }

    private suspend fun <T> executeModelsWithRetriesLocked(
        credentials: ApiRuntimeCredentials,
        candidateModels: List<String>,
        payloadJson: String,
        timeoutMs: Int,
        defaultFailureMessage: String,
        parser: (body: String, modelUsed: String) -> Result<T>
    ): Result<T> {
        var lastFailure: Throwable = IllegalStateException(defaultFailureMessage)

        for (targetModel in candidateModels) {
            var shouldTryNextModel = false
            // Bounded retry: initial attempt + up to 2 transient retries (HTTP 503 only)
            for (attempt in 0..2) {
                coroutineContext.ensureActive()
                val result = executeRequest(
                    credentials = credentials,
                    targetModel = targetModel,
                    payloadJson = payloadJson,
                    timeoutMs = timeoutMs
                )

                var completed: Result<T>? = null
                result.fold(
                    onSuccess = { body ->
                        consecutive429Count = 0
                        rateLimitUntilMs = 0L
                        completed = parser(body, targetModel)
                    },
                    onFailure = { ex ->
                        if (ex is CancellationException) throw ex
                        lastFailure = ex
                        if (ex is GeminiRateLimitException) {
                            // Never hammer fallback models on 429; honor 30s+ exponential cooldown immediately
                            completed = Result.failure(ex)
                            return@fold
                        }
                        val msg = ex.message.orEmpty()
                        if (msg.contains("HTTP 404") || msg.contains("not found", ignoreCase = true) || ex is SocketTimeoutException || msg.contains("Timeout", ignoreCase = true)) {
                            shouldTryNextModel = true
                            return@fold
                        }
                        if (msg.contains("HTTP 503") && attempt < 2) {
                            val delayMs = computeRetryDelayWithJitterMs(attempt)
                            kotlinx.coroutines.delay(delayMs)
                            return@fold
                        }
                        completed = Result.failure(ex)
                    }
                )
                if (completed != null) {
                    return completed!!
                }
                if (shouldTryNextModel) {
                    break
                }
            }
            if (!shouldTryNextModel) break
        }

        return Result.failure(lastFailure)
    }

    private fun validateCredentials(credentials: ApiRuntimeCredentials): String? {
        return when (credentials.provider) {
            AiProvider.GOOGLE_GEMINI -> {
                if (credentials.apiKey.isBlank()) {
                    "Gemini API key is not configured. Open API Key Settings to add your key."
                } else {
                    null
                }
            }
            AiProvider.CUSTOM_PROXY -> {
                ApiKeySecurityUtils.validateHttpsEndpoint(credentials.customEndpointUrl)
            }
        }
    }

    private suspend fun executeStreamingSseRequest(
        credentials: ApiRuntimeCredentials,
        targetModel: String,
        payloadJson: String,
        timeoutMs: Int,
        startedAtElapsedMs: Long,
        onFirstChunkLatency: (Long) -> Unit,
        onSentenceChunk: suspend (String) -> Unit
    ): Result<GeminiStreamResult> {
        val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$targetModel:streamGenerateContent?alt=sse"
        var connection: HttpURLConnection? = null
        var disconnectOnClose = true

        return try {
            val url = URL(endpoint)
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = timeoutMs
                useCaches = false
                doInput = true
                doOutput = true
                setRequestProperty("Connection", "keep-alive")
                setRequestProperty("Accept", "text/event-stream")
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("x-goog-api-key", credentials.apiKey.trim())
            }

            val sanitizedPayload = GeminiPayloadCodec.enforceTextOnlyPayload(payloadJson, disableNativeAudio = true)
            OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(sanitizedPayload)
                writer.flush()
            }

            val statusCode = connection.responseCode
            if (statusCode !in 200..299) {
                val errBody = connection.errorStream?.let {
                    BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { reader -> reader.readText() }
                }.orEmpty()
                return Result.failure(mapHttpError(statusCode, errBody, connection, targetModel, credentials.apiKey))
            }

            val accumulatedRawText = StringBuilder()
            val pendingSentenceBuffer = StringBuilder()
            val accumulatedTools = mutableListOf<GeminiToolCall>()
            var firstChunkLatencyMs: Long? = null
            var receivedAnySseEvent = false

            connection.inputStream.use { stream ->
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                    while (true) {
                        coroutineContext.ensureActive()
                        val rawLine = reader.readLine() ?: break
                        val trimmedLine = rawLine.trim()
                        if (!trimmedLine.startsWith("data:")) continue

                        val dataPayload = trimmedLine.removePrefix("data:").trim()
                        if (dataPayload.isEmpty() || dataPayload == "[DONE]") continue

                        receivedAnySseEvent = true
                        val extracted = GeminiPayloadCodec.extractCandidateParts(
                            responseJson = dataPayload,
                            onToolCall = { call -> accumulatedTools.add(call) },
                            onTextChunk = { chunk ->
                                accumulatedRawText.append(chunk)
                                pendingSentenceBuffer.append(chunk)
                            }
                        )

                        if (extracted && firstChunkLatencyMs == null) {
                            val latency = (SystemClock.elapsedRealtime() - startedAtElapsedMs).coerceAtLeast(1L)
                            firstChunkLatencyMs = latency
                            onFirstChunkLatency(latency)
                        }

                        if (accumulatedTools.isEmpty()) {
                            val readySentences = consumeReadyStreamSentences(pendingSentenceBuffer, isFinalFlush = false)
                            for (sentence in readySentences) {
                                coroutineContext.ensureActive()
                                onSentenceChunk(sentence)
                            }
                        }
                    }
                }
            }

            // Close stream cleanly without disconnect so JVM keep-alive pool can reuse the TLS socket.
            disconnectOnClose = false

            if (!receivedAnySseEvent) {
                // Fallback transparently if gateway returned non-SSE response.
                val fallback = executeRequest(credentials, targetModel, payloadJson, timeoutMs)
                return fallback.mapCatching { body ->
                    val parsed = GeminiPayloadCodec.parseCompanionReply(body)
                        ?: throw IllegalStateException("Zoya could not parse a voice reply.")
                    val total = (SystemClock.elapsedRealtime() - startedAtElapsedMs).coerceAtLeast(1L)
                    onFirstChunkLatency(total)
                    GeminiStreamResult(
                        reply = parsed,
                        firstChunkLatencyMs = total,
                        totalLatencyMs = total,
                        usedStreaming = false
                    )
                }
            }

            if (accumulatedTools.isEmpty()) {
                val tailSentences = consumeReadyStreamSentences(pendingSentenceBuffer, isFinalFlush = true)
                for (sentence in tailSentences) {
                    coroutineContext.ensureActive()
                    onSentenceChunk(sentence)
                }
            }

            val parsedReply = GeminiPayloadCodec.parseAccumulatedReply(
                rawAccumulatedText = accumulatedRawText.toString(),
                initialToolCalls = accumulatedTools
            ) ?: return Result.failure(IllegalStateException("Zoya could not parse a voice reply."))

            val totalMs = (SystemClock.elapsedRealtime() - startedAtElapsedMs).coerceAtLeast(1L)
            Result.success(
                GeminiStreamResult(
                    reply = parsedReply,
                    firstChunkLatencyMs = firstChunkLatencyMs ?: totalMs,
                    totalLatencyMs = totalMs,
                    usedStreaming = true
                )
            )
        } catch (cancelEx: CancellationException) {
            disconnectOnClose = true
            throw cancelEx
        } catch (timeoutEx: SocketTimeoutException) {
            disconnectOnClose = true
            Result.failure(
                SocketTimeoutException("Gemini response timed out while streaming. Please try again.")
            )
        } catch (networkEx: UnknownHostException) {
            disconnectOnClose = true
            Result.failure(
                IllegalStateException("Network connection error: unable to reach Gemini servers.")
            )
        } catch (connectEx: ConnectException) {
            disconnectOnClose = true
            Result.failure(
                IllegalStateException("Network connection error: could not connect to Gemini servers.")
            )
        } catch (ex: Exception) {
            disconnectOnClose = true
            val cleanErr = ApiKeySecurityUtils.redactSecrets(
                ex.message ?: "Network error while streaming from Gemini endpoint.",
                credentials.apiKey
            )
            Result.failure(IllegalStateException(cleanErr))
        } finally {
            if (disconnectOnClose) {
                connection?.disconnect()
            }
        }
    }

    private fun executeRequest(
        credentials: ApiRuntimeCredentials,
        targetModel: String,
        payloadJson: String,
        timeoutMs: Int
    ): Result<String> {
        val endpoint = when (credentials.provider) {
            AiProvider.GOOGLE_GEMINI ->
                "https://generativelanguage.googleapis.com/v1beta/models/$targetModel:generateContent"
            AiProvider.CUSTOM_PROXY ->
                credentials.customEndpointUrl.trim()
        }

        if (!endpoint.startsWith("https://", ignoreCase = true)) {
            return Result.failure(IllegalStateException("Insecure HTTP endpoints are blocked. HTTPS is required."))
        }

        var connection: HttpURLConnection? = null
        var disconnectOnClose = true
        return try {
            val url = URL(endpoint)
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = timeoutMs
                useCaches = false
                doInput = true
                doOutput = true
                setRequestProperty("Connection", "keep-alive")
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                if (credentials.provider == AiProvider.GOOGLE_GEMINI) {
                    setRequestProperty("x-goog-api-key", credentials.apiKey.trim())
                } else {
                    setRequestProperty("x-gemini-model", targetModel)
                    if (credentials.apiKey.isNotBlank()) {
                        setRequestProperty("Authorization", "Bearer ${credentials.apiKey.trim()}")
                    }
                }
            }

            val sanitizedPayload = GeminiPayloadCodec.enforceTextOnlyPayload(payloadJson, disableNativeAudio = true)
            OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(sanitizedPayload)
                writer.flush()
            }

            val statusCode = connection.responseCode
            val stream = if (statusCode in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }

            val body = stream?.let {
                BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { reader ->
                    reader.readText()
                }
            }.orEmpty()

            if (statusCode in 200..299) {
                disconnectOnClose = false
                Result.success(body)
            } else {
                Result.failure(mapHttpError(statusCode, body, connection, targetModel, credentials.apiKey))
            }
        } catch (cancelEx: CancellationException) {
            disconnectOnClose = true
            throw cancelEx
        } catch (timeoutEx: SocketTimeoutException) {
            disconnectOnClose = true
            Result.failure(
                SocketTimeoutException("Gemini response timed out. Please try again.")
            )
        } catch (networkEx: UnknownHostException) {
            disconnectOnClose = true
            Result.failure(
                IllegalStateException("Network connection error: unable to reach Gemini servers.")
            )
        } catch (connectEx: ConnectException) {
            disconnectOnClose = true
            Result.failure(
                IllegalStateException("Network connection error: could not connect to Gemini servers.")
            )
        } catch (ex: Exception) {
            disconnectOnClose = true
            val cleanErr = ApiKeySecurityUtils.redactSecrets(
                ex.message ?: "Network error while contacting AI endpoint.",
                credentials.apiKey
            )
            Result.failure(IllegalStateException(cleanErr))
        } finally {
            if (disconnectOnClose) {
                connection?.disconnect()
            }
        }
    }

    private fun mapHttpError(
        statusCode: Int,
        body: String,
        connection: HttpURLConnection,
        targetModel: String,
        apiKey: String
    ): Throwable {
        val rawApiMsg = GeminiPayloadCodec.extractErrorMessage(body)
        if (statusCode == 429 || body.contains("RESOURCE_EXHAUSTED", ignoreCase = true)) {
            val retryAfterHeader = connection.getHeaderField("Retry-After")?.trim()?.toIntOrNull()
                ?: extractRetryAfterFromBody(body)
            consecutive429Count += 1
            val cooldownSec = calculateCooldownSeconds(consecutive429Count, retryAfterHeader)
            rateLimitUntilMs = System.currentTimeMillis() + cooldownSec * 1000L
            val hindiMsg = formatHindiCooldown(cooldownSec)
            return GeminiRateLimitException(
                cooldownSec = cooldownSec,
                hindiMessage = hindiMsg,
                message = "Gemini API rate limit (429). $hindiMsg"
            )
        }
        val friendly = when (statusCode) {
            401, 403 -> "Authentication failed (HTTP $statusCode). Verify your Gemini API key in Settings."
            404 -> "Selected model ($targetModel) was not found (HTTP 404). Pick another model in Settings."
            503 -> "Gemini service is temporarily busy (HTTP 503). Retry in a moment."
            else -> rawApiMsg ?: "Request failed with HTTP $statusCode."
        }
        return IllegalStateException(ApiKeySecurityUtils.redactSecrets(friendly, apiKey))
    }

    companion object {
        const val INITIAL_COOLDOWN_SEC = 30
        const val MAX_COOLDOWN_SEC = 120

        private val RETRY_DELAY_JSON_REGEX = Regex("\"retryDelay\"\\s*:\\s*\"(\\d+)(?:\\.\\d+)?s\"", RegexOption.IGNORE_CASE)
        private val RETRY_TEXT_REGEX = Regex("retry\\s*(?:in|after)\\s*(\\d+)(?:\\.\\d+)?\\s*s", RegexOption.IGNORE_CASE)
        private val STREAM_SENTENCE_BOUNDARY_REGEX = Regex("[.!?।]+(?:\\s+|\\n+|$)")
        private val UNSAFE_STREAM_TOKEN_REGEX = Regex("\\[(?:ACTION|CODE|MEMORY)|\\{\\s*\"action_type\"", RegexOption.IGNORE_CASE)

        /**
         * Incrementally extracts completed sentences from streamed Gemini SSE chunks so TTS can start
         * speaking immediately on sentence #1 while remaining sentences continue streaming.
         */
        fun consumeReadyStreamSentences(
            pendingBuffer: StringBuilder,
            isFinalFlush: Boolean
        ): List<String> {
            val current = pendingBuffer.toString()
            if (current.isBlank()) {
                if (isFinalFlush) pendingBuffer.clear()
                return emptyList()
            }

            // Defer speaking inline action/code blocks until the full response parser runs.
            if (UNSAFE_STREAM_TOKEN_REGEX.containsMatchIn(current)) {
                return emptyList()
            }

            // Hold back while an incomplete bracket tag like `[EXPR:hap` is still streaming.
            val lastOpenBracket = current.lastIndexOf('[')
            val lastCloseBracket = current.lastIndexOf(']')
            if (!isFinalFlush && lastOpenBracket > lastCloseBracket) {
                return emptyList()
            }

            val emitted = mutableListOf<String>()
            var searchIndex = 0
            while (searchIndex < pendingBuffer.length) {
                val match = STREAM_SENTENCE_BOUNDARY_REGEX.find(pendingBuffer, searchIndex) ?: break
                val isEndOfCurrentText = match.range.last == pendingBuffer.lastIndex
                val hasTrailingWhitespace = match.value.any { it.isWhitespace() }
                if (!isFinalFlush && isEndOfCurrentText && !hasTrailingWhitespace) {
                    // Wait for the next chunk to confirm sentence boundary (avoids splitting numbers/URLs).
                    break
                }
                val slice = pendingBuffer.substring(0, match.range.last + 1)
                val clean = GeminiPayloadCodec.sanitizeForSpeech(slice)
                pendingBuffer.delete(0, match.range.last + 1)
                if (clean.isNotEmpty()) {
                    emitted.add(clean)
                }
                searchIndex = 0
            }

            if (isFinalFlush && pendingBuffer.isNotEmpty()) {
                val cleanTail = GeminiPayloadCodec.sanitizeForSpeech(pendingBuffer.toString())
                pendingBuffer.clear()
                if (cleanTail.isNotEmpty()) {
                    emitted.add(cleanTail)
                }
            }

            return emitted
        }

        fun calculateCooldownSeconds(
            consecutive429Count: Int,
            retryAfterHeaderSec: Int? = null
        ): Int {
            val streak = consecutive429Count.coerceAtLeast(1)
            val expSec = min(
                MAX_COOLDOWN_SEC,
                (INITIAL_COOLDOWN_SEC * 2.0.pow((streak - 1).toDouble())).toInt()
            )
            val headerClamped = (retryAfterHeaderSec ?: 0).coerceIn(0, MAX_COOLDOWN_SEC)
            return maxOf(INITIAL_COOLDOWN_SEC, expSec, headerClamped)
        }

        fun extractRetryAfterFromBody(body: String): Int? {
            if (body.isBlank()) return null
            RETRY_DELAY_JSON_REGEX.find(body)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
            return RETRY_TEXT_REGEX.find(body)?.groupValues?.getOrNull(1)?.toIntOrNull()
        }

        fun computeRetryDelayWithJitterMs(attemptIndex: Int, baseDelayMs: Long = 800L, maxDelayMs: Long = 8_000L): Long {
            val safeAttempt = attemptIndex.coerceAtLeast(0)
            val exp = min(maxDelayMs, baseDelayMs * (1L shl safeAttempt.coerceAtMost(4)))
            val jitter = (exp * 0.20).toLong()
            return min(maxDelayMs, exp + jitter)
        }

        fun formatHindiCooldown(remainingSec: Int): String {
            val safe = remainingSec.coerceAtLeast(1)
            return "Gemini API पर ज़्यादा अनुरोध आ गए हैं (429)। कृपया $safe सेकंड प्रतीक्षा करें, कूलडाउन के बाद अपने आप दोबारा प्रयास होगा।"
        }
    }
}
