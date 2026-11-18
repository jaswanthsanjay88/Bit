package com.bit.agent.project

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/**
 * Coordinates agent execution concurrency:
 * 1. Only one agent run per project at a time (concurrent runs in the same project queue).
 * 2. Only one agent run per workspace container at a time (concurrent runs in the same workspace queue).
 */
object ProjectExecutionCoordinator {
    private val projectLocks = ConcurrentHashMap<String, Mutex>()
    private val workspaceLocks = ConcurrentHashMap<String, Mutex>()

    fun getProjectMutex(projectId: String): Mutex =
        projectLocks.computeIfAbsent(projectId) { Mutex() }

    fun getWorkspaceMutex(workspaceId: String): Mutex =
        workspaceLocks.computeIfAbsent(workspaceId) { Mutex() }

    suspend fun <T> withExecutionLock(
        projectId: String?,
        workspaceId: String?,
        block: suspend () -> T
    ): T {
        val projMutex = projectId?.takeIf { it.isNotBlank() }?.let { getProjectMutex(it) }
        val wsMutex = workspaceId?.takeIf { it.isNotBlank() }?.let { getWorkspaceMutex(it) }

        return if (projMutex != null) {
            projMutex.withLock {
                if (wsMutex != null) {
                    wsMutex.withLock { block() }
                } else {
                    block()
                }
            }
        } else if (wsMutex != null) {
            wsMutex.withLock { block() }
        } else {
            block()
        }
    }

    fun clear() {
        projectLocks.clear()
        workspaceLocks.clear()
    }
}
