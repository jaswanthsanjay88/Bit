package com.bit.chat.title

/**
 * Robust conversation title generator and validator.
 * Enforces 3 to 6 word concise titles, eliminates prompt echoes/hallucinations,
 * and handles fallback extraction for non-greetings.
 */
object ChatTitleGenerator {

    const val SYSTEM_PROMPT =
        "You are a concise conversation title generator. Output only a 3 to 6 word title naming the task or topic. Never output explanations, quotes, prefixes, or conversational filler."

    const val TITLE_INSTRUCTION_PREFIX =
        "Write a title for this conversation: 3 to 6 words, specific, names the task or topic, same language as the user. No quotes, no trailing period, no words like 'Conversation' or 'Chat' or 'Help'. Examples: 'Fix Android build errors', 'Kotlin todo app setup', 'Compare OpenRouter free models'."

    private val BANNED_SINGLE_WORDS = setOf(
        "conversation",
        "chat",
        "help",
        "untitled",
        "generating",
        "assistant",
        "title",
        "greeting",
        "greetings",
        "new"
    )

    private val BANNED_PHRASES = setOf(
        "new chat",
        "new conversation",
        "untitled conversation",
        "untitled chat",
        "casual greeting",
        "generating title",
        "help with code",
        "chat session"
    )

    private val PROMPT_EXAMPLES = setOf(
        "fix android build errors",
        "kotlin todo app setup",
        "compare openrouter free models",
        "write a title for this conversation",
        "write a title"
    )

    private val GREETING_REGEX = Regex(
        "^(hi|hello|hey|hiya|howdy|good\\s+(morning|afternoon|evening)|yo|greetings|sup|what'?s\\s+up|thank\\s+you|thanks)(\\s+(there|everyone|all|friend|bit))?[!.,?\\s]*$",
        RegexOption.IGNORE_CASE
    )

    private val SYSTEM_OR_RESUME_PREFIXES = listOf(
        "resume the interrupted task",
        "resumed after connection lost",
        "resumed task",
        "continue exactly where",
        "internal-continuation-"
    )

    fun isSystemOrResumePrompt(text: String): Boolean {
        val trimmed = text.trim().lowercase()
        if (trimmed.isBlank()) return false
        return SYSTEM_OR_RESUME_PREFIXES.any { trimmed.startsWith(it) }
    }

    fun isGreeting(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.length < 2) return true
        return GREETING_REGEX.matches(trimmed)
    }

    fun buildUserPrompt(userFirstMessage: String, outcomeGist: String?): String {
        val cleanedUser = userFirstMessage.trim().take(300)
        val cleanedGist = outcomeGist?.trim()?.take(300).orEmpty()
        val contextPart = if (cleanedGist.isNotBlank()) {
            "User: $cleanedUser\nOutcome: $cleanedGist"
        } else {
            "User: $cleanedUser"
        }
        return "$TITLE_INSTRUCTION_PREFIX\n\n$contextPart"
    }

    fun cleanAndValidateTitle(rawOutput: String): String? {
        var text = rawOutput
            // Remove reasoning tags <think>...</think>
            .replace(Regex("<think>[\\s\\S]*?(?:</think>|$)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("^[\\s\\S]*?</think>", RegexOption.IGNORE_CASE), "")
            .trim()
            // Strip markdown formatting (*, _, `, #)
            .replace(Regex("[*`#_~]"), "")
            // Strip quotes first so prefixes can be cleanly detected
            .replace(Regex("[\"\'“”«»]"), "")
            .trim()
            // Strip prefixes like "Title:", "Topic:", "Subject:"
            .replace(Regex("^(title|topic|subject|task)\\s*:\\s*", RegexOption.IGNORE_CASE), "")
            .replace("\n", " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        while (text.endsWith(".") || text.endsWith(",") || text.endsWith(":")) {
            text = text.dropLast(1).trim()
        }

        if (text.isBlank()) return null
        if (isSystemOrResumePrompt(text)) return null

        val lower = text.lowercase()

        // Check if output is a banned generic phrase
        if (BANNED_PHRASES.any { lower == it || lower.startsWith(it) }) return null

        // Check if output echoed prompt examples or contains banned instruction echoes
        if (PROMPT_EXAMPLES.any { lower == it }) return null
        if (lower.startsWith("write a title") || lower.contains("title for this conversation")) return null

        // Split into words
        val words = text.split(" ").filter { it.isNotBlank() }
        if (words.isEmpty()) return null

        // Check if title consists purely of banned words
        val nonBannedCount = words.count { it.lowercase() !in BANNED_SINGLE_WORDS }
        if (nonBannedCount == 0) return null

        // Truncate to maximum 6 words
        val cappedWords = words.take(6)
        val result = cappedWords.joinToString(" ").trim()
        if (result.length < 3) return null
        return result
    }

    fun extractFallbackTitle(userMessage: String): String? {
        if (isGreeting(userMessage) || isSystemOrResumePrompt(userMessage)) return null
        val clean = userMessage.trim()
            .replace(Regex("[\"\'“”«»*`#_~]"), "")
            .replace(Regex("^(can\\s+you|could\\s+you|please|help\\s+me\\s+to)\\s+", RegexOption.IGNORE_CASE), "")
            .replace("\n", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        val words = clean.split(" ").filter { it.isNotBlank() }
        if (words.isEmpty()) return null
        val takeCount = words.size.coerceIn(3, 6).coerceAtMost(words.size)
        val candidate = words.take(takeCount).joinToString(" ").trim()
        return cleanAndValidateTitle(candidate) ?: if (words.isNotEmpty()) words.take(6).joinToString(" ") else null
    }
}
