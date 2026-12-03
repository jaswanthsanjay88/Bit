package com.bit.agent.harness.engine

import com.bit.ui.bitbot.AvatarPalette
import com.bit.ui.bitbot.AvatarShape
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

/**
 * Deterministic sub-agent identity resolver (shape + palette color key).
 */
object SubagentIdentityResolver {
    fun resolve(
        requestedShape: String?,
        requestedColor: String?,
        name: String,
        index: Int,
        parentColorId: String? = null,
        activeSiblingColors: Set<String> = emptySet()
    ): Pair<AvatarShape, String> {
        val allShapes = AvatarShape.entries
        val allColors = AvatarPalette.presets.map { it.id }

        val normalizedReqShape = requestedShape?.trim()?.takeIf { it.isNotBlank() }?.let { raw ->
            allShapes.firstOrNull { it.id.equals(raw, ignoreCase = true) || it.label.equals(raw, ignoreCase = true) }
        }
        val normalizedReqColor = requestedColor?.trim()?.takeIf { it.isNotBlank() }?.let { raw ->
            AvatarPalette.presets.firstOrNull {
                it.id.equals(raw, ignoreCase = true) || it.label.equals(raw, ignoreCase = true)
            }?.id
        }

        val forbiddenColors = buildSet {
            if (!parentColorId.isNullOrBlank()) add(parentColorId.lowercase())
            activeSiblingColors.forEach { add(it.lowercase()) }
        }

        val seed = abs((name.trim().lowercase() + "#" + index).hashCode())

        val chosenColor = if (normalizedReqColor != null && normalizedReqColor.lowercase() !in forbiddenColors) {
            normalizedReqColor
        } else {
            val startIdx = seed % allColors.size
            (0 until allColors.size)
                .map { offset -> allColors[(startIdx + offset) % allColors.size] }
                .firstOrNull { it.lowercase() !in forbiddenColors }
                ?: allColors[startIdx]
        }

        val chosenShape = normalizedReqShape ?: allShapes[(seed + index) % allShapes.size]
        return chosenShape to chosenColor
    }
}

/**
 * Live registry of subagent sessions keyed by subagentId with `(chatId, runId, subagentId)` routing
 * and persistent identity records so sub-agents remain distinct across recomposition and reopen.
 */
object SubagentSessionBus {

    const val MAX_CONCURRENT_SUBAGENTS = 3

    data class ActivityLine(val round: Int, val text: String, val timestampMs: Long = System.currentTimeMillis())

    data class LiveSubagent(
        val id: String,
        val role: String,
        val missionPrompt: String,      // exact goal/prompt the main agent gave this subagent
        val status: String,             // RUNNING | COMPLETED | WARNING | FAILED
        val name: String = role,
        val shapeId: String = AvatarShape.ROUND.id,
        val colorId: String = "cobalt",
        val parentChatId: String? = null,
        val parentRunId: String? = null,
        val currentRound: Int = 0,
        val maxSteps: Int = 50,
        val startedAtMs: Long = System.currentTimeMillis(),
        val endedAtMs: Long? = null,
        val activity: List<ActivityLine> = emptyList(),
        val result: String? = null
    ) {
        val isRunning: Boolean get() = status == "RUNNING"
    }

    private val _sessions = MutableStateFlow<Map<String, LiveSubagent>>(emptyMap())
    val sessions: StateFlow<Map<String, LiveSubagent>> = _sessions.asStateFlow()

    private val jobs = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()
    private val stopRequested = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    fun attachJob(id: String, job: kotlinx.coroutines.Job) {
        jobs[id] = job
    }

    fun requestStop(id: String): Boolean {
        stopRequested.add(id)
        jobs.remove(id)?.cancel()
        val existed = _sessions.value.containsKey(id)
        if (existed) {
            mutate(id) {
                if (it.isRunning) it.copy(status = "STOPPED", endedAtMs = System.currentTimeMillis(), result = it.result ?: "Stopped by subagent_stop.")
                else it
            }
        }
        return existed
    }

    fun isStopRequested(id: String): Boolean = id in stopRequested

    suspend fun waitFor(id: String, timeoutMs: Long): LiveSubagent? {
        val deadline = System.currentTimeMillis() + timeoutMs.coerceIn(100L, 60_000L)
        while (System.currentTimeMillis() < deadline) {
            val current = _sessions.value[id] ?: return null
            if (!current.isRunning) return current
            kotlinx.coroutines.delay(150L)
        }
        return _sessions.value[id]
    }

    fun start(
        id: String,
        role: String,
        missionPrompt: String,
        maxSteps: Int,
        name: String = role,
        requestedShape: String? = null,
        requestedColor: String? = null,
        parentChatId: String? = null,
        parentRunId: String? = null,
        parentColorId: String? = null,
        siblingIndex: Int = 0
    ): LiveSubagent {
        val existing = _sessions.value[id]
        if (existing != null) return existing

        val activeColors = _sessions.value.values
            .filter { parentChatId == null || it.parentChatId == null || it.parentChatId == parentChatId }
            .filter { it.isRunning || it.parentRunId == parentRunId }
            .map { it.colorId }
            .toSet()

        val (shape, colorId) = SubagentIdentityResolver.resolve(
            requestedShape = requestedShape,
            requestedColor = requestedColor,
            name = name.ifBlank { role },
            index = siblingIndex,
            parentColorId = parentColorId,
            activeSiblingColors = activeColors
        )

        val session = LiveSubagent(
            id = id,
            role = role,
            name = name.ifBlank { role },
            shapeId = shape.id,
            colorId = colorId,
            parentChatId = parentChatId,
            parentRunId = parentRunId,
            missionPrompt = missionPrompt,
            status = "RUNNING",
            maxSteps = maxSteps
        )
        _sessions.value = _sessions.value + (id to session)
        return session
    }

    fun log(id: String, round: Int, text: String) {
        mutate(id) { it.copy(currentRound = round.coerceAtLeast(it.currentRound)) }
        appendLine(id, ActivityLine(round = round, text = text))
    }

    fun finish(id: String, status: String, result: String?) {
        mutate(id) {
            it.copy(status = status, endedAtMs = System.currentTimeMillis(), result = result?.take(6000))
        }
    }

    fun sessionsForChat(chatId: String?): List<LiveSubagent> {
        val all = _sessions.value.values
        return if (chatId.isNullOrBlank()) all.toList()
        else all.filter { it.parentChatId == null || it.parentChatId == chatId }
    }

    fun clear() { _sessions.value = emptyMap() }

    fun runningSessions(): List<LiveSubagent> = _sessions.value.values.filter { it.isRunning }

    private fun appendLine(id: String, line: ActivityLine) {
        mutate(id) { it.copy(activity = it.activity + line) }
    }

    private fun mutate(id: String, transform: (LiveSubagent) -> LiveSubagent) {
        val current = _sessions.value[id] ?: return
        _sessions.value = _sessions.value + (id to transform(current))
    }
}
