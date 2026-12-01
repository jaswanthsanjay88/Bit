package com.bit.workspace

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class JGitWorkspaceClientTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `status returns non-repo before init and initializes main branch`() = runBlocking {
        val dir = tempFolder.newFolder("ws_repo")
        val before = JGitWorkspaceClient.status(dir)
        assertFalse(before.isRepo)

        val initRes = JGitWorkspaceClient.initRepo(dir)
        assertTrue(initRes.isSuccess)

        val after = JGitWorkspaceClient.status(dir)
        assertTrue(after.isRepo)
        assertEquals("main", after.branch)
    }

    @Test
    fun `gitignore filters untracked files and stage diff commit history work`() = runBlocking {
        val dir = tempFolder.newFolder("ws_flow")
        assertTrue(JGitWorkspaceClient.initRepo(dir).isSuccess)

        File(dir, ".gitignore").writeText("ignored.log\nbuild/\n")
        File(dir, "ignored.log").writeText("secret noise\n")
        File(dir, "build").mkdirs()
        File(dir, "build/out.txt").writeText("artifact\n")
        File(dir, "hello.txt").writeText("line1\nline2\n")

        val untrackedStatus = JGitWorkspaceClient.status(dir)
        assertFalse(untrackedStatus.statusByPath.containsKey("ignored.log"))
        assertTrue(untrackedStatus.statusByPath.containsKey("hello.txt"))
        assertEquals(GitBadge.UNTRACKED, untrackedStatus.statusByPath["hello.txt"])

        assertTrue(JGitWorkspaceClient.stageFile(dir, ".gitignore").isSuccess)
        assertTrue(JGitWorkspaceClient.stageFile(dir, "hello.txt").isSuccess)
        val stagedStatus = JGitWorkspaceClient.status(dir)
        assertEquals(2, stagedStatus.staged.size)

        val commitRes = JGitWorkspaceClient.commit(dir, "Initial commit", "Dev", "dev@bit.local")
        assertTrue(commitRes.isSuccess)
        val firstHash = commitRes.getOrThrow().fullHash

        File(dir, "hello.txt").writeText("line1\nline2-edited\nline3\n")
        val modDiff = JGitWorkspaceClient.diffFile(dir, "hello.txt", staged = false)
        assertTrue(modDiff.contains("+line2-edited"))
        assertTrue(modDiff.contains("+line3"))

        assertTrue(JGitWorkspaceClient.stageAll(dir).isSuccess)
        val commit2 = JGitWorkspaceClient.commit(dir, "Update hello", "Dev", "dev@bit.local")
        assertTrue(commit2.isSuccess)

        val hist = JGitWorkspaceClient.history(dir)
        assertEquals(2, hist.size)
        assertEquals("Update hello", hist.first().message)

        val commitDiffText = JGitWorkspaceClient.commitDiff(dir, hist.first().fullHash)
        assertTrue(commitDiffText.contains("+line2-edited"))
        assertFalse(hist.last().fullHash.isBlank())
        assertEquals(firstHash, hist.last().fullHash)
    }

    @Test
    fun `branches checkout and stash save apply work end-to-end`() = runBlocking {
        val dir = tempFolder.newFolder("ws_branch_stash")
        assertTrue(JGitWorkspaceClient.initRepo(dir).isSuccess)
        File(dir, "app.kt").writeText("val v = 1\n")
        assertTrue(JGitWorkspaceClient.stageAll(dir).isSuccess)
        assertTrue(JGitWorkspaceClient.commit(dir, "base").isSuccess)

        assertTrue(JGitWorkspaceClient.createBranch(dir, "feature-ui", checkout = true).isSuccess)
        val onFeature = JGitWorkspaceClient.status(dir)
        assertEquals("feature-ui", onFeature.branch)

        File(dir, "app.kt").writeText("val v = 2\n")
        assertTrue(JGitWorkspaceClient.stashSave(dir, "wip ui").isSuccess)
        assertEquals("val v = 1\n", File(dir, "app.kt").readText().replace("\r\n", "\n"))

        val stashes = JGitWorkspaceClient.stashList(dir)
        assertEquals(1, stashes.size)

        assertTrue(JGitWorkspaceClient.stashApply(dir, 0, dropAfter = true).isSuccess)
        assertEquals("val v = 2\n", File(dir, "app.kt").readText().replace("\r\n", "\n"))
        assertTrue(JGitWorkspaceClient.stashList(dir).isEmpty())

        assertTrue(JGitWorkspaceClient.stageAll(dir).isSuccess)
        assertTrue(JGitWorkspaceClient.commit(dir, "commit feature").isSuccess)
        assertTrue(JGitWorkspaceClient.checkoutBranch(dir, "main").isSuccess)
        assertEquals("main", JGitWorkspaceClient.status(dir).branch)
    }
}
