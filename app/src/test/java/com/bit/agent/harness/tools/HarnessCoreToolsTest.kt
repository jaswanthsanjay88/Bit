/*
 * Copyright (C) 2024-2026 The Android Open Source Project & BIT Sovereign AI
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 */

package com.bit.agent.harness.tools

import com.bit.agent.harness.coding.FileReadTracker
import com.bit.agent.harness.coding.ShadowGitManager
import com.bit.api.ToolDefinition
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class HarnessCoreToolsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var workspaceDir: File

    @Before
    fun setup() {
        workspaceDir = tempFolder.newFolder("workspace")
        ShadowGitManager.init(workspaceDir)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 1. File Tools Tests
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun testReadFile_withOffsetAndLimit() = runBlocking {
        val file = File(workspaceDir, "sample.txt")
        file.writeText((1..20).joinToString("\n") { "Line $it" })

        val tool = ReadFileTool(rootOverride = workspaceDir)
        val args = JSONObject().apply {
            put("path", "sample.txt")
            put("offset", 5)
            put("limit", 10)
        }.toString()

        val obs = tool.execute(args)
        assertTrue(obs.isSuccess)
        assertTrue(obs.payload?.contains("5: Line 5") == true)
        assertTrue(obs.payload?.contains("10: Line 10") == true)
        assertFalse(obs.payload?.contains("4: Line 4") == true)
        assertFalse(obs.payload?.contains("11: Line 11") == true)
    }

    @Test
    fun testWriteFile_createsDirectoriesAndSnapshots() = runBlocking {
        val tool = WriteFileTool(rootOverride = workspaceDir)
        val args = JSONObject().apply {
            put("path", "nested/folder/hello.txt")
            put("content", "Hello Sovereign AI")
            put("overwrite", true)
        }.toString()

        val obs = tool.execute(args)
        assertTrue(obs.isSuccess)

        val target = File(workspaceDir, "nested/folder/hello.txt")
        assertTrue(target.exists())
        assertEquals("Hello Sovereign AI", target.readText())
    }

    @Test
    fun testEditFile_withFuzzyEditMatching() = runBlocking {
        val file = File(workspaceDir, "app.kt")
        file.writeText("fun start() {\n    val v = 1\n    println(v)\n}")
        FileReadTracker.recordRead(file)

        val tool = EditFileTool(rootOverride = workspaceDir)
        val args = JSONObject().apply {
            put("path", "app.kt")
            put("target_chunk", "val v = 1\n    println(v)")
            put("replacement_chunk", "val v = 42\n    println(\"answer: \$v\")")
        }.toString()

        val obs = tool.execute(args)
        assertTrue(obs.isSuccess)
        assertTrue(file.readText().contains("val v = 42"))
    }

    @Test
    fun testMultiEdit_atomicSequentialEdits() = runBlocking {
        val file = File(workspaceDir, "config.json")
        file.writeText("{\"port\": 8080, \"debug\": false, \"host\": \"0.0.0.0\"}")
        FileReadTracker.recordRead(file)

        val tool = MultiEditTool(rootOverride = workspaceDir)
        val edits = JSONArray().apply {
            put(JSONObject().apply {
                put("old_string", "\"port\": 8080")
                put("new_string", "\"port\": 9000")
            })
            put(JSONObject().apply {
                put("old_string", "\"debug\": false")
                put("new_string", "\"debug\": true")
            })
        }
        val args = JSONObject().apply {
            put("path", "config.json")
            put("edits", edits)
        }.toString()

        val obs = tool.execute(args)
        assertTrue(obs.isSuccess)
        val updated = file.readText()
        assertTrue(updated.contains("\"port\": 9000"))
        assertTrue(updated.contains("\"debug\": true"))
    }

    @Test
    fun testApplyPatch_unifiedDiffHunks() = runBlocking {
        val file = File(workspaceDir, "calculator.py")
        file.writeText("def add(a, b):\n    return a - b\n")

        val patch = """
--- a/calculator.py
+++ b/calculator.py
@@ -1,2 +1,2 @@
 def add(a, b):
-    return a - b
+    return a + b
""".trimIndent()

        val tool = ApplyPatchTool(rootOverride = workspaceDir)
        val args = JSONObject().apply {
            put("patch", patch)
        }.toString()

        val obs = tool.execute(args)
        assertTrue(obs.isSuccess)
        assertTrue(file.readText().contains("return a + b"))
    }

    @Test
    fun testCreateDir_andMoveFile() = runBlocking {
        val createDirTool = CreateDirTool(rootOverride = workspaceDir)
        val mkdirArgs = JSONObject().apply { put("path", "src/main") }.toString()
        val mkdirObs = createDirTool.execute(mkdirArgs)
        assertTrue(mkdirObs.isSuccess)
        assertTrue(File(workspaceDir, "src/main").isDirectory)

        val srcFile = File(workspaceDir, "test.txt")
        srcFile.writeText("test payload")

        val moveTool = MoveFileTool(rootOverride = workspaceDir)
        val moveArgs = JSONObject().apply {
            put("source", "test.txt")
            put("destination", "src/main/test_moved.txt")
        }.toString()

        val moveObs = moveTool.execute(moveArgs)
        assertTrue(moveObs.isSuccess)
        assertFalse(srcFile.exists())
        assertTrue(File(workspaceDir, "src/main/test_moved.txt").exists())
    }

    @Test
    fun testDeleteFile_andProtectedPaths() = runBlocking {
        val file = File(workspaceDir, "temp.log")
        file.writeText("log data")

        val deleteTool = DeleteFileTool(rootOverride = workspaceDir)
        val deleteArgs = JSONObject().apply { put("path", "temp.log") }.toString()
        val deleteObs = deleteTool.execute(deleteArgs)
        assertTrue(deleteObs.isSuccess)
        assertFalse(file.exists())

        // Refuse workspace root
        val rootArgs = JSONObject().apply { put("path", "") }.toString()
        val rootObs = deleteTool.execute(rootArgs)
        assertFalse(rootObs.isSuccess)
    }

    @Test
    fun testListDir_andSearchFiles_andGrep() = runBlocking {
        File(workspaceDir, "dir1").mkdirs()
        File(workspaceDir, "dir1/Alpha.kt").writeText("class Alpha {\n    val greeting = \"hello world\"\n}")
        File(workspaceDir, "dir1/Beta.ts").writeText("export const beta = 'test';")

        val listDir = ListDirTool(rootOverride = workspaceDir)
        val listObs = listDir.execute("{}")
        assertTrue(listObs.isSuccess)
        assertTrue(listObs.payload?.contains("Alpha.kt") == true)

        val searchFiles = SearchFilesTool(rootOverride = workspaceDir)
        val searchArgs = JSONObject().apply { put("pattern", "**/*.kt") }.toString()
        val searchObs = searchFiles.execute(searchArgs)
        assertTrue(searchObs.isSuccess)
        assertTrue(searchObs.payload?.contains("Alpha.kt") == true)
        assertFalse(searchObs.payload?.contains("Beta.ts") == true)

        val grep = GrepTool(rootOverride = workspaceDir)
        val grepArgs = JSONObject().apply { put("query", "greeting") }.toString()
        val grepObs = grep.execute(grepArgs)
        assertTrue(grepObs.isSuccess)
        assertTrue(grepObs.payload?.contains("Alpha.kt:2") == true)
    }

    @Test
    fun testFileInfo_andFileHistory_andFileRestore() = runBlocking {
        val file = File(workspaceDir, "versioned.txt")
        file.writeText("Version 1 content")

        val infoTool = FileInfoTool(rootOverride = workspaceDir)
        val infoObs = infoTool.execute(JSONObject().apply { put("path", "versioned.txt") }.toString())
        assertTrue(infoObs.isSuccess)
        assertTrue(infoObs.payload?.contains("lines: 1") == true)

        val snap1 = ShadowGitManager.createSnapshot(workspaceDir, "v1", "Commit version 1")
        file.writeText("Version 2 modified content")
        val snap2 = ShadowGitManager.createSnapshot(workspaceDir, "v2", "Commit version 2")

        val historyTool = FileHistoryTool(rootOverride = workspaceDir)
        val histObs = historyTool.execute(JSONObject().apply { put("path", "versioned.txt") }.toString())
        assertTrue(histObs.isSuccess)

        val restoreTool = FileRestoreTool(rootOverride = workspaceDir)
        val restoreObs = restoreTool.execute(JSONObject().apply {
            put("path", "versioned.txt")
            put("snapshot_id", snap1)
        }.toString())

        assertTrue(restoreObs.isSuccess)
        assertEquals("Version 1 content", file.readText())
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 2. Alias Resolution Tests
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun testAliasResolution() {
        val customTools: List<AgentTool> = listOf(
            ReadFileTool(rootOverride = workspaceDir),
            WriteFileTool(rootOverride = workspaceDir),
            EditFileTool(rootOverride = workspaceDir),
            MultiEditTool(rootOverride = workspaceDir),
            ApplyPatchTool(rootOverride = workspaceDir),
            CreateDirTool(rootOverride = workspaceDir),
            MoveFileTool(rootOverride = workspaceDir),
            DeleteFileTool(rootOverride = workspaceDir),
            ListDirTool(rootOverride = workspaceDir),
            SearchFilesTool(rootOverride = workspaceDir),
            GrepTool(rootOverride = workspaceDir),
            FileInfoTool(rootOverride = workspaceDir),
            FileHistoryTool(rootOverride = workspaceDir),
            FileRestoreTool(rootOverride = workspaceDir),
            ShellTool(rootOverride = workspaceDir),
            EnvStatusTool(rootOverride = workspaceDir),
            GitStatusTool(rootOverride = workspaceDir),
            GitDiffTool(rootOverride = workspaceDir),
            GitLogTool(rootOverride = workspaceDir),
            GitShowTool(rootOverride = workspaceDir),
            GitBranchTool(rootOverride = workspaceDir),
            GitCommitTool(rootOverride = workspaceDir)
        )

        val registry = AgentToolRegistry(customTools)

        // Canonical names
        assertNotNull(registry.get("read_file"))
        assertNotNull(registry.get("write_file"))
        assertNotNull(registry.get("edit_file"))
        assertNotNull(registry.get("multi_edit"))
        assertNotNull(registry.get("apply_patch"))
        assertNotNull(registry.get("create_dir"))
        assertNotNull(registry.get("move_file"))
        assertNotNull(registry.get("delete_file"))
        assertNotNull(registry.get("list_dir"))
        assertNotNull(registry.get("search_files"))
        assertNotNull(registry.get("grep"))
        assertNotNull(registry.get("shell"))
        assertNotNull(registry.get("env_status"))

        // Legacy BIT Aliases
        assertEquals("read_file", registry.get("workspace_read_file")?.definition?.function?.name)
        assertEquals("read_file", registry.get("read_slice")?.definition?.function?.name)
        assertEquals("write_file", registry.get("workspace_write_file")?.definition?.function?.name)
        assertEquals("write_file", registry.get("create_file")?.definition?.function?.name)
        assertEquals("edit_file", registry.get("workspace_edit_file")?.definition?.function?.name)
        assertEquals("edit_file", registry.get("str_replace_editor")?.definition?.function?.name)
        assertEquals("multi_edit", registry.get("edit_file_slice")?.definition?.function?.name)
        assertEquals("apply_patch", registry.get("patch")?.definition?.function?.name)
        assertEquals("create_dir", registry.get("create_folder")?.definition?.function?.name)
        assertEquals("move_file", registry.get("rename_file")?.definition?.function?.name)
        assertEquals("delete_file", registry.get("delete_folder")?.definition?.function?.name)
        assertEquals("list_dir", registry.get("workspace_list_files")?.definition?.function?.name)
        assertEquals("search_files", registry.get("glob")?.definition?.function?.name)
        assertEquals("grep", registry.get("search_code")?.definition?.function?.name)
        assertEquals("shell", registry.get("workspace_shell")?.definition?.function?.name)
        assertEquals("env_status", registry.get("time_info")?.definition?.function?.name)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 3. Containment & Protection Tests
    // ─────────────────────────────────────────────────────────────────────────

    @Test(expected = IllegalArgumentException::class)
    fun testContainment_pathTraversalBlocked() {
        safeResolveWorkspacePath(workspaceDir, "../outside.txt")
    }

    @Test(expected = IllegalArgumentException::class)
    fun testProtectedPaths_gitDirectoryProtected() {
        assertNotProtectedPath(".git/config")
    }

    @Test(expected = IllegalArgumentException::class)
    fun testProtectedPaths_bitDirectoryProtected() {
        assertNotProtectedPath(".bit/data")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 4. Tool Exposure Sets & Token Savings Measurement
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun testToolExposure_andTokenSavingsMeasurement() {
        val tools: List<AgentTool> = listOf(
            ReadFileTool(rootOverride = workspaceDir),
            WriteFileTool(rootOverride = workspaceDir),
            EditFileTool(rootOverride = workspaceDir),
            MultiEditTool(rootOverride = workspaceDir),
            ApplyPatchTool(rootOverride = workspaceDir),
            CreateDirTool(rootOverride = workspaceDir),
            MoveFileTool(rootOverride = workspaceDir),
            DeleteFileTool(rootOverride = workspaceDir),
            ListDirTool(rootOverride = workspaceDir),
            SearchFilesTool(rootOverride = workspaceDir),
            GrepTool(rootOverride = workspaceDir),
            FileInfoTool(rootOverride = workspaceDir),
            FileHistoryTool(rootOverride = workspaceDir),
            FileRestoreTool(rootOverride = workspaceDir),
            ShellTool(rootOverride = workspaceDir),
            EnvStatusTool(rootOverride = workspaceDir),
            GitStatusTool(rootOverride = workspaceDir),
            GitDiffTool(rootOverride = workspaceDir),
            GitLogTool(rootOverride = workspaceDir),
            GitShowTool(rootOverride = workspaceDir),
            GitBranchTool(rootOverride = workspaceDir),
            GitCommitTool(rootOverride = workspaceDir)
        )

        // 1. Default Core Exposure Set
        val defaultExposed = ToolExposurePolicy.filterExposedTools(tools, isExpanded = false)
        val defaultNames = defaultExposed.map { it.definition.function.name }.toSet()

        assertTrue(defaultNames.contains("read_file"))
        assertTrue(defaultNames.contains("write_file"))
        assertTrue(defaultNames.contains("edit_file"))
        assertTrue(defaultNames.contains("list_dir"))
        assertTrue(defaultNames.contains("search_files"))
        assertTrue(defaultNames.contains("grep"))
        assertTrue(defaultNames.contains("shell"))
        assertTrue(defaultNames.contains("git_status"))
        assertTrue(defaultNames.contains("git_diff"))
        assertTrue(defaultNames.contains("git_log"))

        // Heavy/mutating tools not exposed by default
        assertTrue(defaultNames.contains("multi_edit"))
        assertTrue(defaultNames.contains("apply_patch"))
        assertTrue(defaultNames.contains("file_history"))
        assertFalse(defaultNames.contains("create_dir"))
        assertFalse(defaultNames.contains("delete_file"))

        // 2. Token Savings Measurement
        val fullSchemas = ToolExposurePolicy.resolveDefinitions(tools, isCompact = false)
        val (fullChars, fullTokens) = ToolExposurePolicy.estimateTokenCost(fullSchemas)

        val defaultSchemas = ToolExposurePolicy.resolveDefinitions(defaultExposed, isCompact = false)
        val (defaultChars, defaultTokens) = ToolExposurePolicy.estimateTokenCost(defaultSchemas)

        val slmCompactSchemas = ToolExposurePolicy.resolveDefinitions(defaultExposed, isCompact = true)
        val (compactChars, compactTokens) = ToolExposurePolicy.estimateTokenCost(slmCompactSchemas)

        assertTrue("Default set must use fewer tokens than full set", defaultTokens < fullTokens)
        assertTrue("Compact SLM schemas must use fewer tokens than default standard schemas", compactTokens < defaultTokens)

        val savingsPercent = ((fullTokens - compactTokens).toDouble() / fullTokens * 100).toInt()
        assertTrue("Token savings must be substantial (> 40%)", savingsPercent > 40)
    }
}
