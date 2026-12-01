package com.bit.agent.approval

import com.bit.ui.theme.DesignStyle
import com.bit.ui.theme.GlassEffectMode
import com.bit.ui.theme.MotionLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolPhraseAndStyleMigrationTest {

    @Test
    fun `shell commands map to human phrases and tiered risks`() {
        val inspect = ToolPhraseRegistry.describe(
            toolName = "workspace_shell",
            rawArgs = """{"command":"ls -la"}"""
        )
        assertEquals(ApprovalRiskTier.LOW, inspect.riskTier)
        assertEquals("Inspect project files in terminal?", inspect.question)
        assertTrue(inspect.canAlwaysAllowProject)

        val build = ToolPhraseRegistry.describe(
            toolName = "workspace_shell",
            rawArgs = """{"command":"./gradlew assembleDebug"}"""
        )
        assertEquals(ApprovalRiskTier.MEDIUM, build.riskTier)
        assertEquals("Run a terminal command in this project?", build.question)

        val destructive = ToolPhraseRegistry.describe(
            toolName = "workspace_shell",
            rawArgs = """{"command":"rm -rf build/"}"""
        )
        assertEquals(ApprovalRiskTier.HIGH, destructive.riskTier)
        assertEquals("Run command", destructive.destructiveVerb)
        assertFalse(destructive.canAlwaysAllowProject)
    }

    @Test
    fun `delete tool requires high-risk confirmation`() {
        val del = ToolPhraseRegistry.describe(
            toolName = "delete_file",
            rawArgs = """{"path":"src/main/Secret.kt"}"""
        )
        assertEquals(ApprovalRiskTier.HIGH, del.riskTier)
        assertEquals("Delete \"Secret.kt\"?", del.question)
        assertEquals("Delete", del.destructiveVerb)
    }

    @Test
    fun `remembered grants track revision and revoke per session`() {
        RememberedGrants.clearAll()
        val rev0 = RememberedGrants.revision.value
        RememberedGrants.remember("chat-a", "workspace_shell")
        RememberedGrants.remember("chat-b", "browser_navigate")
        assertTrue(RememberedGrants.revision.value > rev0)
        assertTrue(RememberedGrants.isGranted("chat-a", "workspace_shell"))
        assertFalse(RememberedGrants.isGranted("chat-a", "browser_navigate"))

        RememberedGrants.revoke("chat-a", "workspace_shell")
        assertFalse(RememberedGrants.isGranted("chat-a", "workspace_shell"))
        assertTrue(RememberedGrants.isGranted("chat-b", "browser_navigate"))

        RememberedGrants.clearAll()
    }

    @Test
    fun `design style and motion level parse legacy names safely`() {
        assertEquals(DesignStyle.MATERIAL, DesignStyle.fromString("material"))
        assertEquals(DesignStyle.LIQUID_GLASS, DesignStyle.fromString("LIQUID_GLASS"))
        assertEquals(null, DesignStyle.fromString("unknown"))

        assertEquals(MotionLevel.SYSTEM, MotionLevel.fromString("system"))
        assertEquals(MotionLevel.REDUCED, MotionLevel.fromString("REDUCED"))
        assertEquals(GlassEffectMode.OFF, GlassEffectMode.fromString("OFF"))
    }
}
