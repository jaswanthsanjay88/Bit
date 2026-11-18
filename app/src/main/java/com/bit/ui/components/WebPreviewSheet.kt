package com.bit.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.bit.browser.LocalPortProbe
import com.bit.browser.WebResourceExtractor
import com.bit.ui.icons.TnIcons
import com.bit.ui.state.WebPreviewSourceState
import com.bit.ui.theme.LocalBitHaptics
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
 * Eruda mobile devtools script CDN loader with toggle support.
 * Injects a full mobile console, DOM inspector, network monitor, and storage viewer on tap.
 */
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebPreviewSheet(
    initialTarget: String? = null,
    startAtSources: Boolean = false,
    chatUrls: List<String> = emptyList(),
    onSendPrompt: ((String) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current

    val effectiveInitial = if (startAtSources) null else initialTarget
    var stage by remember {
        mutableStateOf(if (!effectiveInitial.isNullOrBlank()) WebPreviewStage.WEB_VIEW else WebPreviewStage.SOURCE_HUB)
    }
    var currentTarget by remember { mutableStateOf(effectiveInitial ?: "http://localhost:3000") }

    var sourceDiscoveryState by remember { mutableStateOf<WebPreviewSourceState>(WebPreviewSourceState.Scanning) }

    val activePorts = (sourceDiscoveryState as? WebPreviewSourceState.Ready)?.activePorts ?: emptyList()
    val workspaceHtmlFiles = (sourceDiscoveryState as? WebPreviewSourceState.Ready)?.workspaceHtmlFiles ?: emptyList()

    var isFullscreen by remember { mutableStateOf(false) }
    var showConsole by remember { mutableStateOf(false) }
    val consoleLogs = remember { mutableStateListOf<WebConsoleLog>() }

    // Scan for localhost ports and workspace HTML files
    LaunchedEffect(Unit) {
        sourceDiscoveryState = WebPreviewSourceState.Scanning
        val ports = LocalPortProbe.probe()
        val files = WebResourceExtractor.findWorkspaceHtmlFiles(context)
        sourceDiscoveryState = WebPreviewSourceState.Ready(ports, files)
    }

    val openTarget: (String) -> Unit = { target ->
        val trimmed = target.trim()
        val norm = if (trimmed.endsWith(".html", ignoreCase = true) || trimmed.endsWith(".htm", ignoreCase = true) || trimmed.endsWith(".svg", ignoreCase = true)) {
            if (File(trimmed).exists()) {
                "file://${File(trimmed).absolutePath}"
            } else {
                val found = workspaceHtmlFiles.firstOrNull { it.name.equals(trimmed.substringAfterLast('/'), ignoreCase = true) }
                if (found != null) "file://${found.absolutePath}" else LocalPortProbe.normalizeLocalUrl(trimmed)
            }
        } else {
            LocalPortProbe.normalizeLocalUrl(trimmed)
        }
        currentTarget = norm
        stage = WebPreviewStage.WEB_VIEW
    }

    val handleFixConsoleBug: (WebConsoleLog) -> Unit = { log ->
        scope.launch {
            sheetState.hide()
            onDismiss()
            val prompt = "Fix this JavaScript console error on $currentTarget:\n${log.message}\nat ${log.source ?: "inline"}:${log.lineNumber}"
            onSendPrompt?.invoke(prompt)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = scheme.surface,
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(if (isFullscreen) 1.0f else 0.90f)
                .navigationBarsPadding()
                .imePadding(),
        ) {
            AnimatedContent(
                targetState = stage,
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                label = "web_preview_stage"
            ) { currentStage ->
                when (currentStage) {
                    WebPreviewStage.SOURCE_HUB -> {
                        SourceHubView(
                            isScanning = sourceDiscoveryState is WebPreviewSourceState.Scanning,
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
                            onClose = {
                                scope.launch {
                                    sheetState.hide()
                                    onDismiss()
                                }
                            }
                        )
                    }
                    WebPreviewStage.WEB_VIEW -> {
                        WebPageView(
                            target = currentTarget,
                            isFullscreen = isFullscreen,
                            showConsole = showConsole,
                            consoleLogs = consoleLogs,
                            onToggleFullscreen = { isFullscreen = !isFullscreen },
                            onToggleConsole = { showConsole = !showConsole },
                            onHideConsole = { showConsole = false },
                            onBackToHub = { stage = WebPreviewStage.SOURCE_HUB },
                            onFixConsoleBug = handleFixConsoleBug,
                            onNavigate = { newUrl -> openTarget(newUrl) },
                            onSendPrompt = onSendPrompt,
                            onClose = {
                                scope.launch {
                                    sheetState.hide()
                                    onDismiss()
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

// ── Stage 1: Source Hub View ─────────────────────────────────────────────────────────

@Composable
private fun SourceHubView(
    isScanning: Boolean,
    workspaceHtmlFiles: List<File>,
    chatLinks: List<String>,
    activePorts: List<Int>,
    onSelectTarget: (String) -> Unit,
    onRescanPorts: () -> Unit,
    onClose: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalBitHaptics.current
    var customUrlInput by remember { mutableStateOf("") }

    val hasAnySources = workspaceHtmlFiles.isNotEmpty() || chatLinks.isNotEmpty() || activePorts.isNotEmpty()

    Column(Modifier.fillMaxSize()) {
        // Header
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .background(scheme.surfaceContainerLow)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Icon(
                imageVector = TnIcons.World,
                contentDescription = null,
                tint = scheme.primary,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "In-App Browser & Preview",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                )
                Text(
                    text = if (isScanning) "Scanning local servers & workspace…" else "Select a file or enter a URL to inspect",
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = {
                    haptics.pop()
                    onClose()
                },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = TnIcons.X,
                    contentDescription = "Close",
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        if (isScanning) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = scheme.primary
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // URL Input Card
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = scheme.surfaceContainerLow,
                border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(8.dp)
                ) {
                    OutlinedTextField(
                        value = customUrlInput,
                        onValueChange = { customUrlInput = it },
                        placeholder = { Text("https://... or localhost:3000", fontSize = 13.sp) },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(
                            onGo = {
                                if (customUrlInput.isNotBlank()) onSelectTarget(customUrlInput.trim())
                            }
                        ),
                        modifier = Modifier.weight(1f),
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedBorderColor = Color.Transparent,
                            focusedBorderColor = Color.Transparent
                        )
                    )
                    Spacer(Modifier.width(6.dp))
                    Button(
                        enabled = customUrlInput.isNotBlank(),
                        onClick = {
                            haptics.selection()
                            onSelectTarget(customUrlInput.trim())
                        },
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text("Open", fontSize = 12.sp)
                    }
                }
            }

            // 1. Live Localhost Servers
            if (activePorts.isNotEmpty()) {
                CollapsibleHubSection(
                    title = "Live Local Servers",
                    count = activePorts.size,
                    icon = TnIcons.Terminal,
                    defaultExpanded = true,
                    headerAction = {
                        IconButton(onClick = onRescanPorts, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = TnIcons.Refresh,
                                contentDescription = "Rescan",
                                tint = scheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                ) {
                    activePorts.forEach { port ->
                        HubItemRow(
                            icon = TnIcons.World,
                            title = "http://localhost:$port",
                            subtitle = "Active dev server on port $port",
                            badgeText = "LIVE",
                            isLive = true,
                            onClick = { onSelectTarget("http://localhost:$port") }
                        )
                    }
                }
            }

            // 2. Workspace HTML & SVG files
            if (workspaceHtmlFiles.isNotEmpty()) {
                CollapsibleHubSection(
                    title = "Workspace Files",
                    count = workspaceHtmlFiles.size,
                    icon = TnIcons.Folder,
                    defaultExpanded = true
                ) {
                    workspaceHtmlFiles.forEach { file ->
                        val ext = file.extension.uppercase()
                        HubItemRow(
                            icon = TnIcons.Code,
                            title = file.name,
                            subtitle = file.parentFile?.name ?: "workspace",
                            badgeText = ext,
                            onClick = { onSelectTarget(file.absolutePath) }
                        )
                    }
                }
            }

            // 3. Chat Links
            if (chatLinks.isNotEmpty()) {
                CollapsibleHubSection(
                    title = "Links in Chat",
                    count = chatLinks.size,
                    icon = TnIcons.World,
                    defaultExpanded = true
                ) {
                    chatLinks.forEach { link ->
                        HubItemRow(
                            icon = TnIcons.World,
                            title = link,
                            subtitle = if (LocalPortProbe.isLocalhostUrl(link)) "Local server" else "Web URL",
                            badgeText = "OPEN",
                            onClick = { onSelectTarget(link) }
                        )
                    }
                }
            }

            // Empty state if nothing detected
            if (!hasAnySources && !isScanning) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = scheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.3f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = TnIcons.World,
                            contentDescription = null,
                            tint = scheme.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = "No web files or servers detected yet",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = scheme.onSurface
                        )
                        Text(
                            text = "Generate HTML/SVG files or enter a website address above to preview.",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CollapsibleHubSection(
    title: String,
    count: Int,
    icon: ImageVector,
    defaultExpanded: Boolean = true,
    headerAction: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(defaultExpanded) }
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(200),
        label = "chevron_rot"
    )

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = scheme.surfaceContainerLow,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Icon(icon, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.weight(1f)
                )
                if (count > 0) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = scheme.surfaceContainerHighest,
                        modifier = Modifier.padding(end = 6.dp)
                    ) {
                        Text(
                            text = count.toString(),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
                headerAction?.invoke()
                Icon(
                    imageVector = TnIcons.ChevronDown,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(18.dp)
                        .rotate(chevronRotation)
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(tween(180)) + fadeIn(tween(180)),
                exit = shrinkVertically(tween(140)) + fadeOut(tween(140))
            ) {
                Column(Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.3f))
                    content()
                }
            }
        }
    }
}

@Composable
private fun HubItemRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    badgeText: String,
    isLive: Boolean = false,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalBitHaptics.current

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = {
                haptics.selection()
                onClick()
            })
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (isLive) Color(0xFF10B981) else scheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = if (isLive) Color(0xFF10B981).copy(alpha = 0.15f) else scheme.surfaceContainerHigh,
            border = BorderStroke(
                1.dp,
                if (isLive) Color(0xFF10B981).copy(alpha = 0.5f) else scheme.outlineVariant.copy(alpha = 0.4f)
            )
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                if (isLive) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(Color(0xFF10B981), CircleShape)
                    )
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    ),
                    color = if (isLive) Color(0xFF10B981) else scheme.onSurfaceVariant
                )
            }
        }
    }
}

// ── Stage 2: Web Page View (Real WebView + DevTools + Console Logs) ────────────────────

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun WebPageView(
    target: String,
    isFullscreen: Boolean,
    showConsole: Boolean,
    consoleLogs: MutableList<WebConsoleLog>,
    onToggleFullscreen: () -> Unit,
    onToggleConsole: () -> Unit,
    onHideConsole: () -> Unit,
    onBackToHub: () -> Unit,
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
    var isLoading by remember { mutableStateOf(true) }
    var progress by remember { mutableStateOf(0) }
    var pageTitle by remember { mutableStateOf(target.substringAfterLast('/')) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var capturedScreenshotPath by remember { mutableStateOf<String?>(null) }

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
                wv.setLayerType(android.view.View.LAYER_TYPE_SOFTWARE, null)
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
                Toast.makeText(context, "Screenshot saved", Toast.LENGTH_SHORT).show()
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
        webViewRef?.post {
            webViewRef?.loadUrl(t)
        }
    }

    LaunchedEffect(target) {
        if (target != currentUrl) {
            load(target)
        }
    }

    val injectEruda: () -> Unit = {
        haptics.pop()
        webViewRef?.evaluateJavascript(ERUDA_INJECT_JS) {
            Toast.makeText(context, "Eruda DevTools injected", Toast.LENGTH_SHORT).show()
        }
    }

    Column(Modifier.fillMaxSize()) {
        // Browser Navigation Top Bar
        Surface(
            color = scheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                ) {
                    IconButton(onClick = {
                        haptics.pop()
                        onBackToHub()
                    }, modifier = Modifier.size(36.dp)) {
                        Icon(imageVector = TnIcons.ArrowLeft, contentDescription = "Hub", tint = scheme.onSurface, modifier = Modifier.size(18.dp))
                    }

                    IconButton(
                        onClick = {
                            haptics.selection()
                            webViewRef?.let { if (it.canGoBack()) it.goBack() }
                        },
                        enabled = canGoBack,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = TnIcons.ArrowLeft,
                            contentDescription = "Back",
                            tint = if (canGoBack) scheme.onSurface else scheme.onSurfaceVariant.copy(alpha = 0.3f),
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    IconButton(
                        onClick = {
                            haptics.selection()
                            webViewRef?.let { if (it.canGoForward()) it.goForward() }
                        },
                        enabled = canGoForward,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = TnIcons.ArrowRight,
                            contentDescription = "Forward",
                            tint = if (canGoForward) scheme.onSurface else scheme.onSurfaceVariant.copy(alpha = 0.3f),
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    IconButton(onClick = {
                        haptics.selection()
                        webViewRef?.reload()
                    }, modifier = Modifier.size(36.dp)) {
                        Icon(imageVector = TnIcons.Refresh, contentDescription = "Reload", tint = scheme.onSurface, modifier = Modifier.size(16.dp))
                    }

                    // Editable URL bar
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = scheme.surfaceContainerHigh,
                        border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .padding(horizontal = 4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        ) {
                            OutlinedTextField(
                                value = inputUrl,
                                onValueChange = { inputUrl = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace
                                ),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                                keyboardActions = KeyboardActions(
                                    onGo = {
                                        if (inputUrl.isNotBlank()) onNavigate(inputUrl)
                                    }
                                ),
                                modifier = Modifier.fillMaxWidth(),
                                colors = OutlinedTextFieldDefaults.colors(
                                    unfocusedBorderColor = Color.Transparent,
                                    focusedBorderColor = Color.Transparent
                                )
                            )
                        }
                    }

                    // DevTools button (Eruda injection)
                    IconButton(onClick = injectEruda, modifier = Modifier.size(36.dp)) {
                        Icon(imageVector = TnIcons.Terminal, contentDescription = "DevTools", tint = scheme.primary, modifier = Modifier.size(17.dp))
                    }

                    // Console logs button with error badge
                    IconButton(onClick = {
                        haptics.selection()
                        onToggleConsole()
                    }, modifier = Modifier.size(36.dp)) {
                        Box(contentAlignment = Alignment.TopEnd) {
                            Icon(
                                imageVector = TnIcons.Code,
                                contentDescription = "Console",
                                tint = if (showConsole) scheme.primary else scheme.onSurface,
                                modifier = Modifier.size(17.dp)
                            )
                            if (errorCount > 0) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .background(scheme.error, CircleShape)
                                )
                            }
                        }
                    }

                    // Screenshot capture button
                    IconButton(onClick = captureScreenshot, modifier = Modifier.size(36.dp)) {
                        Icon(imageVector = TnIcons.Camera, contentDescription = "Take Screenshot", tint = scheme.onSurface, modifier = Modifier.size(17.dp))
                    }

                    // Fullscreen toggle
                    IconButton(onClick = {
                        haptics.selection()
                        onToggleFullscreen()
                    }, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = if (isFullscreen) TnIcons.Minimize else TnIcons.Maximize,
                            contentDescription = "Fullscreen",
                            tint = scheme.onSurface,
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    // External browser launch
                    IconButton(onClick = {
                        haptics.selection()
                        try {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(currentUrl)).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(intent)
                        } catch (_: Exception) {
                            Toast.makeText(context, "Cannot open external browser", Toast.LENGTH_SHORT).show()
                        }
                    }, modifier = Modifier.size(36.dp)) {
                        Icon(imageVector = TnIcons.ExternalLink, contentDescription = "Open External", tint = scheme.onSurface, modifier = Modifier.size(16.dp))
                    }

                    // Close
                    IconButton(onClick = {
                        haptics.pop()
                        onClose()
                    }, modifier = Modifier.size(36.dp)) {
                        Icon(imageVector = TnIcons.X, contentDescription = "Close", tint = scheme.onSurface, modifier = Modifier.size(16.dp))
                    }
                }

                // Loading progress bar
                if (isLoading) {
                    LinearProgressIndicator(
                        progress = { progress / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp),
                        color = scheme.primary
                    )
                }
            }
        }

        // Web Page Body & Console Drawer
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )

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
                                        lineNumber = consoleMessage.lineNumber()
                                    )
                                    consoleLogs.add(0, entry)
                                    while (consoleLogs.size > 150) consoleLogs.removeLast()
                                }
                                return true
                            }
                        }

                        webViewClient = object : WebViewClient() {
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
                modifier = Modifier.fillMaxSize()
            )

            // Screenshot captured dialog
            capturedScreenshotPath?.let { path ->
                AlertDialog(
                    onDismissRequest = { capturedScreenshotPath = null },
                    title = { Text("Screenshot Saved") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Saved to:", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                            Text(path, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp))
                            Text("Send this screenshot to the AI Agent to inspect and analyze the page?", style = MaterialTheme.typography.bodySmall)
                        }
                    },
                    confirmButton = {
                        Button(onClick = {
                            val prompt = "Inspect the browser screenshot of $currentUrl: $path"
                            capturedScreenshotPath = null
                            onClose()
                            onSendPrompt?.invoke(prompt)
                        }) {
                            Text("Ask Agent")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { capturedScreenshotPath = null }) {
                            Text("Done")
                        }
                    }
                )
            }

            // Error Overlay if page completely failed to load
            errorMessage?.let { error ->
                Surface(
                    color = scheme.surfaceContainerHigh.copy(alpha = 0.95f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, scheme.error.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Failed to load page",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = scheme.error
                        )
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant
                        )
                        Button(
                            onClick = { webViewRef?.reload() },
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Text("Retry", fontSize = 12.sp)
                        }
                    }
                }
            }

            // Collapsible Console Log Drawer at the bottom
            androidx.compose.animation.AnimatedVisibility(
                visible = showConsole,
                enter = expandVertically(tween(200)),
                exit = shrinkVertically(tween(180)),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                Surface(
                    shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
                    color = scheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                ) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Console Logs (${consoleLogs.size})",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = { consoleLogs.clear() },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text("Clear", fontSize = 11.sp)
                            }
                            IconButton(onClick = onHideConsole, modifier = Modifier.size(28.dp)) {
                                Icon(imageVector = TnIcons.ChevronDown, contentDescription = "Hide", tint = scheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                            }
                        }

                        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.3f), modifier = Modifier.padding(vertical = 4.dp))

                        if (consoleLogs.isEmpty()) {
                            Text(
                                text = "No console output recorded.",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 12.dp)
                            )
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                items(consoleLogs) { log ->
                                    val isError = log.level == ConsoleMessage.MessageLevel.ERROR
                                    val isWarn = log.level == ConsoleMessage.MessageLevel.WARNING
                                    val badgeColor = if (isError) scheme.error else if (isWarn) Color(0xFFF59E0B) else scheme.onSurfaceVariant

                                    Row(
                                        verticalAlignment = Alignment.Top,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 2.dp)
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(4.dp),
                                            color = badgeColor.copy(alpha = 0.15f),
                                            modifier = Modifier.padding(end = 6.dp)
                                        ) {
                                            Text(
                                                text = log.level.name.take(3),
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontSize = 9.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    fontFamily = FontFamily.Monospace
                                                ),
                                                color = badgeColor,
                                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                            )
                                        }

                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                text = log.message,
                                                style = MaterialTheme.typography.bodySmall.copy(
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 11.sp
                                                ),
                                                color = if (isError) scheme.error else scheme.onSurface
                                            )
                                            Text(
                                                text = "${log.source?.substringAfterLast('/') ?: "inline"}:${log.lineNumber}",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                color = scheme.onSurfaceVariant.copy(alpha = 0.6f)
                                            )
                                        }

                                        if (isError) {
                                            FilledTonalButton(
                                                onClick = { onFixConsoleBug(log) },
                                                shape = RoundedCornerShape(6.dp),
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                modifier = Modifier.height(26.dp)
                                            ) {
                                                Text("Fix with AI", fontSize = 10.sp)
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
