package com.bit.api.openai

import com.bit.api.Constants
import com.bit.api.OpenAiChatRequest
import com.bit.api.ProviderConfig

class PollinationsProvider : BaseOpenAiProvider() {
    override val name: String = Constants.PROVIDER_POLLINATIONS
    override val defaultBaseUrl: String = "https://text.pollinations.ai/openai"

    override fun customizeRequest(request: OpenAiChatRequest, config: ProviderConfig): OpenAiChatRequest {
        val model = if (request.model.isBlank()) "openai-fast" else request.model
        return request.copy(model = model)
    }
}
