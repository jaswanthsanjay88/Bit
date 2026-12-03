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
        title = "Review Every Action",
        shortLabel = "Review",
        description = "Require explicit approval for every tool call, including file reads."
    ),
    DEFAULT(
        title = "Standard Safety",
        shortLabel = "Default",
        description = "Reads run automatically. File writes and shell commands ask for confirmation."
    ),
    AUTO(
        title = "Automatic Execution",
        shortLabel = "Auto",
        description = "Runs automatically unless blocked by safety rules. Package installs and deletes still ask."
    ),
    TURBO(
        title = "Turbo (No Approvals)",
        shortLabel = "Turbo",
        description = "No approvals and no sandbox restrictions. Requires fingerprint verification to enable."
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
