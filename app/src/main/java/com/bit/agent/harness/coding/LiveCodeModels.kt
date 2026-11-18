package com.bit.agent.harness.coding

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

enum class CodeDraftStage(val label: String) {
    GENERATING("Generating draft"),
    READY("Draft ready"),
    WRITING("Writing"),
    SAVED("Saved"),
    FAILED("Failed")
}

@Immutable
@Serializable
data class LiveCodeLine(
    val sign: Char, // '+', '-', ' '
    val text: String
)

@Immutable
@Serializable
data class LiveCodeFile(
    val path: String,
    val added: Int,
    val removed: Int,
    val lines: List<LiveCodeLine>
) {
    val extension: String
        get() = path.substringAfterLast('.', "").uppercase().take(4)
            .ifBlank { "FILE" }

    val fileName: String
        get() = path.substringAfterLast('/')

    val directory: String
        get() = path.substringBeforeLast('/', "")
}

@Immutable
@Serializable
data class LiveCodeDraft(
    val id: String,
    val tool: String,
    val files: List<LiveCodeFile>,
    val estimatedTokens: Int,
    val stage: CodeDraftStage = CodeDraftStage.GENERATING,
    val limited: Boolean = false,
    val responseOutputTokens: Int? = null,
    val comparisonAvailable: Boolean = true,
    val workspaceName: String? = null,
    val failureReason: String? = null
)
