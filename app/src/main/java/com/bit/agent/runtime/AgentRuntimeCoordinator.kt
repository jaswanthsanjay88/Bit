package com.bit.agent.runtime

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.ref.WeakReference

/**
 * Information on an action needed (approval or ask_user) that can be answered
 * either in-app via Compose UI or directly from Android notification buttons/quick-reply.
 */
data class AgentPendingAlert(
    val sessionId: String,
    val toolName: String,
    val headline: String,
    val detail: String? = null,
    val isQuestion: Boolean = false,
    val options: List<String> = emptyList(),
    val timestamp: Long = System.currentTimeMillis()
)

/**
 * Thread-safe runtime bridge between ChatViewModel / AgentLoop, BitAgentService,
 * and AgentNotificationActionReceiver.
 */
object AgentRuntimeCoordinator {

    private val _isAgentRunning = MutableStateFlow(false)
    val isAgentRunning: StateFlow<Boolean> = _isAgentRunning.asStateFlow()

    private val _activeStatusText = MutableStateFlow("Idle")
    val activeStatusText: StateFlow<String> = _activeStatusText.asStateFlow()

    private val _pendingAlert = MutableStateFlow<AgentPendingAlert?>(null)
    val pendingAlert: StateFlow<AgentPendingAlert?> = _pendingAlert.asStateFlow()

    // Callbacks registered by active ChatViewModel
    @Volatile
    private var approveCallback: ((rememberForSession: Boolean) -> Unit)? = null
    @Volatile
    private var denyCallback: (() -> Unit)? = null
    @Volatile
    private var answerCallback: ((answer: String) -> Unit)? = null
    @Volatile
    private var stopCallback: (() -> Unit)? = null

    fun registerListeners(
        onApprove: (rememberForSession: Boolean) -> Unit,
        onDeny: () -> Unit,
        onAnswer: (answer: String) -> Unit,
        onStop: () -> Unit
    ) {
        approveCallback = onApprove
        denyCallback = onDeny
        answerCallback = onAnswer
        stopCallback = onStop
    }

    fun unregisterListeners() {
        approveCallback = null
        denyCallback = null
        answerCallback = null
        stopCallback = null
    }

    fun setRunning(running: Boolean, status: String = if (running) "Running..." else "Idle") {
        _isAgentRunning.value = running
        _activeStatusText.value = status
        if (!running) {
            _pendingAlert.value = null
        }
    }

    fun updateStatus(status: String) {
        _activeStatusText.value = status
    }

    fun setPendingAlert(alert: AgentPendingAlert?) {
        _pendingAlert.value = alert
    }

    fun clearPendingAlert() {
        _pendingAlert.value = null
    }

    // Direct invocation by notification action receivers
    fun handleApprove(rememberForSession: Boolean) {
        approveCallback?.invoke(rememberForSession)
        clearPendingAlert()
    }

    fun handleDeny() {
        denyCallback?.invoke()
        clearPendingAlert()
    }

    fun handleAnswer(answer: String) {
        answerCallback?.invoke(answer)
        clearPendingAlert()
    }

    fun handleStop() {
        if (!_isAgentRunning.value) return
        stopCallback?.invoke()
        setRunning(false, "Stopped")
        clearPendingAlert()
    }
}
