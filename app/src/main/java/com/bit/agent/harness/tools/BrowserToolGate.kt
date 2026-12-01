package com.bit.agent.harness.tools

import com.bit.agent.harness.model.ToolObservation

/**
 * Tracks browser UI preview requests for chat/UI state.
 * Headless background WebView inspection (`BitBrowserEngine`) is always available
 * without blocking tool calls or requiring manual prompt unlocks (matching AndroidHarness).
 */
object BrowserToolGate {

    @Volatile
    var userRequestedBrowser: Boolean = false

    /**
     * Headless WebView tools run silently in background without gating errors.
     */
    fun checkGate(): ToolObservation? = null

    /**
     * Inspects prompt text to see if the user explicitly requested opening/viewing the browser UI.
     */
    fun evaluatePromptIntent(prompt: String): Boolean {
        val p = prompt.lowercase()
        return p.contains("browser") ||
            p.contains("screenshot") ||
            p.contains("open preview") ||
            p.contains("web preview") ||
            p.contains("preview page") ||
            p.contains("preview site") ||
            p.contains("view in browser") ||
            p.contains("open in browser") ||
            p.contains("take a screenshot") ||
            p.contains("check the page") ||
            p.contains("show preview") ||
            p.contains("preview website") ||
            p.contains("open web")
    }

    fun resetForTurn(prompt: String) {
        userRequestedBrowser = evaluatePromptIntent(prompt)
    }
}
