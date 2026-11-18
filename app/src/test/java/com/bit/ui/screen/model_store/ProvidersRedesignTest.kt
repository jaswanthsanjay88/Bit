package com.bit.ui.screen.model_store

import com.bit.api.free.KiloRateLimitTracker
import com.bit.api.free.RateLimitInfo
import com.bit.data.ProviderKeyStore
import org.junit.Assert.*
import org.junit.Test

class ProvidersRedesignTest {

    // ── 1. Rate Limit Meter Math & Formatting ───────────────────────────────────

    @Test
    fun testRateLimitInfo_progressAndFormatting() {
        val normalInfo = RateLimitInfo(
            usedRequests = 142,
            maxRequests = 200,
            resetMinutes = 23,
            isHeaderBased = true,
            isRateLimited = false
        )

        assertEquals(0.71f, normalInfo.progress, 0.001f)
        assertEquals("142 / 200 requests this hour · resets in 23 min", normalInfo.formattedStatus)

        val approxInfo = RateLimitInfo(
            usedRequests = 45,
            maxRequests = 200,
            resetMinutes = 15,
            isHeaderBased = false,
            isRateLimited = false
        )
        assertEquals("45 / 200 requests this hour (approx) · resets in 15 min", approxInfo.formattedStatus)

        val rateLimitedInfo = RateLimitInfo(
            usedRequests = 200,
            maxRequests = 200,
            resetMinutes = 18,
            isHeaderBased = true,
            isRateLimited = true
        )
        assertEquals(1.0f, rateLimitedInfo.progress, 0.001f)
        assertEquals("Rate limited (429) · Resets in 18 min", rateLimitedInfo.formattedStatus)
    }

    @Test
    fun testKiloRateLimitTracker_calculateResetMinutes() {
        val now = 1700000000000L // arbitrary fixed time
        val nowSec = now / 1000

        // Reset in exactly 120 seconds -> 2 minutes
        val resetSec = nowSec + 120
        val minutes = KiloRateLimitTracker.calculateResetMinutes(now, resetSec)
        assertEquals(2, minutes)

        // Reset in 65 seconds -> rounds up to 2 minutes
        val resetSec65 = nowSec + 65
        val minutes65 = KiloRateLimitTracker.calculateResetMinutes(now, resetSec65)
        assertEquals(2, minutes65)

        // Past reset time (0 or negative diff) -> fallback to minute mark
        val resetPast = nowSec - 10
        val fallbackMin = KiloRateLimitTracker.calculateResetMinutes(now, resetPast)
        assertTrue(fallbackMin in 1..60)
    }

    // ── 2. URL Validation (HTTPS Required, Localhost/LAN HTTP allowed with Warning) ──

    @Test
    fun testUrlValidation_enforcesHttpsAndAllowsLocalHttp() {
        // Valid HTTPS
        assertTrue(ProviderValidator.validateEndpointUrl("https://api.openai.com/v1") is UrlValidationResult.Valid)
        assertTrue(ProviderValidator.validateEndpointUrl("https://api.anthropic.com/v1") is UrlValidationResult.Valid)
        assertTrue(ProviderValidator.validateEndpointUrl("https://generativelanguage.googleapis.com/v1beta") is UrlValidationResult.Valid)

        // Local cleartext HTTP allowed with confirmation warning
        val localRes1 = ProviderValidator.validateEndpointUrl("http://localhost:11434")
        assertTrue(localRes1 is UrlValidationResult.RequiresConfirmationForLocalHttp)
        assertEquals("localhost", (localRes1 as UrlValidationResult.RequiresConfirmationForLocalHttp).host)

        val localRes2 = ProviderValidator.validateEndpointUrl("http://127.0.0.1:8000/v1")
        assertTrue(localRes2 is UrlValidationResult.RequiresConfirmationForLocalHttp)

        val localRes3 = ProviderValidator.validateEndpointUrl("http://192.168.1.50:11434")
        assertTrue(localRes3 is UrlValidationResult.RequiresConfirmationForLocalHttp)

        val localRes4 = ProviderValidator.validateEndpointUrl("http://desktop.local:11434")
        assertTrue(localRes4 is UrlValidationResult.RequiresConfirmationForLocalHttp)

        // Remote cleartext HTTP rejected (security guard)
        val remoteHttp = ProviderValidator.validateEndpointUrl("http://api.openai.com/v1")
        assertTrue(remoteHttp is UrlValidationResult.InvalidScheme)

        // Malformed / Empty
        assertTrue(ProviderValidator.validateEndpointUrl("") is UrlValidationResult.MalformedUrl)
        assertTrue(ProviderValidator.validateEndpointUrl("not a url") is UrlValidationResult.MalformedUrl)
    }

    // ── 3. Key Masking ───────────────────────────────────────────────────────────

    @Test
    fun testKeyMasking_safelyMasksCredentials() {
        assertEquals("", ProviderKeyStore.maskKey(null))
        assertEquals("", ProviderKeyStore.maskKey("   "))
        assertEquals("••••••••", ProviderKeyStore.maskKey("12345"))
        assertEquals("••••••••", ProviderKeyStore.maskKey("abcdefgh"))

        // Standard sk- API key
        val maskedSk = ProviderKeyStore.maskKey("sk-proj-1234567890abcdef")
        assertEquals("sk-…cdef", maskedSk)

        // Generic token
        val genericToken = ProviderKeyStore.maskKey("hf_token9876543210wxyz")
        assertEquals("hf_…wxyz", genericToken)
    }

    // ── 4. Capability Badge Mapping ──────────────────────────────────────────────

    @Test
    fun testCapabilityBadgeMapping_identifiesToolFidelity() {
        // High fidelity tool models
        val gptCaps = ProviderValidator.classifyModelCapabilities("gpt-4o-mini", listOf("tools", "tool_choice"))
        assertEquals(ToolSupportLevel.SUPPORTED, gptCaps.toolSupport)

        val claudeCaps = ProviderValidator.classifyModelCapabilities("claude-3-5-sonnet-20241022", listOf("tools"))
        assertEquals(ToolSupportLevel.SUPPORTED, claudeCaps.toolSupport)

        // Unreliable tool models (amber alert)
        val lfmCaps = ProviderValidator.classifyModelCapabilities("liquid/lfm-3-1.7b:free")
        assertEquals(ToolSupportLevel.UNRELIABLE, lfmCaps.toolSupport)

        val fastCaps = ProviderValidator.classifyModelCapabilities("openai-fast")
        assertEquals(ToolSupportLevel.UNRELIABLE, fastCaps.toolSupport)

        // Unknown tool models
        val unknownCaps = ProviderValidator.classifyModelCapabilities("some-random-custom-model")
        assertEquals(ToolSupportLevel.UNKNOWN, unknownCaps.toolSupport)

        // Vision and reasoning detection
        val vlCaps = ProviderValidator.classifyModelCapabilities("nemotron-3.5-super-vl:free", isVision = true)
        assertTrue(vlCaps.hasVision)

        val r1Caps = ProviderValidator.classifyModelCapabilities("deepseek-r1:free")
        assertTrue(r1Caps.hasReasoning)
        assertEquals("Free", r1Caps.pricingLabel)
    }

    // ── 5. Error-to-Message Mapping ──────────────────────────────────────────────

    @Test
    fun testErrorMapping_userFriendlyMessages() {
        val authErr = ProviderValidator.mapErrorToUserMessage("HTTP 401 Unauthorized: Invalid key")
        assertTrue(authErr.contains("Invalid API Key (401)"))

        val forbidErr = ProviderValidator.mapErrorToUserMessage("403 Forbidden: No access")
        assertTrue(forbidErr.contains("Access Denied (403)"))

        val rateLimitErr = ProviderValidator.mapErrorToUserMessage("429 Too Many Requests", resetMinutes = 23)
        assertTrue(rateLimitErr.contains("Rate Limit Reached (429)"))
        assertTrue(rateLimitErr.contains("resets in 23 min"))

        val networkErr = ProviderValidator.mapErrorToUserMessage("java.net.UnknownHostException: api.deepseek.com")
        assertTrue(networkErr.contains("Network Error"))

        val timeoutErr = ProviderValidator.mapErrorToUserMessage("java.net.SocketTimeoutException: timed out")
        assertTrue(timeoutErr.contains("Connection Timed Out"))
    }
}
