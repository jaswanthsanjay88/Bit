package com.bit.agent.runtime

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Information on an action needed (approval or ask_user) that can be answered
 * either in-app via Compose UI or directly from Android notification buttons/quick-reply.
 */
data class AgentPendingAlert(
    val sessionId: String,
    val toolName: String,
    val headline: String,
    val detail: String? = null,
    val chatTitle: String? = null,
    val isQuestion: Boolean = false,
    val options: List<String> = emptyList(),
    val timestamp: Long = System.currentTimeMillis()
)

/**
 * Thread-safe runtime bridge between ChatViewModel / AgentLoop, BitAgentService,
 * NotificationHelper, and AgentNotificationActionReceiver.
 */
object AgentRuntimeCoordinator {

    private val _isAgentRunning = MutableStateFlow(false)
    val isAgentRunning: StateFlow<Boolean> = _isAgentRunning.asStateFlow()

    private val _activeStatusText = MutableStateFlow("Idle")
    val activeStatusText: StateFlow<String> = _activeStatusText.asStateFlow()

    private val _pendingAlert = MutableStateFlow<AgentPendingAlert?>(null)
    val pendingAlert: StateFlow<AgentPendingAlert?> = _pendingAlert.asStateFlow()

    @Volatile
    var isAppForeground: Boolean = true
        private set

    @Volatile
    var visibleChatId: String? = null
        private set

    // Callbacks registered by active ChatViewModel (chat-targeted when sessionId is passed)
    @Volatile
    private var approveCallback: ((rememberForSession: Boolean, targetChatId: String?) -> Unit)? = null
    @Volatile
    private var denyCallback: ((targetChatId: String?) -> Unit)? = null
    @Volatile
    private var answerCallback: ((answer: String, targetChatId: String?) -> Unit)? = null
    @Volatile
    private var stopCallback: ((targetChatId: String?) -> Unit)? = null

    fun setForegroundVisibility(foreground: Boolean) {
        isAppForeground = foreground
    }

    fun setVisibleChat(chatId: String?) {
        visibleChatId = chatId
    }

    /**
     * Suppresses OS notifications while the user is actively looking at that exact chat
     * in the foreground. Alerts for backgrounded app or non-visible chats (including when
     * user is on draft/home/settings with no visible chat) still notify.
     */
    fun shouldNotifyForChat(chatId: String?): Boolean {
        if (chatId.isNullOrBlank()) return false
        if (!isAppForeground) return true
        val visible = visibleChatId
        if (visible.isNullOrBlank()) return true
        return visible != chatId
    }

    fun registerListeners(
        onApprove: (rememberForSession: Boolean) -> Unit,
        onDeny: () -> Unit,
        onAnswer: (answer: String) -> Unit,
        onStop: () -> Unit
    ) {
        approveCallback = { remember, _ -> onApprove(remember) }
        denyCallback = { _ -> onDeny() }
        answerCallback = { answer, _ -> onAnswer(answer) }
        stopCallback = { _ -> onStop() }
    }

    fun registerChatListeners(
        onApprove: (rememberForSession: Boolean, targetChatId: String?) -> Unit,
        onDeny: (targetChatId: String?) -> Unit,
        onAnswer: (answer: String, targetChatId: String?) -> Unit,
        onStop: (targetChatId: String?) -> Unit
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
    fun handleApprove(rememberForSession: Boolean, targetChatId: String? = null) {
        approveCallback?.invoke(rememberForSession, targetChatId)
        if (targetChatId == null || _pendingAlert.value?.sessionId == targetChatId) {
            clearPendingAlert()
        }
    }

    fun handleDeny(targetChatId: String? = null) {
        denyCallback?.invoke(targetChatId)
        if (targetChatId == null || _pendingAlert.value?.sessionId == targetChatId) {
            clearPendingAlert()
        }
    }

    fun handleAnswer(answer: String, targetChatId: String? = null) {
        answerCallback?.invoke(answer, targetChatId)
        if (targetChatId == null || _pendingAlert.value?.sessionId == targetChatId) {
            clearPendingAlert()
        }
    }

    fun handleStop(targetChatId: String? = null) {
        if (!_isAgentRunning.value && targetChatId == null) return
        stopCallback?.invoke(targetChatId)
        if (targetChatId == null || _pendingAlert.value?.sessionId == targetChatId) {
            if (targetChatId == null) setRunning(false, "Stopped")
            clearPendingAlert()
        }
    }
}
