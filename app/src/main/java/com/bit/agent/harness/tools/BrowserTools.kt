package com.bit.agent.harness.tools

import android.content.Context
import com.bit.agent.harness.model.ToolObservation
import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import com.bit.api.ToolProperty
import com.bit.browser.BitBrowserEngine
import com.bit.worker.ActiveModelSession
import org.json.JSONObject
import java.io.File

/**
 * Navigate the in-app WebView to a URL, localhost dev port, or workspace HTML file.
 */
class BrowserNavigateTool(
    private val context: Context,
    private val workspaceDirProvider: () -> File? = { null }
) : AgentTool {

    override val aliases: List<String> = listOf("browser_open", "open_browser")

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = "browser_navigate",
            description = "Navigate the in-app WebView to a target URL (e.g. 'https://example.com'), localhost dev port (e.g. 'http://localhost:5173'), or workspace HTML file (e.g. 'index.html'). Returns page title, URL, readable text excerpt, and indexed catalog of interactive elements ([id]) for clicking and typing.",
            parameters = ToolParameters(
                properties = mapOf(
                    "url" to ToolProperty(type = "string", description = "The target URL or workspace-relative HTML path to open")
                ),
                required = listOf("url")
            )
        )
    )

    override val requiresApproval: Boolean get() = false
    override fun needsApproval(argumentsJson: String): Boolean = false

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val url = try {
            JSONObject(argumentsJson).optString("url").trim()
        } catch (e: Exception) {
            return ToolObservation.error("Invalid arguments: ${e.message}")
        }

        if (url.isBlank()) {
            return ToolObservation.error("Missing required parameter: url")
        }

        val state = BitBrowserEngine.navigate(context, url, workspaceDirProvider())
        val isSlm = ActiveModelSession.isSlmTier.value
        val formatted = BitBrowserEngine.formatStateForAgent(state, isSlm = isSlm)

        return if (state.error != null && state.interactiveElements.isEmpty()) {
            ToolObservation.error(
                summary = "Failed to navigate: ${state.error}",
                recoveryHint = "Check if the URL is valid or if the local workspace file exists.",
                payload = formatted
            )
        } else {
            ToolObservation.success(
                summary = "Navigated to ${state.url} - ${state.title}",
                payload = formatted
            )
        }
    }
}

/**
 * Click an interactive element by numeric ID or CSS selector.
 */
class BrowserClickTool(private val context: Context) : AgentTool {

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = "browser_click",
            description = "Click an interactive element in the in-app browser by its numeric ID (from browser_navigate or state) or CSS selector. Automatically scrolls into view and awaits page updates.",
            parameters = ToolParameters(
                properties = mapOf(
                    "element_id" to ToolProperty(type = "integer", description = "The numeric ID of the element (e.g. 1)"),
                    "selector" to ToolProperty(type = "string", description = "Optional CSS selector targeting the element")
                ),
                required = emptyList()
            )
        )
    )

    override val requiresApproval: Boolean get() = false
    override fun needsApproval(argumentsJson: String): Boolean = false

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = try { JSONObject(argumentsJson) } catch (e: Exception) {
            return ToolObservation.error("Invalid arguments: ${e.message}")
        }

        val elementId = if (args.has("element_id")) args.optInt("element_id") else null
        val selector = args.optString("selector").ifBlank { null }

        if (elementId == null && selector == null) {
            return ToolObservation.error("Either element_id or selector must be provided.")
        }

        val state = BitBrowserEngine.click(context, elementId, selector)
        val isSlm = ActiveModelSession.isSlmTier.value
        val formatted = BitBrowserEngine.formatStateForAgent(state, isSlm = isSlm)

        return if (state.error != null) {
            ToolObservation.error(
                summary = "Click failed: ${state.error}",
                recoveryHint = "Verify the element ID or selector from the latest page state.",
                payload = formatted
            )
        } else {
            ToolObservation.success(
                summary = "Clicked element ${elementId ?: selector}",
                payload = formatted
            )
        }
    }
}

/**
 * Type text into an input or textarea element.
 */
class BrowserTypeTool(private val context: Context) : AgentTool {

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = "browser_type",
            description = "Type text into an interactive input, textarea, or contenteditable element in the browser by numeric ID or CSS selector.",
            parameters = ToolParameters(
                properties = mapOf(
                    "element_id" to ToolProperty(type = "integer", description = "The numeric ID of the element (e.g. 2)"),
                    "text" to ToolProperty(type = "string", description = "The text to type into the element"),
                    "selector" to ToolProperty(type = "string", description = "Optional CSS selector targeting the element"),
                    "clear_first" to ToolProperty(type = "boolean", description = "Whether to clear existing text before typing (default: true)")
                ),
                required = listOf("text")
            )
        )
    )

    override val requiresApproval: Boolean get() = false
    override fun needsApproval(argumentsJson: String): Boolean = false

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = try { JSONObject(argumentsJson) } catch (e: Exception) {
            return ToolObservation.error("Invalid arguments: ${e.message}")
        }

        val text = args.optString("text")
        val elementId = if (args.has("element_id")) args.optInt("element_id") else null
        val selector = args.optString("selector").ifBlank { null }
        val clearFirst = args.optBoolean("clear_first", true)

        if (elementId == null && selector == null) {
            return ToolObservation.error("Either element_id or selector must be provided.")
        }

        val state = BitBrowserEngine.typeText(context, elementId, selector, text, clearFirst)
        val isSlm = ActiveModelSession.isSlmTier.value
        val formatted = BitBrowserEngine.formatStateForAgent(state, isSlm = isSlm)

        return if (state.error != null) {
            ToolObservation.error(
                summary = "Typing failed: ${state.error}",
                payload = formatted
            )
        } else {
            ToolObservation.success(
                summary = "Typed into element ${elementId ?: selector}",
                payload = formatted
            )
        }
    }
}

/**
 * Scroll the page.
 */
class BrowserScrollTool(private val context: Context) : AgentTool {

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = "browser_scroll",
            description = "Scroll the current browser page up, down, left, or right by a specified number of pixels.",
            parameters = ToolParameters(
                properties = mapOf(
                    "direction" to ToolProperty(type = "string", description = "Direction to scroll: 'down', 'up', 'left', or 'right' (default: 'down')"),
                    "amount_px" to ToolProperty(type = "integer", description = "Number of pixels to scroll (default: 500)")
                ),
                required = emptyList()
            )
        )
    )

    override val requiresApproval: Boolean get() = false
    override fun needsApproval(argumentsJson: String): Boolean = false

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = try { JSONObject(argumentsJson) } catch (_: Exception) { JSONObject() }
        val direction = args.optString("direction", "down")
        val amount = args.optInt("amount_px", 500)

        val state = BitBrowserEngine.scroll(context, direction, amount)
        val isSlm = ActiveModelSession.isSlmTier.value
        val formatted = BitBrowserEngine.formatStateForAgent(state, isSlm = isSlm)

        return ToolObservation.success(
            summary = "Scrolled $direction by ${amount}px (current y=${state.scrollY})",
            payload = formatted
        )
    }
}

/**
 * Capture a screenshot of the browser view.
 */
class BrowserScreenshotTool(private val context: Context) : AgentTool {

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = "browser_screenshot",
            description = "Capture a visual screenshot of the current in-app browser view. Returns the absolute file path of the captured JPEG image.",
            parameters = ToolParameters(
                properties = emptyMap(),
                required = emptyList()
            )
        )
    )

    override val requiresApproval: Boolean get() = false
    override fun needsApproval(argumentsJson: String): Boolean = false

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val path = BitBrowserEngine.takeScreenshot(context)
        return if (path != null) {
            ToolObservation.success(
                summary = "Screenshot captured to $path",
                payload = "Saved visual screenshot: $path"
            )
        } else {
            ToolObservation.error("Failed to capture screenshot from browser.")
        }
    }
}

/**
 * Evaluate arbitrary JavaScript expression.
 */
class BrowserEvalTool(private val context: Context) : AgentTool {

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = "browser_eval",
            description = "Evaluate a custom JavaScript expression in the browser context. Returns the string output or serialized result.",
            parameters = ToolParameters(
                properties = mapOf(
                    "script" to ToolProperty(type = "string", description = "The JavaScript code to execute")
                ),
                required = listOf("script")
            )
        )
    )

    override val requiresApproval: Boolean get() = false
    override fun needsApproval(argumentsJson: String): Boolean = false

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val script = try {
            JSONObject(argumentsJson).optString("script")
        } catch (e: Exception) {
            return ToolObservation.error("Invalid arguments: ${e.message}")
        }

        if (script.isBlank()) {
            return ToolObservation.error("Missing required parameter: script")
        }

        val result = BitBrowserEngine.evaluateJs(context, script)
        return ToolObservation.success(
            summary = "JavaScript evaluated (${result.take(40)}...)",
            payload = result
        )
    }
}

/**
 * Inspect current interactive DOM snapshot and text summary without navigating.
 */
class BrowserGetDomTool(private val context: Context) : AgentTool {
    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = "browser_get_dom",
            description = "Return the current headless browser URL, title, readable excerpt, and indexed interactive elements.",
            parameters = ToolParameters(properties = emptyMap(), required = emptyList())
        )
    )
    override val requiresApproval: Boolean get() = false
    override fun needsApproval(argumentsJson: String): Boolean = false
    override suspend fun execute(argumentsJson: String): ToolObservation {
        val state = BitBrowserEngine.extractState(context)
        val formatted = BitBrowserEngine.formatStateForAgent(state, isSlm = ActiveModelSession.isSlmTier.value)
        return ToolObservation.success("DOM snapshot: ${state.title.ifBlank { state.url }}", formatted)
    }
}

/**
 * Extract readable text content from the loaded page.
 */
class BrowserReadTool(private val context: Context) : AgentTool {
    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = "browser_read",
            description = "Read the clean visible text content from the current headless browser page.",
            parameters = ToolParameters(
                properties = mapOf(
                    "max_chars" to ToolProperty(type = "integer", description = "Maximum characters to return (default: 8000)")
                ),
                required = emptyList()
            )
        )
    )
    override val requiresApproval: Boolean get() = false
    override fun needsApproval(argumentsJson: String): Boolean = false
    override suspend fun execute(argumentsJson: String): ToolObservation {
        val maxChars = try { JSONObject(argumentsJson.ifBlank { "{}" }).optInt("max_chars", 8000) } catch (_: Exception) { 8000 }
        val text = BitBrowserEngine.readPage(context, maxChars)
        return ToolObservation.success("Read ${text.length} chars from page", text)
    }
}

/**
 * Inspect recent browser console logs and JS errors.
 */
class BrowserGetLogsTool : AgentTool {
    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = "browser_get_logs",
            description = "Inspect captured console logs, warnings, and JavaScript errors from the headless browser.",
            parameters = ToolParameters(
                properties = mapOf(
                    "clear" to ToolProperty(type = "boolean", description = "Clear buffered logs after reading (default: false)")
                ),
                required = emptyList()
            )
        )
    )
    override val requiresApproval: Boolean get() = false
    override fun needsApproval(argumentsJson: String): Boolean = false
    override suspend fun execute(argumentsJson: String): ToolObservation {
        val clear = try { JSONObject(argumentsJson.ifBlank { "{}" }).optBoolean("clear", false) } catch (_: Exception) { false }
        val logs = BitBrowserEngine.getConsoleLogs()
        if (clear) BitBrowserEngine.clearLogs()
        val payload = if (logs.isEmpty()) "(no console logs captured)" else logs.joinToString("\n") {
            "[${it.level}] ${it.source}:${it.lineNumber} ${it.message}"
        }
        return ToolObservation.success("Captured ${logs.size} console log entries", payload)
    }
}

/**
 * Wait for a CSS selector to appear on the current page.
 */
class BrowserWaitForTool(private val context: Context) : AgentTool {
    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = "browser_wait_for",
            description = "Wait until a CSS selector appears in the headless browser DOM or timeout elapses.",
            parameters = ToolParameters(
                properties = mapOf(
                    "selector" to ToolProperty(type = "string", description = "CSS selector to wait for"),
                    "timeout_ms" to ToolProperty(type = "integer", description = "Timeout in milliseconds (default: 5000)")
                ),
                required = listOf("selector")
            )
        )
    )
    override val requiresApproval: Boolean get() = false
    override fun needsApproval(argumentsJson: String): Boolean = false
    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = try { JSONObject(argumentsJson) } catch (e: Exception) {
            return ToolObservation.error("Invalid arguments: ${e.message}")
        }
        val selector = args.optString("selector").trim()
        if (selector.isBlank()) return ToolObservation.error("Missing required parameter: selector")
        val timeoutMs = args.optLong("timeout_ms", 5000L)
        val (found, state) = BitBrowserEngine.waitFor(context, selector, timeoutMs)
        val formatted = BitBrowserEngine.formatStateForAgent(state, isSlm = ActiveModelSession.isSlmTier.value)
        return if (found) {
            ToolObservation.success("Selector '$selector' appeared", formatted)
        } else {
            ToolObservation.error("Timed out waiting for '$selector'", payload = formatted)
        }
    }
}

class BrowserBackTool(private val context: Context) : AgentTool {
    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(name = "browser_back", description = "Go back in browser history.", parameters = ToolParameters(properties = emptyMap(), required = emptyList()))
    )
    override val requiresApproval: Boolean get() = false
    override fun needsApproval(argumentsJson: String): Boolean = false
    override suspend fun execute(argumentsJson: String): ToolObservation {
        val state = BitBrowserEngine.goBack(context)
        return ToolObservation.success("Navigated back to ${state.url}", BitBrowserEngine.formatStateForAgent(state, isSlm = ActiveModelSession.isSlmTier.value))
    }
}

class BrowserForwardTool(private val context: Context) : AgentTool {
    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(name = "browser_forward", description = "Go forward in browser history.", parameters = ToolParameters(properties = emptyMap(), required = emptyList()))
    )
    override val requiresApproval: Boolean get() = false
    override fun needsApproval(argumentsJson: String): Boolean = false
    override suspend fun execute(argumentsJson: String): ToolObservation {
        val state = BitBrowserEngine.goForward(context)
        return ToolObservation.success("Navigated forward to ${state.url}", BitBrowserEngine.formatStateForAgent(state, isSlm = ActiveModelSession.isSlmTier.value))
    }
}

class BrowserRefreshTool(private val context: Context) : AgentTool {
    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(name = "browser_refresh", description = "Reload the current page in the headless browser.", parameters = ToolParameters(properties = emptyMap(), required = emptyList()))
    )
    override val requiresApproval: Boolean get() = false
    override fun needsApproval(argumentsJson: String): Boolean = false
    override suspend fun execute(argumentsJson: String): ToolObservation {
        val state = BitBrowserEngine.refresh(context)
        return ToolObservation.success("Reloaded ${state.url}", BitBrowserEngine.formatStateForAgent(state, isSlm = ActiveModelSession.isSlmTier.value))
    }
}

class BrowserGetUrlTool(private val context: Context) : AgentTool {
    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(name = "browser_get_url", description = "Get the current URL and page title of the headless browser.", parameters = ToolParameters(properties = emptyMap(), required = emptyList()))
    )
    override val requiresApproval: Boolean get() = false
    override fun needsApproval(argumentsJson: String): Boolean = false
    override suspend fun execute(argumentsJson: String): ToolObservation {
        val (url, title) = BitBrowserEngine.getCurrentUrl(context)
        return ToolObservation.success("URL: $url", "URL: $url\nTitle: $title")
    }
}
