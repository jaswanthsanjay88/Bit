package com.bit.ui.screen.model_store

import java.net.URI

sealed class UrlValidationResult {
    object Valid : UrlValidationResult()
    data class RequiresConfirmationForLocalHttp(val host: String) : UrlValidationResult()
    data class InvalidScheme(val message: String = "Endpoint must use https:// for secure transmission.") : UrlValidationResult()
    data class MalformedUrl(val message: String = "Invalid URL structure.") : UrlValidationResult()
}

enum class ToolSupportLevel {
    SUPPORTED,
    UNRELIABLE,
    UNKNOWN,
    UNSUPPORTED
}

data class ModelCapabilityInfo(
    val toolSupport: ToolSupportLevel,
    val hasVision: Boolean,
    val hasReasoning: Boolean,
    val pricingLabel: String? = null,
    val contextLabel: String? = null
)

object ProviderValidator {

    private val LOCAL_HOSTS = setOf(
        "localhost", "127.0.0.1", "10.0.2.2", "::1"
    )

    private val UNRELIABLE_TOOL_MODELS = setOf(
        "openai-fast",
        "liquid/lfm-3-1.7b:free",
        "liquid/lfm-3-1.7b",
        "meta-llama/llama-3.2-1b-instruct",
        "google/lyria-3-pro-preview",
        "google/lyria-3-clip-preview"
    )

    fun validateEndpointUrl(urlStr: String?): UrlValidationResult {
        val trimmed = urlStr?.trim().orEmpty()
        if (trimmed.isBlank()) return UrlValidationResult.MalformedUrl("URL cannot be empty.")

        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return UrlValidationResult.MalformedUrl("Malformed URL syntax.")
        }

        val scheme = uri.scheme?.lowercase() ?: return UrlValidationResult.MalformedUrl("Missing protocol scheme (e.g. https://).")
        val host = uri.host?.lowercase().orEmpty()

        if (scheme == "https") {
            return UrlValidationResult.Valid
        }

        if (scheme == "http") {
            val isLocal = LOCAL_HOSTS.contains(host) ||
                host.endsWith(".local") ||
                host.endsWith(".lan") ||
                host.endsWith(".home") ||
                host.endsWith(".internal") ||
                host.startsWith("192.168.") ||
                host.startsWith("10.") ||
                host.startsWith("172.")
            return if (isLocal) {
                UrlValidationResult.RequiresConfirmationForLocalHttp(host.ifBlank { "local network" })
            } else {
                UrlValidationResult.InvalidScheme("Cleartext http:// is only allowed for local hosts (localhost / LAN). Use https:// for external APIs.")
            }
        }

        return UrlValidationResult.InvalidScheme("Unsupported scheme '$scheme'. Use https://.")
    }

    fun mapErrorToUserMessage(throwableOrCode: Any?, resetMinutes: Int? = null): String {
        val str = throwableOrCode?.toString() ?: "Unknown error"
        return when {
            str.contains("401", ignoreCase = true) || str.contains("unauthorized", ignoreCase = true) ->
                "Invalid API Key (401). Please verify your token."

            str.contains("403", ignoreCase = true) || str.contains("forbidden", ignoreCase = true) ->
                "Access Denied (403). Your key does not have permission for this endpoint."

            str.contains("429", ignoreCase = true) || str.contains("rate limit", ignoreCase = true) -> {
                val minText = resetMinutes?.let { " — resets in $it min" } ?: ""
                "Rate Limit Reached (429)$minText. Please wait before retrying."
            }

            str.contains("timeout", ignoreCase = true) || str.contains("timed out", ignoreCase = true) ->
                "Connection Timed Out. Server is not responding."

            str.contains("unknownhost", ignoreCase = true) || str.contains("unable to resolve", ignoreCase = true) ||
            str.contains("connectexception", ignoreCase = true) || str.contains("failed to connect", ignoreCase = true) ->
                "Network Error. Unable to reach host. Check your internet connection or URL."

            str.contains("cert", ignoreCase = true) || str.contains("ssl", ignoreCase = true) ->
                "SSL / TLS Certificate validation failed."

            else -> str.removePrefix("java.lang.Exception: ")
        }
    }

    fun classifyModelCapabilities(
        modelId: String,
        supportedParams: List<String>? = null,
        isVision: Boolean = false,
        isFree: Boolean = false,
        pricing: String? = null,
        contextSize: Int? = null
    ): ModelCapabilityInfo {
        val lowerId = modelId.lowercase()

        val toolLevel = when {
            UNRELIABLE_TOOL_MODELS.any { lowerId.contains(it) } -> ToolSupportLevel.UNRELIABLE
            supportedParams != null && supportedParams.contains("tools") -> ToolSupportLevel.SUPPORTED
            supportedParams != null && !supportedParams.contains("tools") -> ToolSupportLevel.UNSUPPORTED
            lowerId.contains("coder") || lowerId.contains("sonnet") || lowerId.contains("gpt-4") ||
            lowerId.contains("nemotron") || lowerId.contains("deepseek") || lowerId.contains("gemini") -> ToolSupportLevel.SUPPORTED
            lowerId.contains(":free") -> ToolSupportLevel.SUPPORTED
            else -> ToolSupportLevel.UNKNOWN
        }

        val hasReasoning = supportedParams?.contains("reasoning") == true ||
            lowerId.contains("reason") || lowerId.contains("r1") || lowerId.contains("thinking")

        val priceLabel = if (isFree || lowerId.contains(":free") || lowerId.endsWith("/free")) {
            "Free"
        } else pricing

        val ctxLabel = contextSize?.let {
            when {
                it >= 1_000_000 -> "${it / 1_000_000}M ctx"
                it >= 1_000 -> "${it / 1_024}K ctx"
                else -> "$it ctx"
            }
        }

        return ModelCapabilityInfo(
            toolSupport = toolLevel,
            hasVision = isVision || lowerId.contains("-vl") || lowerId.contains("vision"),
            hasReasoning = hasReasoning,
            pricingLabel = priceLabel,
            contextLabel = ctxLabel
        )
    }
}
