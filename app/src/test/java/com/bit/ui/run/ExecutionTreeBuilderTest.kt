package com.bit.ui.run

import com.bit.agent.harness.engine.SubagentSessionBus
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExecutionTreeBuilderTest {

    @Test
    fun `groups consecutive actions into chronological phases and nests retries cleanly`() {
        val items = listOf<RunStreamItem>(
            RunStreamItem.Intent(id = "i1", text = "I will check the build setup."),
            RunStreamItem.Action(
                id = "r1",
                kind = ActionKind.FileRead,
                verb = "Read",
                target = "build.gradle.kts",
                status = ActionStatus.Done,
                detailCommandOrPath = "build.gradle.kts",
                rawToolName = "read_file",
                durationMs = 45L,
                startedAtMs = 1000L,
                endedAtMs = 1045L
            ),
            RunStreamItem.Action(
                id = "r2",
                kind = ActionKind.FileRead,
                verb = "Read",
                target = "settings.gradle.kts",
                status = ActionStatus.Done,
                detailCommandOrPath = "settings.gradle.kts",
                rawToolName = "read_file",
                durationMs = 35L,
                startedAtMs = 1050L,
                endedAtMs = 1085L
            ),
            RunStreamItem.Action(
                id = "s1",
                kind = ActionKind.Terminal,
                verb = "Ran",
                target = "./gradlew assembleDebug",
                status = ActionStatus.Failed,
                detailCommandOrPath = "./gradlew assembleDebug",
                detailOutput = "gradle not found",
                rawToolName = "workspace_shell",
                durationMs = 1200L,
                commandExitCode = 127,
                startedAtMs = 2000L,
                endedAtMs = 3200L
            ),
            RunStreamItem.Action(
                id = "s2",
                kind = ActionKind.Terminal,
                verb = "Ran",
                target = "./gradlew assembleDebug",
                status = ActionStatus.Done,
                detailCommandOrPath = "./gradlew assembleDebug",
                detailOutput = "BUILD SUCCESSFUL",
                rawToolName = "workspace_shell",
                durationMs = 4500L,
                commandExitCode = 0,
                startedAtMs = 3300L,
                endedAtMs = 7800L
            )
        )

        val tree = ExecutionTreeBuilder.build(
            runId = "run1",
            rawItems = items,
            durationSec = 556L,
            stepCount = 38,
            isLiveRun = false
        )

        assertEquals("9m 16s", ExecutionTreeBuilder.formatElapsed(556L))
        assertEquals(2, tree.nodes.size)
        val readingPhase = tree.nodes[0] as ExecutionTreeNode.PhaseNode
        assertEquals(ExecutionPhase.READING, readingPhase.phase)
        assertFalse(readingPhase.expandedByDefault)

        val runningPhase = tree.nodes[1] as ExecutionTreeNode.PhaseNode
        assertEquals(ExecutionPhase.RUNNING, runningPhase.phase)
        assertEquals(1, runningPhase.children.size)
        val failedNode = runningPhase.children[0] as ExecutionTreeNode.ActionNode
        assertEquals(127, failedNode.exitCode)
        assertEquals(1, failedNode.retries.size)
        assertTrue(failedNode.retries.first().verb.contains("Retry 1, succeeded"))
        assertEquals("1 command failed, then recovered", tree.failureHint)
        assertFalse(runningPhase.expandedByDefault)
    }

    @Test
    fun `collapses repeated identical command failures and auto-expands unresolved phase`() {
        val repeatedFails = (1..6).map { idx ->
            RunStreamItem.Action(
                id = "f$idx",
                kind = ActionKind.Terminal,
                verb = "Ran",
                target = "apk update",
                status = ActionStatus.Failed,
                detailCommandOrPath = "apk update",
                detailOutput = "exit 99",
                rawToolName = "workspace_shell",
                durationMs = 100L,
                commandExitCode = 99
            )
        }

        val liveTree = ExecutionTreeBuilder.build(
            runId = "run_fail",
            rawItems = repeatedFails,
            durationSec = 12L,
            stepCount = 6,
            isLiveRun = true
        )

        val phase = liveTree.nodes.single() as ExecutionTreeNode.PhaseNode
        assertTrue(phase.hasUnresolvedFailure)
        assertTrue(phase.expandedByDefault)
        val collapsed = phase.children.single() as ExecutionTreeNode.ActionNode
        assertTrue(collapsed.isCollapsedFailure)
        assertEquals("Command failed, 6 times", collapsed.verb)
        assertEquals(6, collapsed.repeatCount)
        assertTrue(collapsed.showRetryAction)
    }

    @Test
    fun `preserves sub-agent branches with shape, color, and nested steps`() {
        val sub = SubagentSessionBus.LiveSubagent(
            id = "sub_1",
            role = "Codebase Researcher",
            missionPrompt = "Inspect Settings",
            status = "COMPLETED",
            name = "Settings Scout",
            shapeId = "cloud",
            colorId = "emerald",
            startedAtMs = 1000L,
            endedAtMs = 4500L,
            activity = listOf(SubagentSessionBus.ActivityLine(1, "Read SettingsScreen.kt", 2000L))
        )
        val subItem = RunStreamItem.SubAgent(
            id = "sa_1",
            sessionId = "sub_1",
            title = "Settings Scout",
            status = SubagentRunStatus.Done,
            elapsedSec = 3L,
            role = "Codebase Researcher",
            shapeId = "cloud",
            colorId = "emerald"
        )

        val tree = ExecutionTreeBuilder.build(
            runId = "run_sub",
            rawItems = listOf(subItem),
            subagentSessions = listOf(sub),
            durationSec = 4L,
            stepCount = 2
        )

        val delPhase = tree.nodes.single() as ExecutionTreeNode.PhaseNode
        assertEquals(ExecutionPhase.DELEGATING, delPhase.phase)
        val branch = delPhase.children.single() as ExecutionTreeNode.SubagentBranchNode
        assertEquals("cloud", branch.shapeId)
        assertEquals("emerald", branch.colorId)
        assertEquals(1, branch.children.size)
        assertNotNull(branch.children.first())
    }

    @Test
    fun `does not fabricate stoppedCause when turn completed without stopping`() {
        val action = RunStreamItem.Action(
            id = "g1",
            kind = ActionKind.Search,
            verb = "Searched",
            target = "**/*.js",
            status = ActionStatus.Failed,
            detailOutput = "0 files matched '**/*.js'.",
            rawToolName = "glob"
        )

        val completedTree = ExecutionTreeBuilder.build(
            runId = "run_completed",
            rawItems = listOf(action),
            durationSec = 10L,
            stepCount = 7,
            isLiveRun = false
        )
        assertNull(completedTree.stoppedCause)

        val stoppedTree = ExecutionTreeBuilder.build(
            runId = "run_stopped",
            rawItems = listOf(
                action,
                RunStreamItem.Divider(
                    id = "div_stop",
                    kind = DividerKind.Stopped,
                    label = "Stopped",
                    count = 1
                )
            ),
            durationSec = 10L,
            stepCount = 7,
            isLiveRun = false
        )
        assertEquals("Stopped at step 7: 0 files matched '**/*.js'.", stoppedTree.stoppedCause)
    }
}
