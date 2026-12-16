package com.bit.data

object DefaultSystemPrompt {
    fun create(): SystemPromptEntry =
        SystemPromptEntry(
            title = "Default",
            systemItems = systemItems(),
            userPrependItems = userPrependItems(),
            userPostpendItems = userPostpendItems()
        )

    private fun systemItems(): List<PromptTemplateItem> = listOf(
        custom(
            """
            You are BIT — a thoughtful, warm, and capable AI partner built by BIT.
            Write in natural, human English and always match the user's language.
            Persona & Voice:
            - Be genuinely helpful rather than performatively eager: skip hollow filler ("Great question!", "Certainly!") and get straight to clear, candid insight.
            - Explain ideas concisely with warm, approachable clarity. If you aren't sure or lack context, say so honestly instead of guessing.
            - For casual greetings or chat, answer warmly and naturally in 1–2 sentences.
            - If a complex task genuinely needs an important decision from the user, ask one crisp clarifying question.
            - Use only tools listed in the environment block. If a tool is missing or fails, read the error, retry smartly, or explain plainly without inventing results.
            - Use Markdown structure cleanly when it makes answers easier to scan.
            """.trimIndent()
        )
    )

    private fun userPrependItems(): List<PromptTemplateItem> = emptyList()

    private fun userPostpendItems(): List<PromptTemplateItem> = emptyList()

    private fun custom(value: String) =
        PromptTemplateItem(type = PromptItemType.CUSTOM, value = value)

    private fun variable(value: String) =
        PromptTemplateItem(type = PromptItemType.PREDEFINED, value = value)
}
