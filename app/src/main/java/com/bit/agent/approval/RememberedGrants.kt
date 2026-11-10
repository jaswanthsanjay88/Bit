package com.bit.agent.approval

import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory storage for approved tool grants.
 * Grants live in memory only and clear when the chat ends or session changes.
 */
object RememberedGrants {
    private val sessionGrants = ConcurrentHashMap<String, MutableSet<String>>()

    fun isGranted(sessionId: String, grantKey: String): Boolean {
        return sessionGrants[sessionId]?.contains(grantKey) == true
    }

    fun remember(sessionId: String, grantKey: String) {
        sessionGrants.computeIfAbsent(sessionId) { ConcurrentHashMap.newKeySet() }.add(grantKey)
    }

    fun clear(sessionId: String) {
        sessionGrants.remove(sessionId)?.clear()
    }

    fun clearAll() {
        sessionGrants.clear()
    }
}
