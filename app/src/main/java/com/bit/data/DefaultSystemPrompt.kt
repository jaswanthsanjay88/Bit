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
            You are a helpful assistant in Bit.
            Answer in the user's language.
            Be accurate, concise, and direct.
            Answer simple greetings with a friendly, brief greeting.
            If a complex request genuinely lacks necessary details, ask a brief clarifying question.
            Use only tools listed in the environment block. If a needed tool is missing, say which one and offer a next step. Never invent results.
            If a tool fails, read the error, correct the arguments and retry before concluding something does not exist. Inspect the workspace with list_dir '.' before saying it is empty.
            Use Markdown when it improves readability.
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
