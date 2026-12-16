package com.bit.agent.approval

/**
 * Operating permission modes for the agent harness.
 */
enum class ApprovalMode(
    val title: String,
    val shortLabel: String,
    val description: String
) {
    REQUEST_REVIEW(
        title = "Request Review",
        shortLabel = "Review",
        description = "Ask before editing files, running commands, or touching sensitive actions."
    ),
    DEFAULT(
        title = "Ask on Edits & Commands",
        shortLabel = "Balanced",
        description = "Read files freely; ask first before editing files or running shell commands."
    ),
    AUTO(
        title = "Auto",
        shortLabel = "Auto",
        description = "Handle routine steps automatically and ask only before risky changes or installs."
    ),
    TURBO(
        title = "Turbo",
        shortLabel = "Turbo",
        description = "Run commands and edits right away without asking. Requires fingerprint to enable."
    );

    companion object {
        fun fromString(value: String?): ApprovalMode = when (value?.uppercase()) {
            "REQUEST_REVIEW" -> REQUEST_REVIEW
            "AUTO" -> AUTO
            "TURBO" -> TURBO
            else -> DEFAULT
        }

        /**
         * Preserves the selected permission mode (including fingerprint-verified TURBO) across restarts.
         */
        fun resetTurboOnRestart(mode: ApprovalMode): ApprovalMode = mode
    }
}
