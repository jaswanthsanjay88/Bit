package com.bit.plugins

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bit.browser.BitBrowserEngine
import com.bit.global.Standards
import com.bit.models.plugins.PluginInfo
import com.bit.plugins.api.SuperPlugin
import com.bit.repo.WorkspaceRepository
import com.bit.workspace.WorkspacePaths
import com.dark.gguf_lib.toolcalling.ToolCall
import com.dark.gguf_lib.toolcalling.ToolDefinitionBuilder
import org.json.JSONObject
import java.io.File

/**
 * SuperPlugin implementation exposing WebView Browser automation to GGUF tool-calling models.
 */
class BrowserPlugin(
    private val context: Context,
    private val workspaceRepository: WorkspaceRepository? = null
) : SuperPlugin {

    companion object {
        const val PLUGIN_NAME = "In-App Browser"
        const val TOOL_NAVIGATE = "browser_navigate"
        const val TOOL_CLICK = "browser_click"
        const val TOOL_TYPE = "browser_type"
        const val TOOL_SCROLL = "browser_scroll"
        const val TOOL_SCREENSHOT = "browser_screenshot"
        const val TOOL_EVAL = "browser_eval"
    }

    override fun getPluginInfo(): PluginInfo {
        return PluginInfo(
            name = PLUGIN_NAME,
            description = "Sandboxed in-app WebView browser automation with element tagging and inspection",
            author = "BIT",
            version = "1.0.0",
            toolDefinitionBuilder = listOf(
                ToolDefinitionBuilder(
                    TOOL_NAVIGATE,
                    "Navigate the in-app browser to a URL, localhost dev port, or workspace HTML file"
                )
                    .stringParam("url", "Target URL or workspace HTML path", required = true),

                ToolDefinitionBuilder(
                    TOOL_CLICK,
                    "Click an interactive element in the browser by numeric id or selector"
                )
                    .numberParam("element_id", "Numeric element ID from page state", required = false)
                    .stringParam("selector", "Optional CSS selector", required = false),

                ToolDefinitionBuilder(
                    TOOL_TYPE,
                    "Type text into an input or textarea element by numeric id"
                )
                    .numberParam("element_id", "Numeric element ID", required = false)
                    .stringParam("text", "Text to type", required = true)
                    .stringParam("selector", "Optional CSS selector", required = false)
                    .booleanParam("clear_first", "Clear existing text before typing", required = false),

                ToolDefinitionBuilder(
                    TOOL_SCROLL,
                    "Scroll the browser page"
                )
                    .stringParam("direction", "up, down, left, right", required = false)
                    .numberParam("amount_px", "Pixels to scroll", required = false),

                ToolDefinitionBuilder(
                    TOOL_SCREENSHOT,
                    "Capture a visual screenshot of the current browser page"
                ),

                ToolDefinitionBuilder(
                    TOOL_EVAL,
                    "Evaluate custom JavaScript in the browser console"
                )
                    .stringParam("script", "JavaScript expression to evaluate", required = true)
            )
        )
    }

    override suspend fun executeTool(toolCall: ToolCall): Result<Any> {
        val args = toolCall.arguments
        val workspaceDir = try {
            com.bit.agent.harness.tools.getActiveWorkspaceRoot(context) ?: WorkspacePaths.root(context)
        } catch (_: Exception) {
            null
        }

        return try {
            when (toolCall.name) {
                TOOL_NAVIGATE -> {
                    val url = args.optString("url").trim()
                    if (url.isBlank()) return Result.failure(IllegalArgumentException("url is required"))
                    val state = BitBrowserEngine.navigate(context, url, workspaceDir)
                    Result.success(BitBrowserEngine.formatStateForAgent(state, isSlm = true))
                }
                TOOL_CLICK -> {
                    val elementId = if (args.has("element_id")) args.optInt("element_id") else null
                    val selector = args.optString("selector").ifBlank { null }
                    val state = BitBrowserEngine.click(context, elementId, selector)
                    Result.success(BitBrowserEngine.formatStateForAgent(state, isSlm = true))
                }
                TOOL_TYPE -> {
                    val elementId = if (args.has("element_id")) args.optInt("element_id") else null
                    val selector = args.optString("selector").ifBlank { null }
                    val text = args.optString("text")
                    val clearFirst = args.optBoolean("clear_first", true)
                    val state = BitBrowserEngine.typeText(context, elementId, selector, text, clearFirst)
                    Result.success(BitBrowserEngine.formatStateForAgent(state, isSlm = true))
                }
                TOOL_SCROLL -> {
                    val direction = args.optString("direction", "down")
                    val amount = args.optInt("amount_px", 500)
                    val state = BitBrowserEngine.scroll(context, direction, amount)
                    Result.success(BitBrowserEngine.formatStateForAgent(state, isSlm = true))
                }
                TOOL_SCREENSHOT -> {
                    val path = BitBrowserEngine.takeScreenshot(context)
                        ?: return Result.failure(IllegalStateException("Screenshot failed"))
                    Result.success(path)
                }
                TOOL_EVAL -> {
                    val script = args.optString("script")
                    val result = BitBrowserEngine.evaluateJs(context, script)
                    Result.success(result)
                }
                else -> Result.failure(IllegalArgumentException("Unknown tool: ${toolCall.name}"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override fun serializeResult(data: Any): String {
        return when (data) {
            is String -> data
            else -> data.toString()
        }
    }

    @Composable
    override fun ToolCallUI() {
        // Dynamic in-chat presentation rendered via ToolResultPresenter
    }

    @Composable
    override fun CacheToolUI(data: JSONObject) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            shape = RoundedCornerShape(Standards.RadiusSm),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Browser Action",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold, fontSize = 11.sp),
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = data.toString().take(200),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
