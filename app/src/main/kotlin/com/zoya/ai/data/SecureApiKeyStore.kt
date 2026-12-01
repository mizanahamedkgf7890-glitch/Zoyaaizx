package com.zoya.ai.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.zoya.ai.BuildConfig
import com.zoya.ai.model.AiProvider
import com.zoya.ai.model.ApiConfiguration
import com.zoya.ai.model.ApiConnectionStatus
import com.zoya.ai.model.SUPPORTED_GEMINI_MODELS
import java.net.URI
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object ApiKeySecurityUtils {
    fun maskApiKey(rawKey: String): String {
        val clean = rawKey.trim()
        if (clean.isEmpty()) return ""
        if (clean.length <= 8) return "••••••••"
        val prefix = clean.take(4)
        val suffix = clean.takeLast(4)
        return "$prefix••••••••••••$suffix"
    }

    fun redactSecrets(message: String, secret: String?): String {
        var sanitized = message
        val cleanSecret = secret?.trim().orEmpty()
        if (cleanSecret.length >= 6) {
            sanitized = sanitized.replace(cleanSecret, "[REDACTED_KEY]")
        }
        return sanitized.replace(Regex("AIza[0-9A-Za-z_-]{12,}"), "[REDACTED_KEY]")
    }

    fun validateHttpsEndpoint(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            return "HTTPS proxy URL is required when using Custom API Provider."
        }
        return try {
            val uri = URI(trimmed)
            val scheme = uri.scheme?.lowercase()
            if (scheme != "https") {
                return "Only HTTPS endpoints are permitted for API security."
            }
            if (uri.host.isNullOrBlank()) {
                return "Enter a valid HTTPS server hostname."
            }
            null
        } catch (_: Exception) {
            "Invalid HTTPS URL format."
        }
    }
}

/**
 * Encrypts and stores API keys using Android Keystore AES-256-GCM hardware-backed keys.
 * No API credentials are embedded in BuildConfig, assets, or source control.
 */
class SecureApiKeyStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    fun loadConfiguration(): ApiConfiguration {
        val providerName = prefs.getString(KEY_PROVIDER, AiProvider.GOOGLE_GEMINI.name)
        val provider = AiProvider.entries.firstOrNull { it.name == providerName }
            ?: AiProvider.GOOGLE_GEMINI

        val defaultModel = SUPPORTED_GEMINI_MODELS.firstOrNull { it.id == BuildConfig.DEFAULT_GEMINI_MODEL }?.id
            ?: SUPPORTED_GEMINI_MODELS.first().id
        val savedModel = prefs.getString(KEY_MODEL, defaultModel)?.takeIf { it.isNotBlank() }
            ?: defaultModel

        val customUrl = prefs.getString(KEY_CUSTOM_URL, "").orEmpty()
        val decryptedKey = readDecryptedApiKey().orEmpty()
        val hasKey = decryptedKey.isNotEmpty()
        val masked = if (hasKey) ApiKeySecurityUtils.maskApiKey(decryptedKey) else ""

        val statusName = prefs.getString(KEY_CONN_STATUS, null)
        val savedStatus = ApiConnectionStatus.entries.firstOrNull { it.name == statusName }
            ?: resolveDefaultStatus(provider, hasKey, customUrl)

        val defaultMsg = when {
            provider == AiProvider.CUSTOM_PROXY && customUrl.isNotBlank() ->
                "Custom HTTPS proxy configured. Tap Test Connection to verify."
            hasKey -> "Encrypted key stored in Android Keystore. Tap Test Connection to verify."
            else -> "Add your Gemini API key or configure a secure HTTPS backend proxy."
        }

        val connMsg = prefs.getString(KEY_CONN_MSG, null)?.takeIf { it.isNotBlank() } ?: defaultMsg
        val lastTested = prefs.getString(KEY_LAST_TESTED, "Never") ?: "Never"
        val lastLatency = if (prefs.contains(KEY_LAST_LATENCY)) prefs.getLong(KEY_LAST_LATENCY, 0L) else null
        val usageCount = prefs.getInt(KEY_USAGE_COUNT, 0)

        return ApiConfiguration(
            provider = provider,
            hasSavedKey = hasKey,
            maskedKey = masked,
            selectedModel = savedModel,
            customEndpointUrl = customUrl,
            connectionStatus = savedStatus,
            connectionMessage = connMsg,
            lastTestedAt = lastTested,
            lastLatencyMs = lastLatency,
            usageRequestCount = usageCount
        )
    }

    fun readDecryptedApiKey(): String? {
        val cipherB64 = prefs.getString(KEY_ENC_SECRET, null) ?: return null
        val ivB64 = prefs.getString(KEY_ENC_IV, null) ?: return null
        return try {
            val cipherBytes = Base64.decode(cipherB64, Base64.NO_WRAP)
            val ivBytes = Base64.decode(ivB64, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(128, ivBytes))
            val plainBytes = cipher.doFinal(cipherBytes)
            String(plainBytes, Charsets.UTF_8).trim().ifEmpty { null }
        } catch (_: Exception) {
            null
        }
    }

    fun saveOrUpdateApiKey(rawKey: String): Result<ApiConfiguration> {
        val clean = rawKey.trim()
        if (clean.length < 12) {
            return Result.failure(IllegalArgumentException("API key looks too short. Paste a valid key."))
        }
        return try {
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
            val encrypted = cipher.doFinal(clean.toByteArray(Charsets.UTF_8))
            val iv = cipher.iv

            prefs.edit()
                .putString(KEY_ENC_SECRET, Base64.encodeToString(encrypted, Base64.NO_WRAP))
                .putString(KEY_ENC_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
                .putString(KEY_CONN_STATUS, ApiConnectionStatus.SAVED_UNVERIFIED.name)
                .putString(
                    KEY_CONN_MSG,
                    "API key encrypted with Android Keystore. Tap Test Connection to verify."
                )
                .apply()

            Result.success(loadConfiguration())
        } catch (ex: Exception) {
            Result.failure(
                IllegalStateException(
                    ApiKeySecurityUtils.redactSecrets(
                        "Failed to encrypt API key in Android Keystore: ${ex.message ?: "Unknown error"}",
                        clean
                    )
                )
            )
        }
    }

    fun deleteApiKey(): ApiConfiguration {
        val current = loadConfiguration()
        val nextStatus = if (current.provider == AiProvider.CUSTOM_PROXY && current.customEndpointUrl.isNotBlank()) {
            ApiConnectionStatus.SAVED_UNVERIFIED
        } else {
            ApiConnectionStatus.NOT_CONFIGURED
        }
        prefs.edit()
            .remove(KEY_ENC_SECRET)
            .remove(KEY_ENC_IV)
            .putString(KEY_CONN_STATUS, nextStatus.name)
            .putString(
                KEY_CONN_MSG,
                if (nextStatus == ApiConnectionStatus.NOT_CONFIGURED) {
                    "API key deleted from secure storage."
                } else {
                    "Key removed. Using Custom HTTPS proxy without bearer token."
                }
            )
            .remove(KEY_LAST_LATENCY)
            .apply()
        return loadConfiguration()
    }

    fun saveProviderAndEndpoint(provider: AiProvider, endpointUrl: String): ApiConfiguration {
        val cleanUrl = endpointUrl.trim()
        val hasKey = readDecryptedApiKey() != null
        val nextStatus = resolveDefaultStatus(provider, hasKey, cleanUrl)
        prefs.edit()
            .putString(KEY_PROVIDER, provider.name)
            .putString(KEY_CUSTOM_URL, cleanUrl)
            .putString(KEY_CONN_STATUS, nextStatus.name)
            .putString(
                KEY_CONN_MSG,
                when (provider) {
                    AiProvider.GOOGLE_GEMINI ->
                        if (hasKey) "Switched to Google Gemini. Tap Test Connection to verify."
                        else "Enter and save your Gemini API key to connect."
                    AiProvider.CUSTOM_PROXY ->
                        if (cleanUrl.isNotBlank()) "Custom HTTPS proxy set. Tap Test Connection to verify."
                        else "Enter an HTTPS backend proxy URL."
                }
            )
            .apply()
        return loadConfiguration()
    }

    fun saveSelectedModel(modelId: String): ApiConfiguration {
        prefs.edit()
            .putString(KEY_MODEL, modelId)
            .apply()
        return loadConfiguration()
    }

    fun saveConnectionResult(
        status: ApiConnectionStatus,
        message: String,
        testedAtLabel: String,
        latencyMs: Long?
    ): ApiConfiguration {
        val editor = prefs.edit()
            .putString(KEY_CONN_STATUS, status.name)
            .putString(KEY_CONN_MSG, message)
            .putString(KEY_LAST_TESTED, testedAtLabel)
        if (latencyMs != null) {
            editor.putLong(KEY_LAST_LATENCY, latencyMs)
        } else {
            editor.remove(KEY_LAST_LATENCY)
        }
        editor.apply()
        return loadConfiguration()
    }

    fun incrementUsageCount(): ApiConfiguration {
        val next = prefs.getInt(KEY_USAGE_COUNT, 0) + 1
        prefs.edit().putInt(KEY_USAGE_COUNT, next).apply()
        return loadConfiguration()
    }

    fun resetAll(): ApiConfiguration {
        prefs.edit().clear().apply()
        return loadConfiguration()
    }

    private fun resolveDefaultStatus(
        provider: AiProvider,
        hasKey: Boolean,
        customUrl: String
    ): ApiConnectionStatus {
        return when (provider) {
            AiProvider.GOOGLE_GEMINI ->
                if (hasKey) ApiConnectionStatus.SAVED_UNVERIFIED else ApiConnectionStatus.NOT_CONFIGURED
            AiProvider.CUSTOM_PROXY ->
                if (customUrl.isNotBlank()) ApiConnectionStatus.SAVED_UNVERIFIED else ApiConnectionStatus.NOT_CONFIGURED
        }
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEYSTORE_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEYSTORE_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEYSTORE_ALIAS = "zoya_gemini_api_key_aes_v1"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val PREFS_NAME = "zoya_secure_api_prefs"

        private const val KEY_PROVIDER = "provider"
        private const val KEY_MODEL = "selected_model"
        private const val KEY_CUSTOM_URL = "custom_endpoint_url"
        private const val KEY_ENC_SECRET = "enc_api_key"
        private const val KEY_ENC_IV = "enc_api_iv"
        private const val KEY_CONN_STATUS = "connection_status"
        private const val KEY_CONN_MSG = "connection_message"
        private const val KEY_LAST_TESTED = "last_tested_at"
        private const val KEY_LAST_LATENCY = "last_latency_ms"
        private const val KEY_USAGE_COUNT = "usage_request_count"
    }
}
