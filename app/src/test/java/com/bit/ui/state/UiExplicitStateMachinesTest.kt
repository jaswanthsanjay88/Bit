package com.bit.ui.state

import com.bit.mcp.McpCommonOptions
import com.bit.mcp.McpServerConfig
import com.bit.mcp.name
import com.bit.models.Skill
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class UiExplicitStateMachinesTest {

    // ────────────────────────────────────────────────────────────────────────
    // 1. ActiveSkillSheet State Tests (SkillsScreen)
    // ────────────────────────────────────────────────────────────────────────

    @Test
    fun testActiveSkillSheetTransitions() {
        val none: ActiveSkillSheet = ActiveSkillSheet.None
        assertTrue(none is ActiveSkillSheet.None)

        val skill = Skill(id = "skill-1", name = "Test Skill", description = "Test", instructions = "echo 1")
        val detail: ActiveSkillSheet = ActiveSkillSheet.Detail(skill)
        assertTrue(detail is ActiveSkillSheet.Detail)
        assertEquals("Test Skill", (detail as ActiveSkillSheet.Detail).skill.name)

        val edit: ActiveSkillSheet = ActiveSkillSheet.Edit(skill)
        assertTrue(edit is ActiveSkillSheet.Edit)
        assertEquals("skill-1", (edit as ActiveSkillSheet.Edit).skill.id)

        val create: ActiveSkillSheet = ActiveSkillSheet.Create
        assertTrue(create is ActiveSkillSheet.Create)

        val importUrl: ActiveSkillSheet = ActiveSkillSheet.ImportUrl
        assertTrue(importUrl is ActiveSkillSheet.ImportUrl)
    }

    // ────────────────────────────────────────────────────────────────────────
    // 2. ActiveMcpDialog State Tests (McpServersScreen)
    // ────────────────────────────────────────────────────────────────────────

    @Test
    fun testActiveMcpDialogTransitions() {
        val none: ActiveMcpDialog = ActiveMcpDialog.None
        assertTrue(none is ActiveMcpDialog.None)

        val add: ActiveMcpDialog = ActiveMcpDialog.AddServer
        assertTrue(add is ActiveMcpDialog.AddServer)

        val server = McpServerConfig.StreamableHTTPServer(
            id = "mcp-test",
            commonOptions = McpCommonOptions(name = "Test Server"),
            url = "http://localhost:8000"
        )
        val edit: ActiveMcpDialog = ActiveMcpDialog.EditServer(server)
        assertTrue(edit is ActiveMcpDialog.EditServer)
        assertEquals("Test Server", (edit as ActiveMcpDialog.EditServer).server.name)

        val bulk: ActiveMcpDialog = ActiveMcpDialog.BulkImport
        assertTrue(bulk is ActiveMcpDialog.BulkImport)
    }

    // ────────────────────────────────────────────────────────────────────────
    // 3. WebPreviewSourceState Tests (WebPreviewSheet)
    // ────────────────────────────────────────────────────────────────────────

    @Test
    fun testWebPreviewSourceStateTransitions() {
        val scanning: WebPreviewSourceState = WebPreviewSourceState.Scanning
        assertTrue(scanning is WebPreviewSourceState.Scanning)

        val ready: WebPreviewSourceState = WebPreviewSourceState.Ready(
            activePorts = listOf(3000, 8080),
            workspaceHtmlFiles = listOf(File("index.html"))
        )
        assertTrue(ready is WebPreviewSourceState.Ready)
        val readyState = ready as WebPreviewSourceState.Ready
        assertEquals(2, readyState.activePorts.size)
        assertEquals(3000, readyState.activePorts[0])
        assertEquals("index.html", readyState.workspaceHtmlFiles[0].name)
    }
}
