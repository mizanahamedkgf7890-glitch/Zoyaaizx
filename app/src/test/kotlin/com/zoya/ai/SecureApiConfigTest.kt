package com.zoya.ai

import com.zoya.ai.data.ApiKeySecurityUtils
import com.zoya.ai.data.ApiRuntimeCredentials
import com.zoya.ai.data.GeminiVoiceClient
import com.zoya.ai.model.AiProvider
import com.zoya.ai.model.SUPPORTED_GEMINI_MODELS
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SecureApiConfigTest {

    @Test
    fun masksLongAndShortApiKeysSafely() {
        assertEquals("", ApiKeySecurityUtils.maskApiKey("   "))
        assertEquals("••••••••", ApiKeySecurityUtils.maskApiKey("12345678"))
        val masked = ApiKeySecurityUtils.maskApiKey("AIzaSyDemoSecretKeyValue9876")
        assertTrue(masked.startsWith("AIza"))
        assertTrue(masked.endsWith("9876"))
        assertFalse(masked.contains("DemoSecretKeyValue"))
    }

    @Test
    fun redactsExplicitAndPatternSecretsFromErrorMessages() {
        val sampleSecret = "AIzaSyTestSecretToken1234567890"
        val rawError = "Request failed with key $sampleSecret on endpoint"
        val redacted = ApiKeySecurityUtils.redactSecrets(rawError, sampleSecret)
        assertFalse(redacted.contains(sampleSecret))
        assertTrue(redacted.contains("[REDACTED_KEY]"))
    }

    @Test
    fun rejectsInsecureHttpAndInvalidCustomEndpoints() {
        assertNotNull(ApiKeySecurityUtils.validateHttpsEndpoint(""))
        assertNotNull(ApiKeySecurityUtils.validateHttpsEndpoint("http://api.example.com/zoya"))
        assertNotNull(ApiKeySecurityUtils.validateHttpsEndpoint("ftp://api.example.com/zoya"))
        assertNull(ApiKeySecurityUtils.validateHttpsEndpoint("https://api.example.com/v1/zoya"))
    }

    @Test
    fun geminiClientRejectsMissingKeyAndInsecureEndpointBeforeNetwork() = runBlocking {
        val client = GeminiVoiceClient()

        val missingKeyResult = client.testConnection(
            ApiRuntimeCredentials(
                provider = AiProvider.GOOGLE_GEMINI,
                apiKey = "",
                modelName = SUPPORTED_GEMINI_MODELS.first().id
            )
        )
        assertTrue(missingKeyResult.isFailure)
        assertTrue(
            missingKeyResult.exceptionOrNull()?.message?.contains("not configured", ignoreCase = true) == true
        )

        val httpProxyResult = client.testConnection(
            ApiRuntimeCredentials(
                provider = AiProvider.CUSTOM_PROXY,
                apiKey = "proxy-token-12345",
                modelName = SUPPORTED_GEMINI_MODELS.first().id,
                customEndpointUrl = "http://insecure.example.com/proxy"
            )
        )
        assertTrue(httpProxyResult.isFailure)
        assertTrue(
            httpProxyResult.exceptionOrNull()?.message?.contains("HTTPS", ignoreCase = true) == true
        )
    }
}
