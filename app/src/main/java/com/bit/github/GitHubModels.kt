package com.bit.github

import kotlinx.serialization.Serializable

/**
 * Encrypted GitHub credential securely stored in Keystore-backed storage.
 * Excluded from backups, logs, prompts, and crash reports.
 */
@Serializable
data class GitHubCredential(
    val token: String,
    val login: String,
    val avatarUrl: String? = null,
    val oauth: Boolean = true,
    val refreshToken: String? = null,
    val expiresAt: Long? = null,
    val refreshExpiresAt: Long? = null,
    val scopes: String = "repo",
    val clientId: String = ""
)

/**
 * GitHub Device Authorization Code from /login/device/code.
 */
data class GitHubDeviceCode(
    val deviceCode: String,
    val userCode: String,
    val verificationUri: String,
    val expiresIn: Long,
    val interval: Long
)

/**
 * Live connection state for UI consumption.
 */
data class GitHubConnectionState(
    val login: String? = null,
    val avatarUrl: String? = null,
    val isConnected: Boolean = false,
    val isBusy: Boolean = false,
    val deviceCode: GitHubDeviceCode? = null,
    val message: String? = null,
    val error: String? = null
)

/**
 * GitHub repository item for the repository picker.
 */
data class GitHubRepositoryItem(
    val id: Long,
    val name: String,
    val fullName: String,
    val owner: String,
    val isPrivate: Boolean,
    val htmlUrl: String,
    val cloneUrl: String,
    val defaultBranch: String,
    val updatedAt: Long,
    val description: String? = null,
    val sizeKb: Long = 0L
)

/**
 * Clean URL and remove all sensitive tokens, basic auth passwords, and personal access tokens.
 */
fun redactGitHubSecrets(text: String): String = text
    .replace(Regex("https://[^/\\s@]+@github\\.com/"), "https://github.com/")
    .replace(Regex("(?:gh[pousr]_[A-Za-z0-9]+|github_pat_[A-Za-z0-9_]+)"), "[hidden]")

/**
 * Validates and standardizes a GitHub repository URL.
 * Strictly blocks file://, ext::, and path traversals.
 */
fun parseGitHubRepoUrl(input: String): String {
    val sanitized = redactGitHubSecrets(input.trim())
    if (sanitized.startsWith("file://", ignoreCase = true) || sanitized.contains("ext::", ignoreCase = true)) {
        throw IllegalArgumentException("Prohibited transport scheme in GitHub repository address.")
    }
    val path = sanitized
        .removePrefix("https://github.com/")
        .removePrefix("http://github.com/")
        .removePrefix("git@github.com:")
        .removeSuffix("/")
        .removeSuffix(".git")
        .trim()

    val parts = path.split('/')
    if (parts.size != 2 || parts[0].isBlank() || parts[1].isBlank()) {
        throw IllegalArgumentException("Enter a GitHub repository as owner/repository or https://github.com/owner/repository.")
    }
    if (parts[0] == "." || parts[0] == ".." || parts[1] == "." || parts[1] == "..") {
        throw IllegalArgumentException("Path traversal not allowed in GitHub repository.")
    }
    val validOwner = Regex("^[A-Za-z0-9_.-]+$").matches(parts[0])
    val validRepo = Regex("^[A-Za-z0-9_.-]+$").matches(parts[1])
    if (!validOwner || !validRepo) {
        throw IllegalArgumentException("Invalid characters in GitHub repository name.")
    }
    return "https://github.com/${parts[0]}/${parts[1]}.git"
}
