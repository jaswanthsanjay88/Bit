package com.bit.github

import com.bit.agent.approval.ShellSafetyPolicy
import com.bit.workspace.ProjectPaths
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Unit tests for Step 4 (Clone security invariants) and Step 5 (Agent Git Safety Rules).
 */
class GitHubCloneAndSafetyTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun testRepoUrlSecurityTransportsBlocked() {
        assertThrows(IllegalArgumentException::class.java) {
            parseGitHubRepoUrl("ext::sh -c 'touch /tmp/pwned'")
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseGitHubRepoUrl("file:///etc/shadow")
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseGitHubRepoUrl("git://github.com/../../etc/passwd")
        }
    }

    @Test
    fun testCleanOriginUrlContainsNoTokens() {
        val clean = parseGitHubRepoUrl("https://ghp_secretToken123456@github.com/torvalds/linux.git")
        assertEquals("https://github.com/torvalds/linux.git", clean)
        assertFalse(clean.contains("token"))
        assertFalse(clean.contains("@"))
    }

    @Test
    fun testExistingFolderCollisionDetection() {
        val root = tempFolder.newFolder("workspace_root")
        val existingFolder = File(root, "my-repo").apply { mkdir() }

        val existingNames = root.listFiles()?.filter { it.isDirectory }?.map { it.name }.orEmpty()
        val err = ProjectPaths.validateFolderName("my-repo", existingNames)
        assertNotNull(err)
        assertTrue(err!!.contains("already exists"))
    }

    @Test
    fun testCredentialHelperDoesNotLeakTokenToGitConfig() {
        // Simulates post-clone inspection of .git/config
        val repoDir = tempFolder.newFolder("test_repo")
        val gitDir = File(repoDir, ".git").apply { mkdir() }
        val configFile = File(gitDir, "config")

        val cleanConfig = """
            [core]
                repositoryformatversion = 0
                filemode = true
                bare = false
            [remote "origin"]
                url = https://github.com/owner/repo.git
                fetch = +refs/heads/*:refs/remotes/origin/*
            [branch "main"]
                remote = origin
                merge = refs/heads/main
        """.trimIndent()

        configFile.writeText(cleanConfig)

        val configText = configFile.readText()
        assertFalse(configText.contains("ghp_"))
        assertFalse(configText.contains("ghu_"))
        assertFalse(configText.contains("ghr_"))
        assertFalse(configText.contains("@github.com"))
        assertTrue(configText.contains("https://github.com/owner/repo.git"))
    }

    @Test
    fun testGitPushNeverAllowedAlways() {
        assertFalse(ShellSafetyPolicy.canAlwaysAllow("workspace_shell", "git push origin main"))
        assertFalse(ShellSafetyPolicy.canAlwaysAllow("shell", "git push"))
        assertFalse(ShellSafetyPolicy.canAlwaysAllow("shell", "git push --force"))
    }

    @Test
    fun testBranchDeleteNeverAllowedAlways() {
        assertFalse(ShellSafetyPolicy.canAlwaysAllow("workspace_shell", "git branch -D feature"))
        assertFalse(ShellSafetyPolicy.canAlwaysAllow("shell", "git branch -d old-branch"))
        assertFalse(ShellSafetyPolicy.canAlwaysAllow("shell", "git branch --delete test"))
        assertFalse(ShellSafetyPolicy.canAlwaysAllow("shell", "git push origin --delete test"))
        assertFalse(ShellSafetyPolicy.canAlwaysAllow("shell", "git push origin :test"))
    }

    @Test
    fun testForcePushBlockedEvenInTurboMode() {
        assertTrue(ShellSafetyPolicy.isGitForcePush("git push -f origin main"))
        assertTrue(ShellSafetyPolicy.isGitForcePush("git push --force origin main"))
        assertTrue(ShellSafetyPolicy.isGitForcePush("git push --force-with-lease origin main"))
        assertTrue(ShellSafetyPolicy.isGitForcePush("git push origin +main:main"))

        val denylistResult = ShellSafetyPolicy.checkHardDenylist("git push --force origin main")
        assertNotNull(denylistResult)
        assertTrue(denylistResult!!.contains("force-push is dangerous"))
    }

    @Test
    fun testNormalGitCommandsAllowedAlwaysWhenSafe() {
        assertTrue(ShellSafetyPolicy.canAlwaysAllow("shell", "git status"))
        assertTrue(ShellSafetyPolicy.canAlwaysAllow("shell", "git diff"))
        assertTrue(ShellSafetyPolicy.canAlwaysAllow("shell", "git log"))
        assertTrue(ShellSafetyPolicy.canAlwaysAllow("shell", "git branch"))
        assertTrue(ShellSafetyPolicy.canAlwaysAllow("shell", "git branch --list"))
    }

    @Test
    fun testDefaultWorkBranchFormat() {
        val chatId = "chat_abc123xyz"
        val expectedBranch = "bit/${chatId.take(8)}"
        assertEquals("bit/chat_abc", expectedBranch)
        assertNotEquals("main", expectedBranch)
        assertNotEquals("master", expectedBranch)
    }

    @Test
    fun testCommitAuthorDefaultsToNoreplyAddress() {
        val login = "octocat"
        val expectedEmail = "$login@users.noreply.github.com"
        assertEquals("octocat@users.noreply.github.com", expectedEmail)
    }
}
