package com.bit.agent.loop

import com.bit.agent.harness.engine.CapabilityIntentRouter
import com.bit.agent.harness.event.AgentEvent
import com.bit.agent.harness.event.TurnSegment
import com.bit.agent.harness.event.TurnUi
import com.bit.agent.harness.model.ToolObservation
import com.bit.agent.harness.prompt.PromptPipeline
import com.bit.agent.harness.tools.AgentTool
import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AmbiguityAndEmptyContextTest {

    private fun isAmbiguousPrompt(prompt: String): Boolean {
        val clean = prompt.trim()
            .trimEnd('.', ',', '!', '?', ';', ':', '-', '—')
            .trim()
            .lowercase()
            .replace(Regex("""\s+"""), " ")
        val exactPhrases = setOf(
            "continue",
            "continue to do the work",
            "continue the work",
            "continue working",
            "continue the task",
            "continue task",
            "continue please",
            "fix it",
            "fix this",
            "fix that",
            "resume",
            "resume work",
            "resume the work",
            "resume task",
            "resume the task",
            "go on",
            "proceed",
            "carry on",
            "keep going"
        )
        if (clean in exactPhrases) return true
        if (clean.startsWith("continue to do the work") || clean.startsWith("continue the work") || clean.startsWith("continue working")) return true
        if (Regex("""^fix\s+(it|this|that)$""").matches(clean)) return true
        return false
    }

    private fun makeMockTool(name: String): AgentTool {
        return object : AgentTool {
            override val definition = ToolDefinition(
                function = ToolFunction(
                    name = name,
                    description = "Tool $name",
                    parameters = ToolParameters(properties = emptyMap())
                )
            )
            override suspend fun execute(argumentsJson: String): ToolObservation {
                return ToolObservation.success("mock result for $name")
            }
        }
    }

    @Test
    fun testAmbiguousContinuationPromptsRecognized() {
        val ambiguous = listOf(
            "continue",
            "continue.",
            "continue,",
            "continue to do the work",
            "continue to do the work,",
            "continue to do the work.",
            "continue the work",
            "continue working",
            "continue the task",
            "fix it",
            "fix it.",
            "fix this",
            "resume",
            "resume work",
            "go on",
            "proceed",
            "keep going"
        )
        for (p in ambiguous) {
            assertTrue("Expected '$p' to be recognized as ambiguous continuation prompt", isAmbiguousPrompt(p))
        }
    }

    @Test
    fun testConcreteActionPromptsNotFlaggedAsAmbiguous() {
        val concrete = listOf(
            "continue building the job search project with react and express",
            "fix the null pointer exception in LoginActivity.kt line 42",
            "search the web for latest android release notes",
            "create a new file called app.py with a flask server",
            "what is the weather in Tokyo today?",
            "explain the difference between val and var in Kotlin"
        )
        for (p in concrete) {
            assertFalse("Expected '$p' NOT to be flagged as ambiguous continuation", isAmbiguousPrompt(p))
        }
    }

    @Test
    fun testNoProjectDisablesWorkspaceAndFilesystemTools() {
        val allTools = listOf(
            makeMockTool("workspace_list_files"),
            makeMockTool("workspace_read_file"),
            makeMockTool("workspace_write_file"),
            makeMockTool("workspace_shell"),
            makeMockTool("list_files"),
            makeMockTool("read_file"),
            makeMockTool("write_file"),
            makeMockTool("edit_file"),
            makeMockTool("create_file"),
            makeMockTool("patch_file"),
            makeMockTool("shell"),
            makeMockTool("exec_command"),
            makeMockTool("git_status"),
            makeMockTool("read_document"),
            makeMockTool("read_semantic_document"),
            makeMockTool("list_memory_files"),
            makeMockTool("web_search"),
            makeMockTool("web_fetch"),
            makeMockTool("get_time"),
            makeMockTool("ask_user")
        )

        val filteredWithNoProject = CapabilityIntentRouter.filterTools(
            tools = allTools,
            category = CapabilityIntentRouter.ToolCategory.ALL,
            isOpenProject = false
        )

        val remainingNames = filteredWithNoProject.map { it.function.name }

        // Workspace and filesystem tools MUST be absent
        assertFalse(remainingNames.contains("workspace_list_files"))
        assertFalse(remainingNames.contains("workspace_read_file"))
        assertFalse(remainingNames.contains("workspace_write_file"))
        assertFalse(remainingNames.contains("workspace_shell"))
        assertFalse(remainingNames.contains("list_files"))
        assertFalse(remainingNames.contains("read_file"))
        assertFalse(remainingNames.contains("write_file"))
        assertFalse(remainingNames.contains("edit_file"))
        assertFalse(remainingNames.contains("create_file"))
        assertFalse(remainingNames.contains("patch_file"))
        assertFalse(remainingNames.contains("shell"))
        assertFalse(remainingNames.contains("exec_command"))
        assertFalse(remainingNames.contains("git_status"))
        assertFalse(remainingNames.contains("read_document"))
        assertFalse(remainingNames.contains("read_semantic_document"))

        // Non-workspace & Round 3 P0-1 always-exposed core tools MUST be preserved
        assertTrue(remainingNames.contains("web_search"))
        assertTrue(remainingNames.contains("web_fetch"))
        assertTrue(remainingNames.contains("get_time"))
        assertTrue(remainingNames.contains("ask_user"))
        assertTrue(remainingNames.contains("list_memory_files"))
    }

    @Test
    fun testOpenProjectPreservesAllRequestedTools() {
        val allTools = listOf(
            makeMockTool("workspace_list_files"),
            makeMockTool("read_file"),
            makeMockTool("web_search")
        )

        val filteredWithProject = CapabilityIntentRouter.filterTools(
            tools = allTools,
            category = CapabilityIntentRouter.ToolCategory.ALL,
            isOpenProject = true
        )

        val names = filteredWithProject.map { it.function.name }
        assertTrue(names.contains("workspace_list_files"))
        assertTrue(names.contains("read_file"))
        assertTrue(names.contains("web_search"))
    }

    @Test
    fun testSystemPromptExplicitlyWarnsWhenNoWorkspaceAttached() {
        val sysPrompt = PromptPipeline.assembleSystemPrompt(projectDir = null)
        assertTrue(
            "System prompt must explicitly state that no workspace is attached",
            sysPrompt.contains("No workspace is attached to this session")
        )
        assertTrue(
            "System prompt must explicitly state that filesystem/workspace tools are disabled",
            sysPrompt.contains("Workspace and filesystem tools are disabled")
        )

        val envBlock = PromptPipeline.buildEnvironmentBlock(
            projectDir = null,
            approvalMode = "DEFAULT",
            modelName = "TestModel",
            networkState = "CONNECTED",
            availableToolNames = listOf("web_search", "ask_user")
        )
        assertTrue(
            "Environment block must display Project: None (No workspace attached)",
            envBlock.contains("Project: None (No workspace attached)")
        )
    }

    @Test
    fun testTurnCommentaryDeduplicationAcrossSegments() {
        var turnUi = TurnUi(id = "turn_1")

        // First round: model emits introductory reasoning/commentary
        turnUi = turnUi.reduce(AgentEvent.AnswerDelta("I will inspect the available files to understand the project structure."))
        assertEquals(1, turnUi.segments.size)
        val firstCommentary = turnUi.segments[0] as TurnSegment.Commentary
        assertEquals("I will inspect the available files to understand the project structure.", firstCommentary.text)

        // Model calls a tool
        turnUi = turnUi.reduce(AgentEvent.ToolCommitted("t1", "web_search", mapOf("query" to "test"), "{\"query\":\"test\"}"))
        turnUi = turnUi.reduce(AgentEvent.ToolFinished("t1", true, "Found 1 result"))
        assertEquals(2, turnUi.segments.size)

        // Second round: model repeats the identical opening sentence before synthesizing
        turnUi = turnUi.reduce(AgentEvent.AnswerDelta("I will inspect the available files to understand the project structure. Here are the search findings: the library is available."))

        // The third segment (commentary after tool) must have suppressed the duplicate first sentence!
        assertEquals(3, turnUi.segments.size)
        val secondCommentary = turnUi.segments[2] as TurnSegment.Commentary
        assertFalse(
            "Second commentary segment must NOT repeat the first commentary intro sentence",
            secondCommentary.text.startsWith("I will inspect the available files")
        )
        assertTrue(
            "Second commentary segment must contain the new content",
            secondCommentary.text.contains("Here are the search findings: the library is available.")
        )
    }
}
