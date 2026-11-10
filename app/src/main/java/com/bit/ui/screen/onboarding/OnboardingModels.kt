package com.bit.ui.screen.onboarding

data class OnboardingProvider(
    val id: String,
    val name: String,
    val defaultBaseUrl: String,
    val defaultModels: List<String>,
    val defaultModel: String,
    val keyHint: String,
    val keyUrl: String
)

object OnboardingProviders {
    val LIST = listOf(
        OnboardingProvider(
            id = "google",
            name = "Google (Gemini)",
            defaultBaseUrl = "https://generativelanguage.googleapis.com",
            defaultModels = listOf("gemini-2.5-flash", "gemini-2.5-pro", "gemini-2.0-flash"),
            defaultModel = "gemini-2.5-flash",
            keyHint = "AIzaSy...",
            keyUrl = "https://aistudio.google.com/app/apikey"
        ),
        OnboardingProvider(
            id = "openai",
            name = "OpenAI (ChatGPT)",
            defaultBaseUrl = "https://api.openai.com/v1",
            defaultModels = listOf("gpt-4o", "gpt-4o-mini", "o3-mini"),
            defaultModel = "gpt-4o",
            keyHint = "sk-proj-...",
            keyUrl = "https://platform.openai.com/api-keys"
        ),
        OnboardingProvider(
            id = "anthropic",
            name = "Anthropic (Claude)",
            defaultBaseUrl = "https://api.anthropic.com/v1",
            defaultModels = listOf("claude-3-5-sonnet-20241022", "claude-3-5-haiku-20241022"),
            defaultModel = "claude-3-5-sonnet-20241022",
            keyHint = "sk-ant-...",
            keyUrl = "https://console.anthropic.com/settings/keys"
        ),
        OnboardingProvider(
            id = "deepseek",
            name = "DeepSeek",
            defaultBaseUrl = "https://api.deepseek.com/v1",
            defaultModels = listOf("deepseek-chat", "deepseek-reasoner"),
            defaultModel = "deepseek-chat",
            keyHint = "sk-...",
            keyUrl = "https://platform.deepseek.com/api_keys"
        ),
        OnboardingProvider(
            id = "groq",
            name = "Groq",
            defaultBaseUrl = "https://api.groq.com/openai/v1",
            defaultModels = listOf("llama-3.3-70b-versatile", "llama-3.1-8b-instant"),
            defaultModel = "llama-3.3-70b-versatile",
            keyHint = "gsk_...",
            keyUrl = "https://console.groq.com/keys"
        ),
        OnboardingProvider(
            id = "ollama",
            name = "Ollama / Local Server",
            defaultBaseUrl = "http://10.0.2.2:11434/v1",
            defaultModels = listOf("llama3.2", "qwen2.5:7b", "mistral"),
            defaultModel = "llama3.2",
            keyHint = "Optional (e.g. ollama)",
            keyUrl = "https://ollama.com"
        )
    )
}
