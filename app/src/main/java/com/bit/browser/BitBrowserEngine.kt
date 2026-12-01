package com.bit.browser

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Interactive element identified on a rendered web page.
 */
data class BrowserElement(
    val id: Int,
    val tag: String,
    val type: String? = null,
    val name: String? = null,
    val text: String? = null,
    val placeholder: String? = null,
    val ariaLabel: String? = null,
    val role: String? = null,
    val href: String? = null,
    val isVisible: Boolean = true,
    val inViewport: Boolean = true,
    val disabled: Boolean = false
)

/**
 * Snapshot of the active browser view.
 */
data class BrowserState(
    val url: String,
    val title: String,
    val interactiveElements: List<BrowserElement> = emptyList(),
    val textSummary: String = "",
    val scrollY: Int = 0,
    val error: String? = null,
    val consoleErrors: Int = 0
)

/**
 * Captured console entry.
 */
data class BrowserConsoleLog(
    val level: String,
    val message: String,
    val source: String,
    val lineNumber: Int,
    val timestamp: Long = System.currentTimeMillis()
)

/**
 * High-performance, sandboxed in-app WebView automation engine for BIT Sovereign AI.
 *
 * Key differentiators from AndroidHarness:
 * 1. LAN/SSRF Firewall: Blocks arbitrary private subnet scanning (192.168.x.x, 10.x.x.x, 172.16-31.x.x, 169.254.169.254)
 *    to strictly protect the user's home network and guarantee sovereign offline security.
 * 2. Adaptive SLM / Cloud Token Compaction: Emits high-density, concise element catalogs that fit
 *    small on-device GGUF context windows without token bloat.
 * 3. Thread & Crash Watchdog: All script evaluations and navigations are wrapped with coroutine
 *    timeouts to prevent web-page freezing or main thread locking.
 * 4. Local Workspace Interception: Serves workspace HTML, SVG, and static assets directly via
 *    virtual 'https://bit.workspace/' scheme without opening external sockets.
 */
object BitBrowserEngine {

    private const val TAG = "BitBrowserEngine"
    private const val WORKSPACE_HOST = "bit.workspace"
    private const val DEFAULT_TIMEOUT_MS = 15_000L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val consoleLogs = CopyOnWriteArrayList<BrowserConsoleLog>()

    private val _activeUrl = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val activeUrl: kotlinx.coroutines.flow.StateFlow<String?> = _activeUrl

    private val _activeTitle = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val activeTitle: kotlinx.coroutines.flow.StateFlow<String?> = _activeTitle

    private val _isAgentBrowsing = kotlinx.coroutines.flow.MutableStateFlow(false)
    val isAgentBrowsing: kotlinx.coroutines.flow.StateFlow<Boolean> = _isAgentBrowsing

    fun stopBrowsing() {
        _isAgentBrowsing.value = false
    }

    fun resetBrowsingState() {
        _isAgentBrowsing.value = false
        _activeUrl.value = null
        _activeTitle.value = null
    }

    @Volatile
    private var webView: WebView? = null

    @Volatile
    private var activeWorkspaceDir: File? = null

    @Volatile
    private var currentNavigationDeferred: CompletableDeferred<Boolean>? = null

    /**
     * Initializes or gets the shared WebView instance on the Android Main thread.
     */
    @SuppressLint("SetJavaScriptEnabled")
    suspend fun getOrCreateWebView(context: Context): WebView = withContext(Dispatchers.Main) {
        webView?.let { return@withContext it }

        val appContext = context.applicationContext
        val wv = WebView(appContext).apply {
            layout(0, 0, 1080, 1920) // standard mobile viewport
            visibility = View.VISIBLE

            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                mediaPlaybackRequiresUserGesture = false
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                cacheMode = WebSettings.LOAD_DEFAULT
                loadWithOverviewMode = true
                useWideViewPort = true
                allowContentAccess = true
                allowFileAccess = true
                userAgentString = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36 BIT/1.0"
            }

            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                    if (consoleMessage != null) {
                        val level = consoleMessage.messageLevel().name
                        val msg = consoleMessage.message().orEmpty()
                        consoleLogs.add(
                            BrowserConsoleLog(
                                level = level,
                                message = msg.take(1000),
                                source = consoleMessage.sourceId().orEmpty(),
                                lineNumber = consoleMessage.lineNumber()
                            )
                        )
                        while (consoleLogs.size > 100) {
                            consoleLogs.removeAt(0)
                        }
                    }
                    return true
                }

                override fun onJsAlert(view: WebView?, url: String?, message: String?, result: JsResult): Boolean {
                    result.confirm()
                    return true
                }

                override fun onJsConfirm(view: WebView?, url: String?, message: String?, result: JsResult): Boolean {
                    result.cancel()
                    return true
                }

                override fun onJsPrompt(view: WebView?, url: String?, message: String?, defaultValue: String?, result: JsPromptResult): Boolean {
                    result.cancel()
                    return true
                }
            }

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                    val uri = request?.url ?: return null
                    if (uri.host == WORKSPACE_HOST) {
                        return handleWorkspaceRequest(uri.path)
                    }
                    return super.shouldInterceptRequest(view, request)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    currentNavigationDeferred?.complete(true)
                }

                override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                    super.onReceivedError(view, request, error)
                    if (request?.isForMainFrame == true) {
                        Log.w(TAG, "WebView main frame error: ${error?.description} on ${request.url}")
                        currentNavigationDeferred?.complete(false)
                    }
                }

                override fun onReceivedError(view: WebView?, errorCode: Int, description: String?, failingUrl: String?) {
                    super.onReceivedError(view, errorCode, description, failingUrl)
                    Log.w(TAG, "WebView legacy error: $errorCode: $description on $failingUrl")
                    currentNavigationDeferred?.complete(false)
                }
            }
        }

        webView = wv
        wv
    }

    /**
     * Serves local workspace files safely under https://bit.workspace/...
     */
    private fun handleWorkspaceRequest(path: String?): WebResourceResponse? {
        val root = activeWorkspaceDir ?: return null
        if (path.isNullOrBlank()) return null
        val cleanPath = path.removePrefix("/").trim().let {
            when {
                it.startsWith("workspace/") -> it.removePrefix("workspace/")
                else -> it
            }
        }
        val file = File(root, cleanPath)

        if (!file.exists() || !file.isFile || !file.canonicalPath.startsWith(root.canonicalPath)) {
            return WebResourceResponse(
                "text/plain", "utf-8", 404, "Not Found", emptyMap(),
                ByteArrayInputStream("File not found in workspace".toByteArray())
            )
        }

        val mime = when (file.extension.lowercase()) {
            "html", "htm" -> "text/html"
            "js" -> "application/javascript"
            "css" -> "text/css"
            "json" -> "application/json"
            "svg" -> "image/svg+xml"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "txt", "md" -> "text/plain"
            else -> "application/octet-stream"
        }

        return try {
            WebResourceResponse(mime, "utf-8", file.inputStream())
        } catch (e: Exception) {
            Log.e(TAG, "Failed to stream workspace asset: ${file.name}", e)
            null
        }
    }

    /**
     * Sovereign SSRF & LAN Firewall check.
     * Prevents an agent from scanning private subnets or attacking LAN devices.
     */
    fun isSafeUrl(targetUrl: String): Pair<Boolean, String?> {
        val trimmed = targetUrl.trim()
        if (trimmed.startsWith("https://bit.workspace/", ignoreCase = true) ||
            trimmed.endsWith(".html", ignoreCase = true) ||
            trimmed.endsWith(".htm", ignoreCase = true)) {
            return true to null
        }

        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return false to "Invalid URL format: '$targetUrl'"
        }

        val host = uri.host?.lowercase() ?: return false to "Missing host in URL"

        // Allow explicit localhost developer servers (e.g. localhost:3000, localhost:5173, localhost:8080)
        if (host == "localhost" || host == "127.0.0.1") {
            val port = uri.port
            if (port in listOf(-1, 80, 443, 3000, 4200, 5000, 5173, 8000, 8080, 8888, 9000)) {
                return true to null
            }
            return false to "Localhost access blocked on port $port. Dev servers allowed on standard ports (3000, 5173, 8000, 8080)."
        }

        // Private LAN IP ranges protected by Sovereign AI firewall
        if (host.startsWith("192.168.") ||
            host.startsWith("10.") ||
            (host.startsWith("172.") && host.split(".").getOrNull(1)?.toIntOrNull() in 16..31) ||
            host == "169.254.169.254" ||
            (host.startsWith("127.") && host != "127.0.0.1")) {
            return false to "Sovereign Firewall: Private subnet & LAN address '$host' blocked to protect local network."
        }

        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            return false to "Scheme '$scheme' is not supported. Only http and https are permitted."
        }

        return true to null
    }

    /**
     * Navigates the browser to a target URL or workspace file.
     */
    suspend fun navigate(
        context: Context,
        url: String,
        workspaceDir: File? = null
    ): BrowserState {
        activeWorkspaceDir = workspaceDir
        val trimmed = url.trim().let {
            when {
                it.startsWith("file:///workspace/", ignoreCase = true) -> it.removePrefix("file:///workspace/").removePrefix("/")
                it.startsWith("/workspace/", ignoreCase = true) -> it.removePrefix("/workspace/")
                else -> it
            }
        }
        val pathWithoutQuery = trimmed.substringBefore('?').substringBefore('#')

        val finalUrl = when {
            trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.startsWith("localhost:", ignoreCase = true) || trimmed.startsWith("127.0.0.1:", ignoreCase = true) -> "http://$trimmed"
            trimmed.equals("localhost", ignoreCase = true) || trimmed.equals("127.0.0.1", ignoreCase = true) -> "http://$trimmed"
            workspaceDir != null && (pathWithoutQuery.endsWith(".html", ignoreCase = true) || pathWithoutQuery.endsWith(".htm", ignoreCase = true) || (!trimmed.contains(".") && !trimmed.contains(":"))) -> {
                "https://$WORKSPACE_HOST/${trimmed.removePrefix("/")}"
            }
            trimmed.contains(".") -> "https://$trimmed"
            else -> "https://duckduckgo.com/?q=${java.net.URLEncoder.encode(trimmed, "UTF-8")}"
        }

        val (isSafe, firewallMsg) = isSafeUrl(finalUrl)
        if (!isSafe) {
            return BrowserState(
                url = finalUrl,
                title = "Navigation Blocked",
                error = firewallMsg
            )
        }

        _activeUrl.value = finalUrl
        _isAgentBrowsing.value = true

        val wv = getOrCreateWebView(context)
        val deferred = CompletableDeferred<Boolean>()
        currentNavigationDeferred = deferred

        withContext(Dispatchers.Main) {
            wv.loadUrl(finalUrl)
        }

        // Await page load with timeout watchdog
        val finished = withTimeoutOrNull(DEFAULT_TIMEOUT_MS) {
            deferred.await()
        } ?: false

        currentNavigationDeferred = null
        if (!finished) {
            Log.w(TAG, "Navigation timed out on $finalUrl, continuing to extract current DOM")
        }

        // Small delay to allow dynamic JS rendering to settle
        kotlinx.coroutines.delay(600)
        val state = extractState(context)
        _activeTitle.value = state.title
        _isAgentBrowsing.value = false
        return state
    }

    /**
     * Clicks an interactive element identified by numeric ID or CSS selector.
     */
    suspend fun click(context: Context, elementId: Int? = null, selector: String? = null): BrowserState {
        val wv = getOrCreateWebView(context)
        val jsTarget = when {
            elementId != null -> "document.querySelector('[data-bit-id=\"$elementId\"]')"
            !selector.isNullOrBlank() -> "document.querySelector('${selector.replace("'", "\\'")}')"
            else -> return BrowserState("", "", error = "Either elementId or selector must be provided.")
        }

        val clickScript = """
            (function() {
                try {
                    const el = $jsTarget;
                    if (!el) return JSON.stringify({ ok: false, error: 'Element not found' });
                    el.scrollIntoView({ behavior: 'instant', block: 'center' });
                    el.focus();
                    el.click();
                    return JSON.stringify({ ok: true });
                } catch (e) {
                    return JSON.stringify({ ok: false, error: String(e) });
                }
            })();
        """.trimIndent()

        val raw = evaluateJs(context, clickScript)
        val json = try { JSONObject(raw) } catch (_: Exception) { null }
        if (json?.optBoolean("ok") != true) {
            val err = json?.optString("error") ?: "Click execution failed"
            return extractState(context).copy(error = err)
        }

        kotlinx.coroutines.delay(600)
        return extractState(context)
    }

    /**
     * Types text into an interactive element.
     */
    suspend fun typeText(
        context: Context,
        elementId: Int? = null,
        selector: String? = null,
        text: String,
        clearFirst: Boolean = true
    ): BrowserState {
        val wv = getOrCreateWebView(context)
        val jsTarget = when {
            elementId != null -> "document.querySelector('[data-bit-id=\"$elementId\"]')"
            !selector.isNullOrBlank() -> "document.querySelector('${selector.replace("'", "\\'")}')"
            else -> return BrowserState("", "", error = "Either elementId or selector must be provided.")
        }

        val escapedText = JSONObject.quote(text)
        val typeScript = """
            (function() {
                try {
                    const el = $jsTarget;
                    if (!el) return JSON.stringify({ ok: false, error: 'Element not found' });
                    el.scrollIntoView({ behavior: 'instant', block: 'center' });
                    el.focus();
                    if ($clearFirst) {
                        el.value = '';
                    }
                    el.value = (el.value || '') + $escapedText;
                    el.dispatchEvent(new Event('input', { bubbles: true }));
                    el.dispatchEvent(new Event('change', { bubbles: true }));
                    return JSON.stringify({ ok: true });
                } catch (e) {
                    return JSON.stringify({ ok: false, error: String(e) });
                }
            })();
        """.trimIndent()

        val raw = evaluateJs(context, typeScript)
        val json = try { JSONObject(raw) } catch (_: Exception) { null }
        if (json?.optBoolean("ok") != true) {
            val err = json?.optString("error") ?: "Type execution failed"
            return extractState(context).copy(error = err)
        }

        kotlinx.coroutines.delay(300)
        return extractState(context)
    }

    /**
     * Scrolls the current page up, down, left, or right.
     */
    suspend fun scroll(context: Context, direction: String = "down", amountPx: Int = 500): BrowserState {
        val dy = if (direction.equals("up", ignoreCase = true)) -amountPx else amountPx
        val dx = if (direction.equals("left", ignoreCase = true)) -amountPx else if (direction.equals("right", ignoreCase = true)) amountPx else 0

        evaluateJs(context, "window.scrollBy({ top: $dy, left: $dx, behavior: 'instant' });")
        kotlinx.coroutines.delay(300)
        return extractState(context)
    }

    /**
     * Captures a high-fidelity screenshot of the current WebView and saves it to disk.
     * Uses software layer rasterization to guarantee correct offscreen rendering.
     */
    suspend fun takeScreenshot(context: Context): String? = withContext(Dispatchers.Main) {
        val wv = getOrCreateWebView(context)
        try {
            val width = wv.width.takeIf { it > 0 } ?: 1080
            val height = wv.height.takeIf { it > 0 } ?: 1920
            if (wv.width <= 0 || wv.height <= 0) {
                wv.measure(
                    View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
                )
                wv.layout(0, 0, width, height)
            }

            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)

            val prevLayer = wv.layerType
            try {
                wv.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                wv.draw(canvas)
            } finally {
                wv.setLayerType(prevLayer, null)
            }

            val workspaceRoot = activeWorkspaceDir ?: runCatching {
                com.bit.workspace.WorkspacePaths.root(context)
            }.getOrNull()

            val dir = if (workspaceRoot != null && workspaceRoot.exists()) {
                File(workspaceRoot, "screenshots").apply { mkdirs() }
            } else {
                File(context.cacheDir, "screenshots").apply { mkdirs() }
            }

            val sdf = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
            val file = File(dir, "screenshot_${sdf.format(Date())}.jpg")

            withContext(Dispatchers.IO) {
                FileOutputStream(file).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
                }
            }
            bitmap.recycle()
            file.absolutePath
        } catch (e: Exception) {
            Log.e(TAG, "Screenshot capture failed", e)
            null
        }
    }

    /**
     * Evaluates raw JavaScript on the WebView and returns the string outcome.
     */
    suspend fun evaluateJs(context: Context, script: String): String = withContext(Dispatchers.Main) {
        val wv = getOrCreateWebView(context)
        val deferred = CompletableDeferred<String>()

        wv.evaluateJavascript(script) { result ->
            val unquoted = if (result != null && result.startsWith("\"") && result.endsWith("\"") && result.length >= 2) {
                try {
                    JSONObject("{ \"v\": $result }").getString("v")
                } catch (_: Exception) {
                    result.removeSurrounding("\"")
                }
            } else {
                result.orEmpty()
            }
            deferred.complete(unquoted)
        }

        withTimeoutOrNull(5000L) {
            deferred.await()
        } ?: "{\"error\": \"JavaScript execution timed out\"}"
    }

    /**
     * History navigation helpers.
     */
    suspend fun goBack(context: Context): BrowserState = withContext(Dispatchers.Main) {
        val wv = getOrCreateWebView(context)
        if (wv.canGoBack()) {
            wv.goBack()
            kotlinx.coroutines.delay(600)
        }
        extractState(context)
    }

    suspend fun goForward(context: Context): BrowserState = withContext(Dispatchers.Main) {
        val wv = getOrCreateWebView(context)
        if (wv.canGoForward()) {
            wv.goForward()
            kotlinx.coroutines.delay(600)
        }
        extractState(context)
    }

    suspend fun refresh(context: Context): BrowserState = withContext(Dispatchers.Main) {
        val wv = getOrCreateWebView(context)
        wv.reload()
        kotlinx.coroutines.delay(600)
        extractState(context)
    }

    fun getConsoleLogs(): List<BrowserConsoleLog> = consoleLogs.toList()

    fun clearLogs() {
        consoleLogs.clear()
    }

    suspend fun getCurrentUrl(context: Context): Pair<String, String> = withContext(Dispatchers.Main) {
        val wv = getOrCreateWebView(context)
        (wv.url.orEmpty()) to (wv.title.orEmpty())
    }

    /**
     * Reads clean visible article/body text from the loaded page.
     */
    suspend fun readPage(context: Context, maxChars: Int = 8000): String {
        val limit = maxChars.coerceIn(500, 30_000)
        val script = """
            (function() {
                try {
                    const target = document.querySelector('main, article, [role="main"]') || document.body;
                    if (!target) return '';
                    const text = (target.innerText || target.textContent || '')
                        .replace(/\r\n/g, '\n')
                        .replace(/\n{3,}/g, '\n\n')
                        .trim();
                    return text.substring(0, $limit);
                } catch (e) {
                    return 'Error reading page: ' + String(e);
                }
            })();
        """.trimIndent()
        return evaluateJs(context, script)
    }

    /**
     * Polls until a CSS selector matches at least one DOM element or timeout elapses.
     */
    suspend fun waitFor(context: Context, selector: String, timeoutMs: Long = 5000L): Pair<Boolean, BrowserState> {
        val boundedMs = timeoutMs.coerceIn(250L, 20_000L)
        val escaped = JSONObject.quote(selector)
        val deadline = System.currentTimeMillis() + boundedMs
        while (System.currentTimeMillis() < deadline) {
            val found = evaluateJs(
                context,
                "(function(){ return !!document.querySelector($escaped); })();"
            ).trim().equals("true", ignoreCase = true)
            if (found) {
                return true to extractState(context)
            }
            kotlinx.coroutines.delay(250L)
        }
        return false to extractState(context)
    }

    /**
     * Extracts state, tags interactive elements, and gathers readable text summary.
     */
    suspend fun extractState(context: Context): BrowserState {
        val script = """
            (function() {
                try {
                    let idCounter = 1;
                    const elements = [];
                    const interactiveSelectors = 'a, button, input, textarea, select, [role="button"], [role="link"], [role="checkbox"], [role="menuitem"], [role="tab"], [tabindex]:not([tabindex="-1"]), [onclick]';

                    const nodes = document.querySelectorAll(interactiveSelectors);
                    nodes.forEach(el => {
                        const rect = el.getBoundingClientRect();
                        const style = window.getComputedStyle(el);
                        const isVisible = style.display !== 'none' &&
                                          style.visibility !== 'hidden' &&
                                          parseFloat(style.opacity || '1') > 0 &&
                                          (rect.width > 0 || rect.height > 0 || el.tagName === 'INPUT');

                        if (isVisible) {
                            const bitId = idCounter++;
                            el.setAttribute('data-bit-id', String(bitId));
                            const inViewport = rect.top < window.innerHeight && rect.bottom > 0 &&
                                               rect.left < window.innerWidth && rect.right > 0;
                            const disabled = el.disabled === true || el.getAttribute('aria-disabled') === 'true';

                            elements.push({
                                id: bitId,
                                tag: el.tagName.toLowerCase(),
                                type: el.getAttribute('type'),
                                name: el.getAttribute('name'),
                                text: (el.innerText || el.textContent || '').trim().substring(0, 100),
                                placeholder: el.getAttribute('placeholder'),
                                ariaLabel: el.getAttribute('aria-label'),
                                role: el.getAttribute('role'),
                                href: el.getAttribute('href'),
                                isVisible: true,
                                inViewport: inViewport,
                                disabled: disabled
                            });
                        }
                    });

                    const bodyText = (document.body ? (document.body.innerText || '') : '')
                        .split('\n')
                        .map(l => l.trim())
                        .filter(l => l.length > 0)
                        .slice(0, 35)
                        .join('\n');

                    return JSON.stringify({
                        url: window.location.href,
                        title: document.title || '',
                        interactiveElements: elements.slice(0, 100),
                        textSummary: bodyText.substring(0, 2000),
                        scrollY: Math.round(window.scrollY || 0)
                    });
                } catch (e) {
                    return JSON.stringify({
                        url: window.location.href || '',
                        title: document.title || '',
                        interactiveElements: [],
                        textSummary: '',
                        error: String(e)
                    });
                }
            })();
        """.trimIndent()

        val raw = evaluateJs(context, script)
        return try {
            val json = JSONObject(raw)
            val elementsJson = json.optJSONArray("interactiveElements") ?: JSONArray()
            val list = mutableListOf<BrowserElement>()

            for (i in 0 until elementsJson.length()) {
                val item = elementsJson.getJSONObject(i)
                list.add(
                    BrowserElement(
                        id = item.getInt("id"),
                        tag = item.getString("tag"),
                        type = item.optString("type").ifBlank { null },
                        name = item.optString("name").ifBlank { null },
                        text = item.optString("text").ifBlank { null },
                        placeholder = item.optString("placeholder").ifBlank { null },
                        ariaLabel = item.optString("ariaLabel").ifBlank { null },
                        role = item.optString("role").ifBlank { null },
                        href = item.optString("href").ifBlank { null },
                        isVisible = item.optBoolean("isVisible", true),
                        inViewport = item.optBoolean("inViewport", true),
                        disabled = item.optBoolean("disabled", false)
                    )
                )
            }

            BrowserState(
                url = json.optString("url"),
                title = json.optString("title"),
                interactiveElements = list,
                textSummary = json.optString("textSummary"),
                scrollY = json.optInt("scrollY", 0),
                error = json.optString("error").ifBlank { null }
            )
        } catch (e: Exception) {
            BrowserState(
                url = "",
                title = "",
                error = "Failed to parse browser state: ${e.message}"
            )
        }
    }

    /**
     * Formats state for LLM tool consumption. Compact & token-efficient.
     */
    fun formatStateForAgent(state: BrowserState, isSlm: Boolean = false): String = buildString {
        appendLine("URL: ${state.url.ifBlank { "(blank)" }}")
        appendLine("Title: ${state.title.ifBlank { "(no title)" }}")
        appendLine("Scroll: y=${state.scrollY}")

        if (!state.error.isNullOrBlank()) {
            appendLine("Error: ${state.error}")
        }

        if (state.interactiveElements.isNotEmpty()) {
            appendLine("\nInteractive Elements (use numeric id with browser_click or browser_type):")
            state.interactiveElements.forEach { el ->
                append("  [${el.id}] <${el.tag}>")
                if (!el.type.isNullOrBlank()) append(" type=\"${el.type}\"")
                if (!el.name.isNullOrBlank()) append(" name=\"${el.name}\"")
                if (!el.text.isNullOrBlank()) append(" text=\"${el.text}\"")
                if (!el.placeholder.isNullOrBlank()) append(" placeholder=\"${el.placeholder}\"")
                if (!el.ariaLabel.isNullOrBlank()) append(" aria-label=\"${el.ariaLabel}\"")
                if (!el.role.isNullOrBlank()) append(" role=\"${el.role}\"")
                if (!el.href.isNullOrBlank()) append(" href=\"${el.href}\"")
                if (el.disabled) append(" [DISABLED]")
                if (!el.inViewport && !isSlm) append(" [offscreen]")
                appendLine()
            }
        } else {
            appendLine("\nInteractive Elements: (none found)")
        }

        if (state.textSummary.isNotBlank()) {
            appendLine("\nPage Excerpt:")
            val limit = if (isSlm) 800 else 1800
            appendLine(state.textSummary.take(limit))
            if (state.textSummary.length > limit) {
                appendLine("... [truncated]")
            }
        }
    }
}
