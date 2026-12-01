package com.bit.agent.harness.tools

import com.bit.agent.harness.model.ObservationStatus
import kotlinx.coroutines.runBlocking
import me.rerere.workspace.WorkspaceCommandResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class WorkspaceRipgrepTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `shellSingleQuote neutralizes quotes dollar vars and subshells`() {
        val quoted = WorkspaceRipgrep.shellSingleQuote("hello 'world' \$HOME `id`")
        assertEquals("'hello '\"'\"'world'\"'\"' \$HOME `id`'", quoted)
    }

    @Test
    fun `resolveRelativeInFilesDir enforces containment`() {
        val filesDir = tempFolder.newFolder("files")
        val sub = File(filesDir, "proj/src").apply { mkdirs() }
        val outside = tempFolder.newFolder("outside")

        assertEquals("", WorkspaceRipgrep.resolveRelativeInFilesDir(filesDir, filesDir))
        assertEquals("proj/src", WorkspaceRipgrep.resolveRelativeInFilesDir(filesDir, sub))
        assertNull(WorkspaceRipgrep.resolveRelativeInFilesDir(filesDir, outside))
    }

    @Test
    fun `hasRipgrepBinary checks standard linux rootfs bin paths`() {
        val linuxDir = tempFolder.newFolder("linux")
        assertFalse(WorkspaceRipgrep.hasRipgrepBinary(linuxDir))

        val rg = File(linuxDir, "usr/bin/rg").apply {
            parentFile?.mkdirs()
            writeText("elf")
        }
        assertTrue(WorkspaceRipgrep.hasRipgrepBinary(linuxDir))
        rg.delete()
        assertFalse(WorkspaceRipgrep.hasRipgrepBinary(linuxDir))
    }

    @Test
    fun `buildGrepArgs configures case extension excludes and max count`() {
        val args = WorkspaceRipgrep.buildGrepArgs(
            pattern = "TODO|FIXME",
            targetRel = "app/src",
            extension = ".kt",
            caseSensitive = true,
            maxResults = 25,
            fixedStrings = false
        )
        assertTrue(args.contains("--line-number"))
        assertTrue(args.contains("--no-heading"))
        assertTrue(args.contains("--with-filename"))
        assertFalse(args.contains("--ignore-case"))
        assertFalse(args.contains("--fixed-strings"))
        assertTrue(args.contains("*.kt"))
        assertTrue(args.contains("!.git/**"))
        assertTrue(args.contains("!.bit/**"))
        assertTrue(args.contains("--max-count"))
        assertTrue(args.contains("25"))
        assertEquals("TODO|FIXME", args[args.size - 2])
        assertEquals("app/src", args.last())
    }

    @Test
    fun `buildGlobArgs strips duplicate target prefix and emits rg files flags`() {
        val args = WorkspaceRipgrep.buildGlobArgs(
            pattern = "src/**/*.kt",
            targetRel = "src"
        )
        assertEquals("rg", args[0])
        assertEquals("--files", args[1])
        assertTrue(args.contains("*.kt") || args.contains("**/*.kt"))
        assertEquals("src", args.last())
    }

    @Test
    fun `grepWithExecutor retries invalid regex with fixed strings and parses output`() = runBlocking {
        val executedCommands = mutableListOf<String>()
        val outcome = WorkspaceRipgrep.grepWithExecutor(
            workspaceId = "ws-1",
            cwdRelativeToFiles = "proj",
            targetRel = ".",
            pattern = "[unclosed(",
            maxResults = 10,
            snippetMaxLen = 120
        ) { _, _, cmd ->
            executedCommands += cmd
            if (executedCommands.size == 1) {
                WorkspaceCommandResult(exitCode = 2, stdout = "", stderr = "regex parse error: unclosed group")
            } else {
                WorkspaceCommandResult(
                    exitCode = 0,
                    stdout = "./src/Main.kt:42:   val x = \"[unclosed(\"  \n",
                    stderr = ""
                )
            }
        }

        assertEquals(2, executedCommands.size)
        assertTrue(executedCommands[1].contains("'--fixed-strings'"))
        val matched = outcome as WorkspaceRipgrep.SearchOutcome.Matched
        assertEquals(listOf("src/Main.kt:42: val x = \"[unclosed(\""), matched.lines)
    }

    @Test
    fun `grepWithExecutor returns NoMatches on rg exit code 1`() = runBlocking {
        val outcome = WorkspaceRipgrep.grepWithExecutor(
            workspaceId = "ws-1",
            cwdRelativeToFiles = "",
            targetRel = ".",
            pattern = "does_not_exist"
        ) { _, _, _ ->
            WorkspaceCommandResult(exitCode = 1, stdout = "", stderr = "")
        }
        assertEquals(WorkspaceRipgrep.SearchOutcome.NoMatches, outcome)
    }

    @Test
    fun `globWithExecutor returns null on launch failure so JVM fallback runs`() = runBlocking {
        val outcome = WorkspaceRipgrep.globWithExecutor(
            workspaceId = "ws-1",
            cwdRelativeToFiles = "",
            targetRel = ".",
            pattern = "**/*.kt"
        ) { _, _, _ ->
            WorkspaceCommandResult(exitCode = 127, stdout = "", stderr = "rg: not found")
        }
        assertNull(outcome)
    }

    @Test
    fun `SearchFilesTool and GrepTool fall back to JVM when rootfs is absent`() = runBlocking {
        val root = tempFolder.newFolder("ws")
        File(root, "src/App.kt").apply {
            parentFile?.mkdirs()
            writeText("fun greet() = \"hello ripgrep\"\n")
        }

        val globTool = SearchFilesTool(context = null, rootOverride = root)
        val globObs = globTool.execute("""{"pattern":"**/*.kt"}""")
        assertEquals(ObservationStatus.SUCCESS, globObs.status)
        assertTrue(globObs.payload.orEmpty().contains("src/App.kt"))

        val grepTool = GrepTool(context = null, rootOverride = root)
        val grepObs = grepTool.execute("""{"query":"hello ripgrep"}""")
        assertEquals(ObservationStatus.SUCCESS, grepObs.status)
        assertTrue(grepObs.payload.orEmpty().contains("src/App.kt:1: fun greet()"))
    }
}
