package com.bit.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.bit.browser.LocalPortProbe
import com.bit.browser.WebResourceExtractor
import com.bit.ui.components.ExpressiveDropdownMenu
import com.bit.ui.components.ExpressiveDropdownMenuItem
import com.bit.ui.icons.TnIcons
import com.bit.ui.state.WebPreviewSourceState
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.Spacing
import com.bit.ui.theme.extendedColors
import kotlinx.coroutines.launch
import java.io.File

/**
 * CompositionLocal providing global one-tap browser open access to any component or card in BIT.
 */
val LocalOpenBrowser = staticCompositionLocalOf<(String?) -> Unit> { {} }

enum class WebPreviewStage {
    SOURCE_HUB,
    WEB_VIEW,
}

data class WebConsoleLog(
    val level: ConsoleMessage.MessageLevel,
    val message: String,
    val source: String?,
    val lineNumber: Int,
    val timestamp: Long = System.currentTimeMillis(),
)

/**
 * WebView subclass that claims touch/scroll events so parent Compose containers never hijack
 * vertical or horizontal scrolling inside the web page.
 */
private class BrowserWebView(context: Context) : WebView(context) {
    override fun onTouchEvent(event: MotionEvent?): Boolean {
        when (event?.actionMasked) {
            MotionEvent.ACTION_DOWN,
            MotionEvent.ACTION_MOVE -> parent?.requestDisallowInterceptTouchEvent(true)
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> parent?.requestDisallowInterceptTouchEvent(false)
        }
        return super.onTouchEvent(event)
    }
}

private const val ERUDA_INJECT_JS = """
(function () {
    if (window.eruda) {
        var el = document.querySelector('.eruda-container');
        if (el && el.style.display !== 'none' && window.eruda._isInit) {
            window.eruda.hide();
        } else if (window.eruda._isInit) {
            window.eruda.show();
        } else {
            window.eruda.init({
                tool: ['console', 'elements', 'network', 'resources', 'info', 'snippets']
            });
            window.eruda.show();
        }
        return;
    }
    var script = document.createElement('script');
    script.src = "https://cdn.jsdelivr.net/npm/eruda";
    script.onload = function () {
        if (window.eruda) {
            window.eruda.init({
                tool: ['console', 'elements', 'network', 'resources', 'info', 'snippets']
            });
            window.eruda.show();
        }
    };
    script.onerror = function() {
        console.error('Failed to load Eruda DevTools from CDN.');
    };
    document.head.appendChild(script);
})();
"""

@Composable
fun WebPreviewSheet(
    initialTarget: String? = null,
    startAtSources: Boolean = false,
    workspaceId: String? = null,
    chatUrls: List<String> = emptyList(),
    onOpenSourceInEditor: ((String) -> Unit)? = null,
    onSendPrompt: ((String) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val effectiveInitial = if (startAtSources) null else initialTarget?.takeIf { it.isNotBlank() }
    var sourceDiscoveryState by remember { mutableStateOf<WebPreviewSourceState>(WebPreviewSourceState.Scanning) }

    val activePorts = (sourceDiscoveryState as? WebPreviewSourceState.Ready)?.activePorts ?: emptyList()
    val workspaceHtmlFiles = (sourceDiscoveryState as? WebPreviewSourceState.Ready)?.workspaceHtmlFiles ?: emptyList()

    val normalizeTarget: (String) -> String = { raw ->
        val trimmed = raw.trim()
        when {
            trimmed.startsWith("https://${com.bit.workspace.OpenTargetResolver.ASSET_HOST}", ignoreCase = true) -> trimmed
            trimmed.endsWith(".html", ignoreCase = true) ||
                trimmed.endsWith(".htm", ignoreCase = true) ||
                trimmed.endsWith(".xhtml", ignoreCase = true) ||
                trimmed.endsWith(".svg", ignoreCase = true) -> {
                val wsRoot = workspaceId?.let {
                    com.bit.workspace.WorkspacePaths.rollbackRootOrNull(context, it)
                        ?: com.bit.workspace.WorkspacePaths.root(context, it)
                } ?: com.bit.workspace.WorkspacePaths.root(context)
                val res = com.bit.workspace.OpenTargetResolver.resolve(
                    com.bit.workspace.OpenTarget(
                        workspaceId = workspaceId ?: wsRoot.parentFile?.name,
                        relativePath = trimmed
                    ),
                    wsRoot
                )
                if (res is com.bit.workspace.OpenTargetResolution.Resolved && res.webAssetUrl != null) {
                    res.webAssetUrl
                } else if (File(trimmed).exists()) {
                    "file://${File(trimmed).absolutePath}"
                } else {
                    val found = workspaceHtmlFiles.firstOrNull {
                        it.name.equals(trimmed.substringAfterLast('/'), ignoreCase = true)
                    }
                    if (found != null) "file://${found.absolutePath}" else LocalPortProbe.normalizeLocalUrl(trimmed)
                }
            }
            else -> LocalPortProbe.normalizeLocalUrl(trimmed)
        }
    }
    var stage by remember {
        mutableStateOf(if (effectiveInitial != null) WebPreviewStage.WEB_VIEW else WebPreviewStage.SOURCE_HUB)
    }
    var currentTarget by remember { mutableStateOf(effectiveInitial?.let(normalizeTarget) ?: "") }

    var showConsole by remember { mutableStateOf(false) }
    val consoleLogs = remember { mutableStateListOf<WebConsoleLog>() }

    LaunchedEffect(Unit) {
        sourceDiscoveryState = WebPreviewSourceState.Scanning
        val ports = LocalPortProbe.probe()
        val files = WebResourceExtractor.findWorkspaceHtmlFiles(context)
        sourceDiscoveryState = WebPreviewSourceState.Ready(ports, files)
    }

    val openTarget: (String) -> Unit = { target ->
        currentTarget = normalizeTarget(target)
        stage = WebPreviewStage.WEB_VIEW
    }

    val handleFixConsoleBug: (WebConsoleLog) -> Unit = { log ->
        onDismiss()
        val prompt = "Fix this JavaScript console error on $currentTarget:\n${log.message}\nat ${log.source ?: "inline"}:${log.lineNumber}"
        onSendPrompt?.invoke(prompt)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        DialogWindowEdgeToEdge()
        DialogSystemBarContrast(isLightSurface = scheme.surface.luminance() > 0.5f)

        Surface(
            color = scheme.surface,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        ) {
            AnimatedContent(
                targetState = stage,
                transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(120)) },
                label = "browser_stage",
            ) { currentStage ->
                when (currentStage) {
                    WebPreviewStage.SOURCE_HUB -> {
                        MinimalSourcePicker(
                            isScanning = sourceDiscoveryState is WebPreviewSourceState.Scanning,
                            hasActivePage = currentTarget.isNotBlank(),
                            workspaceHtmlFiles = workspaceHtmlFiles,
                            chatLinks = chatUrls,
                            activePorts = activePorts,
                            onSelectTarget = openTarget,
                            onRescanPorts = {
                                scope.launch {
                                    sourceDiscoveryState = WebPreviewSourceState.Scanning
                                    val ports = LocalPortProbe.probe()
                                    val files = WebResourceExtractor.findWorkspaceHtmlFiles(context)
                                    sourceDiscoveryState = WebPreviewSourceState.Ready(ports, files)
                                }
                            },
                            onBackToPage = { stage = WebPreviewStage.WEB_VIEW },
                            onClose = onDismiss,
                        )
                    }

                    WebPreviewStage.WEB_VIEW -> {
                        MinimalWebPageView(
                            target = currentTarget.ifBlank { "http://localhost:3000" },
                            workspaceId = workspaceId,
                            showConsole = showConsole,
                            consoleLogs = consoleLogs,
                            onToggleConsole = { showConsole = !showConsole },
                            onHideConsole = { showConsole = false },
                            onOpenSources = { stage = WebPreviewStage.SOURCE_HUB },
                            onOpenSourceInEditor = onOpenSourceInEditor,
                            onFixConsoleBug = handleFixConsoleBug,
                            onNavigate = openTarget,
                            onSendPrompt = onSendPrompt,
                            onClose = onDismiss,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DialogSystemBarContrast(isLightSurface: Boolean) {
    val view = LocalView.current
    val window = (view.parent as? DialogWindowProvider)?.window ?: return
    SideEffect {
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = isLightSurface
            isAppearanceLightNavigationBars = isLightSurface
        }
    }
}

// ── Stage 1: Minimal Source Picker ─────────────────────────────────────────────────────

@Composable
private fun MinimalSourcePicker(
    isScanning: Boolean,
    hasActivePage: Boolean,
    workspaceHtmlFiles: List<File>,
    chatLinks: List<String>,
    activePorts: List<Int>,
    onSelectTarget: (String) -> Unit,
    onRescanPorts: () -> Unit,
    onBackToPage: () -> Unit,
    onClose: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalBitHaptics.current
    var urlInput by remember { mutableStateOf("") }
    val hasSources = activePorts.isNotEmpty() || workspaceHtmlFiles.isNotEmpty() || chatLinks.isNotEmpty()

    BackHandler(enabled = hasActivePage) {
        onBackToPage()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        // Minimal top address bar
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = Spacing.xs),
        ) {
            IconButton(
                onClick = {
                    haptics.pop()
                    if (hasActivePage) onBackToPage() else onClose()
                },
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = if (hasActivePage) TnIcons.ArrowLeft else TnIcons.X,
                    contentDescription = if (hasActivePage) "Back to page" else "Close browser",
                    tint = scheme.onSurface,
                    modifier = Modifier.size(20.dp),
                )
            }

            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = scheme.surfaceContainerHigh,
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = Spacing.md),
                ) {
                    Icon(
                        imageVector = TnIcons.Globe,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(Spacing.sm))
                    BasicTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface),
                        cursorBrush = SolidColor(scheme.primary),
                        keyboardOptions = KeyboardOptions(
                            imeAction = ImeAction.Go,
                            keyboardType = KeyboardType.Uri,
                        ),
                        keyboardActions = KeyboardActions(
                            onGo = {
                                if (urlInput.isNotBlank()) onSelectTarget(urlInput)
                            },
                        ),
                        decorationBox = { innerTextField ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (urlInput.isEmpty()) {
                                    Text(
                                        text = "Search or enter web address",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = scheme.onSurfaceVariant.copy(alpha = 0.7f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                innerTextField()
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                    if (urlInput.isNotBlank()) {
                        IconButton(
                            onClick = { urlInput = "" },
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                imageVector = TnIcons.X,
                                contentDescription = "Clear URL",
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                }
            }

            if (urlInput.isNotBlank()) {
                Spacer(Modifier.width(Spacing.xs))
                FilledTonalButton(
                    onClick = {
                        haptics.selection()
                        onSelectTarget(urlInput)
                    },
                    contentPadding = PaddingValues(horizontal = Spacing.md, vertical = 0.dp),
                    modifier = Modifier
                        .height(40.dp)
                        .padding(end = Spacing.xs),
                ) {
                    Text("Go", style = MaterialTheme.typography.labelLarge)
                }
            } else {
                Spacer(Modifier.width(Spacing.sm))
            }
        }

        if (isScanning) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = scheme.primary,
            )
        } else {
            HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.35f))
        }

        // Scrollable list of clean quick targets
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Spacing.md, vertical = Spacing.md),
                verticalArrangement = Arrangement.spacedBy(Spacing.lg),
            ) {
                if (activePorts.isNotEmpty()) {
                    SourceGroupSection(
                        title = "Local Servers",
                        trailingActionLabel = "Refresh",
                        onTrailingAction = onRescanPorts,
                    ) {
                        activePorts.forEachIndexed { idx, port ->
                            if (idx > 0) HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.25f))
                            MinimalSourceRow(
                                icon = TnIcons.Terminal,
                                title = "localhost:$port",
                                subtitle = "Running dev server",
                                isLive = true,
                                onClick = { onSelectTarget("http://localhost:$port") },
                            )
                        }
                    }
                }

                if (workspaceHtmlFiles.isNotEmpty()) {
                    SourceGroupSection(title = "Workspace Pages") {
                        workspaceHtmlFiles.forEachIndexed { idx, file ->
                            if (idx > 0) HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.25f))
                            MinimalSourceRow(
                                icon = TnIcons.Code,
                                title = file.name,
                                subtitle = file.parentFile?.name ?: "workspace",
                                onClick = { onSelectTarget(file.absolutePath) },
                            )
                        }
                    }
                }

                if (chatLinks.isNotEmpty()) {
                    SourceGroupSection(title = "Links from Chat") {
                        chatLinks.forEachIndexed { idx, link ->
                            if (idx > 0) HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.25f))
                            MinimalSourceRow(
                                icon = TnIcons.Globe,
                                title = friendlyDisplayUrl(link),
                                subtitle = link,
                                onClick = { onSelectTarget(link) },
                            )
                        }
                    }
                }

                if (!hasSources && !isScanning) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = Spacing.xl, horizontal = Spacing.md),
                    ) {
                        Icon(
                            imageVector = TnIcons.Globe,
                            contentDescription = null,
                            tint = scheme.onSurfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.size(32.dp),
                        )
                        Spacer(Modifier.height(Spacing.xs))
                        Text(
                            text = "No pages open yet",
                            style = MaterialTheme.typography.titleSmall,
                            color = scheme.onSurface,
                        )
                        Text(
                            text = "Enter a website or localhost port above to browse.",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceGroupSection(
    title: String,
    trailingActionLabel: String? = null,
    onTrailingAction: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.xs),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = scheme.primary,
                modifier = Modifier.weight(1f),
            )
            if (trailingActionLabel != null && onTrailingAction != null) {
                TextButton(
                    onClick = onTrailingAction,
                    contentPadding = PaddingValues(horizontal = Spacing.sm, vertical = 0.dp),
                    modifier = Modifier.height(28.dp),
                ) {
                    Text(trailingActionLabel, style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        Surface(
            shape = MaterialTheme.shapes.large,
            color = scheme.surfaceContainerLow,
            border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.4f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.fillMaxWidth()) {
                content()
            }
        }
    }
}

@Composable
private fun MinimalSourceRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    isLive: Boolean = false,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalBitHaptics.current

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                haptics.selection()
                onClick()
            }
            .padding(horizontal = Spacing.md, vertical = Spacing.smMd),
    ) {
        if (isLive) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(scheme.primary, CircleShape),
            )
        } else {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(Modifier.width(Spacing.smMd))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(Spacing.sm))
        Icon(
            imageVector = TnIcons.ChevronRight,
            contentDescription = null,
            tint = scheme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.size(16.dp),
        )
    }
}

// ── Stage 2: Minimal Web Page View ─────────────────────────────────────────────────────

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun MinimalWebPageView(
    target: String,
    workspaceId: String? = null,
    showConsole: Boolean,
    consoleLogs: MutableList<WebConsoleLog>,
    onToggleConsole: () -> Unit,
    onHideConsole: () -> Unit,
    onOpenSources: () -> Unit,
    onOpenSourceInEditor: ((String) -> Unit)? = null,
    onFixConsoleBug: (WebConsoleLog) -> Unit,
    onNavigate: (String) -> Unit,
    onSendPrompt: ((String) -> Unit)? = null,
    onClose: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalBitHaptics.current
    val context = LocalContext.current

    var currentUrl by remember { mutableStateOf(target) }
    var inputUrl by remember { mutableStateOf(target) }
    var isEditingUrl by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(true) }
    var progress by remember { mutableIntStateOf(0) }
    var pageTitle by remember { mutableStateOf("") }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var capturedScreenshotPath by remember { mutableStateOf<String?>(null) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showSourceMode by remember { mutableStateOf(false) }
    var pageSourceText by remember { mutableStateOf<String?>(null) }

    val urlFocusRequester = remember { FocusRequester() }
    val errorCount = remember(consoleLogs.size) {
        consoleLogs.count { it.level == ConsoleMessage.MessageLevel.ERROR }
    }

    val captureScreenshot: () -> Unit = {
        haptics.selection()
        val wv = webViewRef
        if (wv != null) {
            val width = wv.width.takeIf { it > 0 } ?: 1080
            val height = wv.height.takeIf { it > 0 } ?: 1920
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bitmap)
            val prevLayer = wv.layerType
            try {
                wv.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                wv.draw(canvas)
            } finally {
                wv.setLayerType(prevLayer, null)
            }

            val workspaceRoot = runCatching {
                com.bit.workspace.WorkspacePaths.root(context)
            }.getOrNull()

            val dir = if (workspaceRoot != null && workspaceRoot.exists()) {
                File(workspaceRoot, "screenshots").apply { mkdirs() }
            } else {
                File(context.cacheDir, "screenshots").apply { mkdirs() }
            }

            val sdf = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US)
            val file = File(dir, "screenshot_${sdf.format(java.util.Date())}.jpg")

            try {
                java.io.FileOutputStream(file).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
                }
                bitmap.recycle()
                capturedScreenshotPath = file.absolutePath
            } catch (e: Exception) {
                Toast.makeText(context, "Screenshot failed: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val load: (String) -> Unit = { t ->
        isLoading = true
        errorMessage = null
        currentUrl = t
        inputUrl = t
        isEditingUrl = false
        webViewRef?.post {
            webViewRef?.loadUrl(t)
        }
    }

    LaunchedEffect(target) {
        if (target != currentUrl) {
            load(target)
        }
    }

    LaunchedEffect(isEditingUrl) {
        if (isEditingUrl) {
            inputUrl = currentUrl
            urlFocusRequester.requestFocus()
        }
    }

    val injectEruda: () -> Unit = {
        haptics.pop()
        webViewRef?.evaluateJavascript(ERUDA_INJECT_JS) {
            Toast.makeText(context, "Inspector toggled", Toast.LENGTH_SHORT).show()
        }
    }

    BackHandler(enabled = isEditingUrl || showConsole || canGoBack) {
        when {
            isEditingUrl -> isEditingUrl = false
            showConsole -> onHideConsole()
            canGoBack -> webViewRef?.goBack()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        // Minimal 3-zone top bar: [Close] [Address Pill + Refresh] [More Menu]
        Surface(
            color = scheme.surface,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(horizontal = Spacing.xs),
                ) {
                    IconButton(
                        onClick = {
                            haptics.pop()
                            onClose()
                        },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = TnIcons.X,
                            contentDescription = "Close browser",
                            tint = scheme.onSurface,
                            modifier = Modifier.size(20.dp),
                        )
                    }

                    // Clean address pill (tap to edit URL, trailing button reloads/stops)
                    Surface(
                        shape = MaterialTheme.shapes.extraLarge,
                        color = scheme.surfaceContainerHigh,
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp),
                    ) {
                        if (isEditingUrl) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(start = Spacing.md, end = Spacing.xs),
                            ) {
                                BasicTextField(
                                    value = inputUrl,
                                    onValueChange = { inputUrl = it },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                                        color = scheme.onSurface,
                                    ),
                                    cursorBrush = SolidColor(scheme.primary),
                                    keyboardOptions = KeyboardOptions(
                                        imeAction = ImeAction.Go,
                                        keyboardType = KeyboardType.Uri,
                                    ),
                                    keyboardActions = KeyboardActions(
                                        onGo = {
                                            isEditingUrl = false
                                            if (inputUrl.isNotBlank()) onNavigate(inputUrl)
                                        },
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .focusRequester(urlFocusRequester),
                                )
                                IconButton(
                                    onClick = {
                                        if (inputUrl.isNotEmpty()) inputUrl = "" else isEditingUrl = false
                                    },
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(
                                        imageVector = TnIcons.X,
                                        contentDescription = "Clear or cancel",
                                        tint = scheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clickable {
                                        haptics.selection()
                                        isEditingUrl = true
                                    }
                                    .padding(start = Spacing.md, end = Spacing.xs),
                            ) {
                                Icon(
                                    imageVector = TnIcons.Globe,
                                    contentDescription = null,
                                    tint = scheme.onSurfaceVariant,
                                    modifier = Modifier.size(15.dp),
                                )
                                Spacer(Modifier.width(Spacing.sm))
                                Text(
                                    text = friendlyPageLabel(pageTitle, currentUrl),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = {
                                        haptics.selection()
                                        if (isLoading) webViewRef?.stopLoading() else webViewRef?.reload()
                                    },
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(
                                        imageVector = if (isLoading) TnIcons.X else TnIcons.Refresh,
                                        contentDescription = if (isLoading) "Stop loading" else "Reload",
                                        tint = scheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }

                    // Single overflow menu for all secondary controls with clear text labels
                    Box {
                        IconButton(
                            onClick = {
                                haptics.selection()
                                showMoreMenu = true
                            },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Box(contentAlignment = Alignment.TopEnd) {
                                Icon(
                                    imageVector = TnIcons.DotsVertical,
                                    contentDescription = "More options",
                                    tint = scheme.onSurface,
                                    modifier = Modifier.size(20.dp),
                                )
                                if (errorCount > 0) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .background(scheme.error, CircleShape),
                                    )
                                }
                            }
                        }

                        ExpressiveDropdownMenu(
                            expanded = showMoreMenu,
                            onDismissRequest = { showMoreMenu = false },
                        ) {
                            // Top navigation strip: Back, Forward, Open External
                            Row(
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
                            ) {
                                IconButton(
                                    onClick = {
                                        showMoreMenu = false
                                        webViewRef?.let { if (it.canGoBack()) it.goBack() }
                                    },
                                    enabled = canGoBack,
                                    modifier = Modifier.size(40.dp),
                                ) {
                                    Icon(
                                        imageVector = TnIcons.ArrowLeft,
                                        contentDescription = "Back",
                                        tint = if (canGoBack) scheme.onSurface else scheme.onSurfaceVariant.copy(alpha = 0.35f),
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        showMoreMenu = false
                                        webViewRef?.let { if (it.canGoForward()) it.goForward() }
                                    },
                                    enabled = canGoForward,
                                    modifier = Modifier.size(40.dp),
                                ) {
                                    Icon(
                                        imageVector = TnIcons.ArrowRight,
                                        contentDescription = "Forward",
                                        tint = if (canGoForward) scheme.onSurface else scheme.onSurfaceVariant.copy(alpha = 0.35f),
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        showMoreMenu = false
                                        com.bit.browser.LocalWorkspaceAssetBridge.openInExternalBrowser(
                                            context = context,
                                            targetUrlOrPath = currentUrl,
                                            workspaceId = workspaceId
                                        )
                                    },
                                    modifier = Modifier.size(40.dp),
                                ) {
                                    Icon(
                                        imageVector = TnIcons.ExternalLink,
                                        contentDescription = "Open in browser",
                                        tint = scheme.onSurface,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        showMoreMenu = false
                                        val localFile = com.bit.browser.LocalWorkspaceAssetBridge.resolveLocalHtmlFile(context, currentUrl)
                                        if (localFile != null) {
                                            com.bit.browser.LocalWorkspaceAssetBridge.shareFile(context, localFile, "text/html")
                                        } else {
                                            com.bit.browser.LocalWorkspaceAssetBridge.shareText(context, currentUrl)
                                        }
                                    },
                                    modifier = Modifier.size(40.dp),
                                ) {
                                    Icon(
                                        imageVector = TnIcons.Share,
                                        contentDescription = "Share",
                                        tint = scheme.onSurface,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }

                            HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.35f))

                            ExpressiveDropdownMenuItem(
                                text = { Text(if (showSourceMode) "Rendered preview" else "View HTML source") },
                                leadingIcon = {
                                    Icon(TnIcons.Code, contentDescription = null, modifier = Modifier.size(18.dp))
                                },
                                onClick = {
                                    showMoreMenu = false
                                    val next = !showSourceMode
                                    showSourceMode = next
                                    if (next) {
                                        val localFile = com.bit.browser.LocalWorkspaceAssetBridge.resolveLocalHtmlFile(context, currentUrl)
                                        if (localFile != null) {
                                            pageSourceText = runCatching { localFile.readText().take(120_000) }.getOrNull()
                                        } else {
                                            webViewRef?.evaluateJavascript("document.documentElement.outerHTML") { raw ->
                                                pageSourceText = raw?.removeSurrounding("\"")
                                                    ?.replace("\\n", "\n")
                                                    ?.replace("\\\"", "\"")
                                                    ?.replace("\\u003C", "<")
                                            }
                                        }
                                    }
                                },
                            )

                            val resolvedLocalHtml = remember(currentUrl) {
                                com.bit.browser.LocalWorkspaceAssetBridge.resolveLocalHtmlFile(context, currentUrl)
                            }
                            if (resolvedLocalHtml != null && onOpenSourceInEditor != null) {
                                ExpressiveDropdownMenuItem(
                                    text = { Text("Open in code editor") },
                                    leadingIcon = {
                                        Icon(TnIcons.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        onClose()
                                        onOpenSourceInEditor(resolvedLocalHtml.absolutePath)
                                    },
                                )
                            }

                            ExpressiveDropdownMenuItem(
                                text = { Text("Pages & servers") },
                                leadingIcon = {
                                    Icon(TnIcons.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
                                },
                                onClick = {
                                    showMoreMenu = false
                                    onOpenSources()
                                },
                            )

                            ExpressiveDropdownMenuItem(
                                text = { Text("Capture screenshot") },
                                leadingIcon = {
                                    Icon(TnIcons.Camera, contentDescription = null, modifier = Modifier.size(18.dp))
                                },
                                onClick = {
                                    showMoreMenu = false
                                    captureScreenshot()
                                },
                            )

                            ExpressiveDropdownMenuItem(
                                text = {
                                    Text(if (errorCount > 0) "Console ($errorCount errors)" else "Developer console")
                                },
                                leadingIcon = {
                                    Icon(
                                        TnIcons.Code,
                                        contentDescription = null,
                                        tint = if (errorCount > 0) scheme.error else scheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                                onClick = {
                                    showMoreMenu = false
                                    onToggleConsole()
                                },
                            )

                            ExpressiveDropdownMenuItem(
                                text = { Text("DOM inspector") },
                                leadingIcon = {
                                    Icon(TnIcons.Terminal, contentDescription = null, modifier = Modifier.size(18.dp))
                                },
                                onClick = {
                                    showMoreMenu = false
                                    injectEruda()
                                },
                            )
                        }
                    }
                }

                if (isLoading) {
                    LinearProgressIndicator(
                        progress = { (progress / 100f).coerceIn(0.05f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp),
                        color = scheme.primary,
                    )
                } else {
                    HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.35f))
                }
            }
        }

        // Unobstructed scrollable WebView canvas
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            AndroidView(
                factory = { ctx ->
                    BrowserWebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        isVerticalScrollBarEnabled = true
                        isHorizontalScrollBarEnabled = true
                        overScrollMode = View.OVER_SCROLL_ALWAYS
                        isNestedScrollingEnabled = true
                        isFocusable = true
                        isFocusableInTouchMode = true

                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            databaseEnabled = true
                            allowFileAccess = true
                            allowContentAccess = true
                            allowFileAccessFromFileURLs = true
                            allowUniversalAccessFromFileURLs = true
                            builtInZoomControls = true
                            displayZoomControls = false
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                            userAgentString = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36 BIT/1.0"
                        }

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                progress = newProgress
                                isLoading = newProgress < 100
                            }

                            override fun onReceivedTitle(view: WebView?, title: String?) {
                                if (!title.isNullOrBlank()) pageTitle = title
                            }

                            override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                                if (consoleMessage != null) {
                                    val entry = WebConsoleLog(
                                        level = consoleMessage.messageLevel(),
                                        message = consoleMessage.message(),
                                        source = consoleMessage.sourceId(),
                                        lineNumber = consoleMessage.lineNumber(),
                                    )
                                    consoleLogs.add(0, entry)
                                    while (consoleLogs.size > 150) consoleLogs.removeLast()
                                }
                                return true
                            }
                        }

                        webViewClient = object : WebViewClient() {
                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): android.webkit.WebResourceResponse? {
                                return com.bit.browser.LocalWorkspaceAssetBridge.interceptRequest(
                                    context,
                                    request?.url
                                ) ?: super.shouldInterceptRequest(view, request)
                            }

                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                isLoading = true
                                currentUrl = url ?: currentUrl
                                inputUrl = currentUrl
                                canGoBack = view?.canGoBack() == true
                                canGoForward = view?.canGoForward() == true
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                isLoading = false
                                currentUrl = url ?: currentUrl
                                inputUrl = currentUrl
                                canGoBack = view?.canGoBack() == true
                                canGoForward = view?.canGoForward() == true
                            }

                            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                                if (request?.isForMainFrame == true) {
                                    isLoading = false
                                    errorMessage = error?.description?.toString() ?: "Failed to load page"
                                }
                            }
                        }

                        webViewRef = this
                        loadUrl(currentUrl)
                    }
                },
                update = { wv ->
                    webViewRef = wv
                },
                modifier = Modifier.fillMaxSize(),
            )

            if (showSourceMode) {
                Surface(
                    color = scheme.surfaceContainerLowest,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp)
                    ) {
                        Text(
                            text = pageSourceText ?: "Loading source…",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = scheme.onSurface
                        )
                    }
                }
            }

            // Screenshot captured dialog
            capturedScreenshotPath?.let { path ->
                AlertDialog(
                    onDismissRequest = { capturedScreenshotPath = null },
                    title = { Text("Screenshot saved") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            Text(
                                text = path.substringAfterLast('/'),
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = scheme.onSurfaceVariant,
                            )
                            Text(
                                text = "Send this screenshot to BIT to inspect the page?",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                val prompt = "Inspect the browser screenshot of $currentUrl: $path"
                                capturedScreenshotPath = null
                                onClose()
                                onSendPrompt?.invoke(prompt)
                            },
                        ) {
                            Text("Ask BIT")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { capturedScreenshotPath = null }) {
                            Text("Done")
                        }
                    },
                )
            }

            // Minimal error card
            errorMessage?.let { error ->
                Surface(
                    color = scheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(1.dp, scheme.outlineVariant),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .widthIn(max = 360.dp)
                        .padding(Spacing.lg),
                ) {
                    Column(
                        modifier = Modifier.padding(Spacing.lg),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        Text(
                            text = "Unable to load page",
                            style = MaterialTheme.typography.titleSmall,
                            color = scheme.error,
                        )
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(Spacing.xs))
                        FilledTonalButton(onClick = {
                            errorMessage = null
                            webViewRef?.reload()
                        }) {
                            Text("Retry")
                        }
                    }
                }
            }

            // Optional Developer Console drawer (hidden by default; opened from Overflow menu)
            androidx.compose.animation.AnimatedVisibility(
                visible = showConsole,
                enter = expandVertically(tween(180)) + fadeIn(tween(150)),
                exit = shrinkVertically(tween(160)) + fadeOut(tween(120)),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                val warningColor = MaterialTheme.extendedColors.warning
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = scheme.surfaceContainerHigh,
                    border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.sm, vertical = Spacing.sm)
                        .heightIn(max = 260.dp),
                ) {
                    Column(Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "Console (${consoleLogs.size})",
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = { consoleLogs.clear() },
                                contentPadding = PaddingValues(horizontal = Spacing.sm, vertical = 0.dp),
                            ) {
                                Text("Clear", style = MaterialTheme.typography.labelMedium)
                            }
                            IconButton(onClick = onHideConsole, modifier = Modifier.size(32.dp)) {
                                Icon(
                                    imageVector = TnIcons.X,
                                    contentDescription = "Hide console",
                                    tint = scheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }

                        HorizontalDivider(
                            color = scheme.outlineVariant.copy(alpha = 0.35f),
                            modifier = Modifier.padding(vertical = Spacing.xs),
                        )

                        if (consoleLogs.isEmpty()) {
                            Text(
                                text = "No console output yet.",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = Spacing.md),
                            )
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                            ) {
                                items(consoleLogs) { log ->
                                    val isError = log.level == ConsoleMessage.MessageLevel.ERROR
                                    val isWarn = log.level == ConsoleMessage.MessageLevel.WARNING
                                    val badgeColor = when {
                                        isError -> scheme.error
                                        isWarn -> warningColor
                                        else -> scheme.onSurfaceVariant
                                    }

                                    Row(
                                        verticalAlignment = Alignment.Top,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 2.dp),
                                    ) {
                                        Surface(
                                            shape = MaterialTheme.shapes.extraSmall,
                                            color = badgeColor.copy(alpha = 0.14f),
                                            modifier = Modifier.padding(end = Spacing.sm),
                                        ) {
                                            Text(
                                                text = log.level.name.take(3),
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.Bold,
                                                ),
                                                color = badgeColor,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                            )
                                        }

                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                text = log.message,
                                                style = MaterialTheme.typography.bodySmall.copy(
                                                    fontFamily = FontFamily.Monospace,
                                                ),
                                                color = if (isError) scheme.error else scheme.onSurface,
                                            )
                                            Text(
                                                text = "${log.source?.substringAfterLast('/') ?: "inline"}:${log.lineNumber}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = scheme.onSurfaceVariant.copy(alpha = 0.7f),
                                            )
                                        }

                                        if (isError) {
                                            TextButton(
                                                onClick = { onFixConsoleBug(log) },
                                                contentPadding = PaddingValues(horizontal = Spacing.sm, vertical = 0.dp),
                                                modifier = Modifier.height(28.dp),
                                            ) {
                                                Text("Fix", style = MaterialTheme.typography.labelMedium)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun friendlyDisplayUrl(url: String): String {
    if (url.startsWith("file://", ignoreCase = true)) {
        return url.substringAfterLast('/').ifBlank { url }
    }
    val parsed = runCatching { Uri.parse(url) }.getOrNull()
    val host = parsed?.host
    return when {
        host.isNullOrBlank() -> url
        parsed.port > 0 && parsed.port != 80 && parsed.port != 443 -> "$host:${parsed.port}"
        else -> host.removePrefix("www.")
    }
}

private fun friendlyPageLabel(pageTitle: String, currentUrl: String): String {
    val cleanTitle = pageTitle.trim()
    if (cleanTitle.isNotEmpty() && !cleanTitle.startsWith("http", ignoreCase = true) && !cleanTitle.startsWith("file:", ignoreCase = true)) {
        return cleanTitle
    }
    return friendlyDisplayUrl(currentUrl)
}
