package com.bit.models.project

import kotlinx.serialization.Serializable

/**
 * Represents a user Project folder inside the workspace.
 *
 * Invariants:
 * - relativePath is always relative to the workspace container root, never absolute.
 * - Normalized with forward slashes without leading or trailing slashes.
 * - Stored in UMS under the same lock as chats.
 */
@Serializable
data class ProjectEntity(
    val id: String,
    val name: String,
    val relativePath: String,
    val workspaceId: String,
    val createdAt: Long,
    val lastOpenedAt: Long,
    val isMissing: Boolean = false
)
