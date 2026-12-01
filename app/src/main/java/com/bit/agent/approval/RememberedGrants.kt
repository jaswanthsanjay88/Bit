package com.bit.agent.approval

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory storage for approved tool grants.
 * Grants live in memory only unless promoted to project prefix rules.
 */
object RememberedGrants {
    private val sessionGrants = ConcurrentHashMap<String, MutableSet<String>>()
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    fun isGranted(sessionId: String, grantKey: String): Boolean {
        return sessionGrants[sessionId]?.contains(grantKey) == true
    }

    fun remember(sessionId: String, grantKey: String) {
        sessionGrants.computeIfAbsent(sessionId) { ConcurrentHashMap.newKeySet() }.add(grantKey)
        _revision.value++
    }

    fun revoke(sessionId: String, grantKey: String) {
        sessionGrants[sessionId]?.remove(grantKey)
        if (sessionGrants[sessionId]?.isEmpty() == true) {
            sessionGrants.remove(sessionId)
        }
        _revision.value++
    }

    fun listAll(): Map<String, Set<String>> {
        return sessionGrants.mapValues { it.value.toSet() }.filterValues { it.isNotEmpty() }
    }

    fun clear(sessionId: String) {
        sessionGrants.remove(sessionId)?.clear()
        _revision.value++
    }

    fun clearAll() {
        sessionGrants.clear()
        _revision.value++
    }
}
