package com.bit.ui.state

import com.bit.mcp.McpServerConfig
import com.bit.models.Skill
import java.io.File

/**
 * Explicit State Machines for Compose UI Screens and Modal Layers.
 *
 * Replaces scattered boolean flags (`showDialog`, `showSheet`, `isEditing`, `isScanning`)
 * with single-source-of-truth sealed hierarchies that make concurrent modal stacking
 * and invalid UI configurations impossible.
 */

// ============================================================================
// 1. Skills Screen Modal & Sheet State Machine
// ============================================================================

sealed interface ActiveSkillSheet {
    data object None : ActiveSkillSheet
    data class Detail(val skill: Skill) : ActiveSkillSheet
    data class Edit(val skill: Skill) : ActiveSkillSheet
    data object Create : ActiveSkillSheet
    data object ImportUrl : ActiveSkillSheet
}

// ============================================================================
// 2. MCP Servers Screen Modal & Dialog State Machine
// ============================================================================

sealed interface ActiveMcpDialog {
    data object None : ActiveMcpDialog
    data object AddServer : ActiveMcpDialog
    data class EditServer(val server: McpServerConfig) : ActiveMcpDialog
    data object BulkImport : ActiveMcpDialog
}

// ============================================================================
// 3. Web Preview Source Discovery State Machine
// ============================================================================

sealed interface WebPreviewSourceState {
    data object Scanning : WebPreviewSourceState
    data class Ready(
        val activePorts: List<Int>,
        val workspaceHtmlFiles: List<File>
    ) : WebPreviewSourceState
}
