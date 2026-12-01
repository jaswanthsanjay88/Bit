package com.bit.api

/**
 * Output budget and thinking budget for a model family.
 * Reasoning caps keep a model from spending the entire completion budget
 * inside its hidden reasoning before it emits visible content.
 */
data class ModelCapabilityProfile(
    val maxOutputTokens: Int,
    val reasoningCapTokens: Int
)

object ModelCapabilityProfiles {
    private data class Rule(val family: Regex, val profile: ModelCapabilityProfile)

    private val DEFAULT = ModelCapabilityProfile(maxOutputTokens = 8192, reasoningCapTokens = 4096)

    private val rules = listOf(
        Rule(Regex("gpt-5|o[134](-|$)"), ModelCapabilityProfile(maxOutputTokens = 32768, reasoningCapTokens = 16384)),
        Rule(Regex("gpt-4\\.1|gpt-4o"), ModelCapabilityProfile(maxOutputTokens = 16384, reasoningCapTokens = 8192)),
        Rule(Regex("claude|sonnet|opus|haiku"), ModelCapabilityProfile(maxOutputTokens = 8192, reasoningCapTokens = 8192)),
        Rule(Regex("gemini"), ModelCapabilityProfile(maxOutputTokens = 8192, reasoningCapTokens = 8192)),
        Rule(Regex("deepseek|qwen|kimi|glm|mistral|llama|ernie|lfm"), ModelCapabilityProfile(maxOutputTokens = 8192, reasoningCapTokens = 4096)),
        Rule(Regex("free"), ModelCapabilityProfile(maxOutputTokens = 8192, reasoningCapTokens = 4096))
    )

    fun forModel(modelId: String?): ModelCapabilityProfile {
        val id = modelId.orEmpty()
        if (id.isBlank()) return DEFAULT
        return rules.firstOrNull { it.family.containsMatchIn(id) }?.profile ?: DEFAULT
    }
}
