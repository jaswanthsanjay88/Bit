package com.bit.github

import com.bit.workspace.ProjectPaths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * Unit tests for New Project validation rules (Step 2).
 * Verifies Start from Scratch folder validation and GitHub repository URL validation.
 */
class NewProjectValidationTest {

    @Test
    fun testValidFolderNameAccepted() {
        val existing = listOf("existing-proj", "other")
        assertNull(ProjectPaths.validateFolderName("my-awesome-project", existing))
        assertNull(ProjectPaths.validateFolderName("backend_service", existing))
        assertNull(ProjectPaths.validateFolderName("App123", existing))
    }

    @Test
    fun testEmptyOrBlankFolderRejected() {
        assertNotNull(ProjectPaths.validateFolderName("", emptyList()))
        assertNotNull(ProjectPaths.validateFolderName("   ", emptyList()))
    }

    @Test
    fun testFolderWithSlashesRejected() {
        assertNotNull(ProjectPaths.validateFolderName("sub/folder", emptyList()))
        assertNotNull(ProjectPaths.validateFolderName("win\\folder", emptyList()))
    }

    @Test
    fun testPathTraversalRejected() {
        assertNotNull(ProjectPaths.validateFolderName("..", emptyList()))
        assertNotNull(ProjectPaths.validateFolderName("../evil", emptyList()))
        assertNotNull(ProjectPaths.validateFolderName("evil/..", emptyList()))
        assertNotNull(ProjectPaths.validateFolderName("foo..bar", emptyList()))
    }

    @Test
    fun testDotPrefixRejected() {
        assertNotNull(ProjectPaths.validateFolderName(".git", emptyList()))
        assertNotNull(ProjectPaths.validateFolderName(".bit", emptyList()))
        assertNotNull(ProjectPaths.validateFolderName(".", emptyList()))
    }

    @Test
    fun testExistingProjectCollisionRejectedCaseInsensitive() {
        val existing = listOf("AlphaProject", "BetaProject")
        assertNotNull(ProjectPaths.validateFolderName("AlphaProject", existing))
        assertNotNull(ProjectPaths.validateFolderName("alphaproject", existing))
        assertNotNull(ProjectPaths.validateFolderName("BETAPROJECT", existing))
        assertNull(ProjectPaths.validateFolderName("GammaProject", existing))
    }

    @Test
    fun testParseGitHubRepoUrlSuccess() {
        assertEquals("https://github.com/torvalds/linux.git", parseGitHubRepoUrl("torvalds/linux"))
        assertEquals("https://github.com/torvalds/linux.git", parseGitHubRepoUrl("https://github.com/torvalds/linux"))
        assertEquals("https://github.com/torvalds/linux.git", parseGitHubRepoUrl("https://github.com/torvalds/linux/"))
        assertEquals("https://github.com/torvalds/linux.git", parseGitHubRepoUrl("https://github.com/torvalds/linux.git"))
        assertEquals("https://github.com/owner/my-repo-1.git", parseGitHubRepoUrl("git@github.com:owner/my-repo-1.git"))
    }

    @Test
    fun testParseGitHubRepoUrlRejection() {
        assertThrows(IllegalArgumentException::class.java) {
            parseGitHubRepoUrl("file:///etc/passwd")
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseGitHubRepoUrl("ext::sh -c evil")
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseGitHubRepoUrl("owner/..")
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseGitHubRepoUrl("owner")
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseGitHubRepoUrl("owner/repo/sub")
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseGitHubRepoUrl("bad owner/bad repo")
        }
    }
}
