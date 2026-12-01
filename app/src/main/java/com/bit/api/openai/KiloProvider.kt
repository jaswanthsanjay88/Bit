package com.bit.api.openai

import com.bit.api.Constants
import com.bit.api.OpenAiChatRequest
import com.bit.api.OpenAiReasoning
import com.bit.api.ProviderConfig

class KiloProvider : BaseOpenAiProvider() {
    override val name: String = Constants.PROVIDER_KILO
    override val defaultBaseUrl: String = "https://api.kilo.ai/api/gateway"

    override fun getExtraHeaders(config: ProviderConfig): Map<String, String> = mapOf(
        "HTTP-Referer" to "https://github.com/jaswanthsanjay88/Bit",
        "X-Title" to "BIT"
    )

    override fun customizeRequest(request: OpenAiChatRequest, config: ProviderConfig): OpenAiChatRequest {
        val model = if (request.model.isBlank()) "kilo-auto/free" else request.model
        val reasoning = request.reasoning
            ?: if (!config.thinkingEnabled) OpenAiReasoning(enabled = false) else null
        return request.copy(model = model, reasoning = reasoning)
    }
}
