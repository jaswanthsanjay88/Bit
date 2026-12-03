package com.bit.ui.screen.workspace

import android.graphics.Bitmap
import android.graphics.Typeface
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil3.ImageLoader
import coil3.compose.rememberAsyncImagePainter
import coil3.gif.AnimatedImageDecoder
import coil3.svg.SvgDecoder
import com.bit.browser.LocalWorkspaceAssetBridge
import com.bit.ui.components.MarkdownText
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.MapleMonoFontFamily
import com.bit.workspace.OpenTargetCategory
import com.bit.workspace.OpenTargetResolver
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.workspace.WorkspaceStorageArea
import org.apache.commons.compress.archivers.ArchiveEntry
import org.apache.commons.compress.archivers.ArchiveInputStream
import org.apache.commons.compress.archivers.ArchiveStreamFactory
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale

data class ArchiveItemInfo(
    val path: String,
    val isDirectory: Boolean,
    val sizeBytes: Long
)

/**
 * Unified P2-1 Rich File Viewer router supporting:
 * Images (zoom/pan/sibling swipe), SVG, GIF, Video/Audio (Media3 ExoPlayer),
 * PDF (PdfRenderer + PdfBox search), Markdown, JSON/YAML/TOML tree, CSV/TSV sticky table,
 * Archives (Commons Compress), Fonts (live Typeface waterfall), Binary hex inspector, and Sora Editor.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspaceFileViewerSheet(
    workspaceId: String,
    area: WorkspaceStorageArea,
    file: File,
    relativePath: String,
    siblingImages: List<File> = emptyList(),
    onOpenHtmlPreview: ((File) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val category = remember(file.absolutePath) { OpenTargetResolver.classify(file.name, file) }
    val mimeType = remember(file.absolutePath, category) { OpenTargetResolver.mimeTypeFor(file.name, category) }
    var forceRawEditor by remember(file.absolutePath) {
        mutableStateOf(category == OpenTargetCategory.CODE)
    }

    if (forceRawEditor) {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
        ) {
            WorkspaceFileEditorPage(
                workspaceId = workspaceId,
                area = area,
                path = relativePath,
                onBack = {
                    if (category == OpenTargetCategory.CODE) onDismiss()
                    else forceRawEditor = false
                }
            )
        }
        return
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = scheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                // Header toolbar
                var showMore by remember { mutableStateOf(false) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = file.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = scheme.onSurface
                        )
                        Text(
                            text = "${category.name.lowercase().replace('_', ' ')} · ${formatViewerSize(file.length())}",
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }

                    if (category in setOf(
                            OpenTargetCategory.MARKDOWN,
                            OpenTargetCategory.SVG,
                            OpenTargetCategory.STRUCTURED_DATA,
                            OpenTargetCategory.SPREADSHEET
                        )
                    ) {
                        IconButton(onClick = { forceRawEditor = true }) {
                            Icon(Icons.Outlined.Edit, contentDescription = "Edit source")
                        }
                    }

                    IconButton(onClick = { LocalWorkspaceAssetBridge.shareFile(context, file, mimeType) }) {
                        Icon(Icons.Outlined.Share, contentDescription = "Share")
                    }

                    Box {
                        IconButton(onClick = { showMore = true }) {
                            Icon(TnIcons.DotsVertical, contentDescription = "More")
                        }
                        DropdownMenu(expanded = showMore, onDismissRequest = { showMore = false }) {
                            DropdownMenuItem(
                                text = { Text("Open with external app") },
                                leadingIcon = { Icon(Icons.Outlined.OpenInNew, null) },
                                onClick = {
                                    showMore = false
                                    LocalWorkspaceAssetBridge.openWithExternalChooser(context, file, mimeType)
                                }
                            )
                            if (category == OpenTargetCategory.WEB_HTML && onOpenHtmlPreview != null) {
                                DropdownMenuItem(
                                    text = { Text("Open live web preview") },
                                    leadingIcon = { Icon(TnIcons.Globe, null) },
                                    onClick = {
                                        showMore = false
                                        onDismiss()
                                        onOpenHtmlPreview(file)
                                    }
                                )
                            }
                            if (category != OpenTargetCategory.BINARY &&
                                category != OpenTargetCategory.VIDEO &&
                                category != OpenTargetCategory.AUDIO &&
                                category != OpenTargetCategory.PDF &&
                                category != OpenTargetCategory.ARCHIVE
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Edit as text") },
                                    leadingIcon = { Icon(Icons.Outlined.Edit, null) },
                                    onClick = {
                                        showMore = false
                                        forceRawEditor = true
                                    }
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.45f))

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when (category) {
                        OpenTargetCategory.IMAGE, OpenTargetCategory.SVG, OpenTargetCategory.GIF -> {
                            ZoomableImageViewer(
                                initialFile = file,
                                siblingImages = siblingImages,
                                isSvg = category == OpenTargetCategory.SVG,
                                isGif = category == OpenTargetCategory.GIF,
                                onViewRawSource = { forceRawEditor = true }
                            )
                        }
                        OpenTargetCategory.VIDEO -> VideoPlayerViewer(file = file)
                        OpenTargetCategory.AUDIO -> AudioPlayerViewer(file = file)
                        OpenTargetCategory.PDF -> PdfPagedViewer(file = file)
                        OpenTargetCategory.MARKDOWN -> MarkdownPreviewViewer(file = file)
                        OpenTargetCategory.STRUCTURED_DATA -> StructuredTreeViewer(file = file)
                        OpenTargetCategory.SPREADSHEET -> SpreadsheetTableViewer(file = file)
                        OpenTargetCategory.ARCHIVE -> ArchiveBrowserViewer(file = file)
                        OpenTargetCategory.FONT -> FontSpecimenViewer(file = file)
                        OpenTargetCategory.WEB_HTML -> {
                            MarkdownPreviewViewer(
                                file = file,
                                bannerActionLabel = "Open web preview",
                                onBannerAction = {
                                    onDismiss()
                                    onOpenHtmlPreview?.invoke(file)
                                }
                            )
                        }
                        else -> BinaryHexViewer(
                            file = file,
                            onOpenExternally = {
                                LocalWorkspaceAssetBridge.openWithExternalChooser(context, file, mimeType)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomableImageViewer(
    initialFile: File,
    siblingImages: List<File>,
    isSvg: Boolean,
    isGif: Boolean,
    onViewRawSource: () -> Unit
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val gallery = remember(initialFile, siblingImages) {
        if (siblingImages.any { it.absolutePath == initialFile.absolutePath }) siblingImages
        else listOf(initialFile)
    }
    var currentIndex by remember(initialFile) {
        mutableIntStateOf(gallery.indexOfFirst { it.absolutePath == initialFile.absolutePath }.coerceAtLeast(0))
    }
    val currentFile = gallery.getOrElse(currentIndex) { initialFile }

    var scale by remember(currentFile.absolutePath) { mutableFloatStateOf(1f) }
    var offset by remember(currentFile.absolutePath) { mutableStateOf(Offset.Zero) }

    val imageLoader = remember(context) {
        ImageLoader.Builder(context)
            .components {
                add(SvgDecoder.Factory())
                add(AnimatedImageDecoder.Factory())
            }
            .build()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(scheme.surfaceContainerLowest)
                .pointerInput(currentFile.absolutePath) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (scale > 1.2f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                scale = 2.5f
                            }
                        }
                    )
                }
                .pointerInput(currentFile.absolutePath) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val newScale = (scale * zoom).coerceIn(1f, 5f)
                        scale = newScale
                        offset = if (newScale > 1.01f) {
                            Offset(offset.x + pan.x, offset.y + pan.y)
                        } else {
                            Offset.Zero
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            val painter = rememberAsyncImagePainter(
                model = currentFile,
                imageLoader = imageLoader
            )
            Image(
                painter = painter,
                contentDescription = currentFile.name,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    }
            )
        }

        if (gallery.size > 1 || isSvg || isGif) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                if (gallery.size > 1) {
                    TextButton(
                        enabled = currentIndex > 0,
                        onClick = { currentIndex-- }
                    ) { Text("Prev") }
                    Text(
                        "${currentIndex + 1} / ${gallery.size} · ${currentFile.name}",
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        enabled = currentIndex < gallery.lastIndex,
                        onClick = { currentIndex++ }
                    ) { Text("Next") }
                } else {
                    Text(
                        if (isSvg) "Scalable Vector (SVG)" else "Animated Image (GIF)",
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant
                    )
                    if (isSvg) {
                        TextButton(onClick = onViewRawSource) { Text("Inspect XML") }
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoPlayerViewer(file: File) {
    val context = LocalContext.current
    val player = remember(file.absolutePath) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) {
        onDispose { player.release() }
    }
    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                this.player = player
                useController = true
            }
        },
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    )
}

@Composable
private fun AudioPlayerViewer(file: File) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val player = remember(file.absolutePath) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            prepare()
        }
    }
    DisposableEffect(player) {
        onDispose { player.release() }
    }

    var isPlaying by remember { mutableStateOf(false) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var speed by remember { mutableFloatStateOf(1f) }

    LaunchedEffect(player) {
        while (isActive) {
            isPlaying = player.isPlaying
            positionMs = player.currentPosition.coerceAtLeast(0L)
            durationMs = player.duration.coerceAtLeast(0L)
            delay(250L)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = scheme.surfaceContainerLow,
            border = BorderStroke(1.dp, scheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(file.name, style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
                val maxMs = durationMs.coerceAtLeast(1L).toFloat()
                com.bit.ui.components.BitSlider(
                    value = (positionMs.toFloat() / maxMs).coerceIn(0f, 1f),
                    onValueChange = { frac ->
                        val target = (frac * maxMs).toLong()
                        player.seekTo(target)
                        positionMs = target
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(formatAudioMs(positionMs), style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"), color = scheme.onSurfaceVariant)
                    Text(formatAudioMs(durationMs), style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"), color = scheme.onSurfaceVariant)
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Surface(
                        onClick = {
                            if (player.isPlaying) player.pause() else player.play()
                        },
                        shape = CircleShape,
                        color = scheme.primary,
                        modifier = Modifier.size(56.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                contentDescription = if (isPlaying) "Pause" else "Play",
                                tint = scheme.onPrimary,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0.75f, 1f, 1.5f, 2f).forEach { spd ->
                            FilterChip(
                                selected = speed == spd,
                                onClick = {
                                    speed = spd
                                    player.setPlaybackSpeed(spd)
                                },
                                label = { Text("${spd}x") }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfPagedViewer(file: File) {
    val scheme = MaterialTheme.colorScheme
    var pageCount by remember { mutableIntStateOf(0) }
    var pageIndex by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var matchingPages by remember { mutableStateOf<List<Int>>(emptyList()) }
    var scale by remember(pageIndex) { mutableFloatStateOf(1f) }
    var offset by remember(pageIndex) { mutableStateOf(Offset.Zero) }

    val renderedBitmap by produceState<ImageBitmap?>(initialValue = null, file.absolutePath, pageIndex) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        pageCount = renderer.pageCount
                        val safeIdx = pageIndex.coerceIn(0, (renderer.pageCount - 1).coerceAtLeast(0))
                        if (renderer.pageCount > 0) {
                            renderer.openPage(safeIdx).use { page ->
                                val w = (page.width * 2).coerceIn(600, 1800)
                                val h = (page.height * 2).coerceIn(600, 2600)
                                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                val canvas = android.graphics.Canvas(bmp)
                                canvas.drawColor(android.graphics.Color.WHITE)
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                bmp.asImageBitmap()
                            }
                        } else null
                    }
                }
            }.getOrNull()
        }
    }

    LaunchedEffect(searchQuery, file.absolutePath) {
        val q = searchQuery.trim()
        if (q.length < 2) {
            matchingPages = emptyList()
            return@LaunchedEffect
        }
        matchingPages = withContext(Dispatchers.IO) {
            runCatching {
                PDDocument.load(file).use { doc ->
                    val stripper = PDFTextStripper()
                    val hits = mutableListOf<Int>()
                    for (p in 1..doc.numberOfPages) {
                        stripper.startPage = p
                        stripper.endPage = p
                        if (stripper.getText(doc).contains(q, ignoreCase = true)) {
                            hits += (p - 1)
                        }
                    }
                    hits
                }
            }.getOrDefault(emptyList())
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search inside PDF…") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            if (matchingPages.isNotEmpty()) {
                TextButton(onClick = {
                    val next = matchingPages.firstOrNull { it > pageIndex } ?: matchingPages.first()
                    pageIndex = next
                }) {
                    Text("${matchingPages.size} hits")
                }
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(scheme.surfaceContainerLowest)
                .pointerInput(pageIndex) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val s = (scale * zoom).coerceIn(1f, 4f)
                        scale = s
                        offset = if (s > 1.02f) Offset(offset.x + pan.x, offset.y + pan.y) else Offset.Zero
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            renderedBitmap?.let { img ->
                Image(
                    bitmap = img,
                    contentDescription = "PDF page ${pageIndex + 1}",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        }
                )
            } ?: Text("Loading PDF…", color = scheme.onSurfaceVariant)
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            TextButton(enabled = pageIndex > 0, onClick = { pageIndex-- }) { Text("Previous") }
            Text(
                text = "Page ${pageIndex + 1} / ${pageCount.coerceAtLeast(1)}",
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                color = scheme.onSurface
            )
            TextButton(enabled = pageIndex < pageCount - 1, onClick = { pageIndex++ }) { Text("Next") }
        }
    }
}

@Composable
private fun MarkdownPreviewViewer(
    file: File,
    bannerActionLabel: String? = null,
    onBannerAction: (() -> Unit)? = null
) {
    val content by produceState(initialValue = "", file.absolutePath) {
        value = withContext(Dispatchers.IO) {
            runCatching { file.readText().take(250_000) }.getOrDefault("")
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (bannerActionLabel != null && onBannerAction != null) {
            Button(onClick = onBannerAction, modifier = Modifier.fillMaxWidth()) {
                Text(bannerActionLabel)
            }
        }
        MarkdownText(text = content.ifBlank { "_Empty file_" })
    }
}

@Composable
private fun StructuredTreeViewer(file: File) {
    val rawText by produceState(initialValue = "", file.absolutePath) {
        value = withContext(Dispatchers.IO) {
            runCatching { file.readText().take(200_000) }.getOrDefault("")
        }
    }
    val nodes = remember(rawText, file.name) {
        parseStructuredPreviewNodes(file.name, rawText)
    }
    val collapsed = remember { mutableStateMapOf<String, Boolean>() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        items(nodes, key = { it.pathKey }) { node ->
            val parentCollapsed = node.ancestorKeys.any { collapsed[it] == true }
            if (!parentCollapsed) {
                val isCollapsed = collapsed[node.pathKey] == true
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = (node.depth * 14).dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = node.hasChildren) {
                            collapsed[node.pathKey] = !isCollapsed
                        }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (node.hasChildren) {
                        Icon(
                            imageVector = if (isCollapsed) Icons.Outlined.ExpandMore else Icons.Outlined.ExpandLess,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Spacer(Modifier.width(16.dp))
                    }
                    Text(
                        text = node.key,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = MapleMonoFontFamily),
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium
                    )
                    node.value?.let { v ->
                        Text(
                            text = ": $v",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MapleMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

private data class StructuredNode(
    val pathKey: String,
    val ancestorKeys: List<String>,
    val depth: Int,
    val key: String,
    val value: String?,
    val hasChildren: Boolean
)

private fun parseStructuredPreviewNodes(fileName: String, text: String): List<StructuredNode> {
    val trimmed = text.trim()
    val out = mutableListOf<StructuredNode>()
    if (fileName.endsWith(".json", ignoreCase = true) || trimmed.startsWith("{") || trimmed.startsWith("[")) {
        fun walkJson(name: String, v: Any?, depth: Int, ancestors: List<String>, pathKey: String) {
            if (out.size > 600) return
            when (v) {
                is JSONObject -> {
                    out += StructuredNode(pathKey, ancestors, depth, name, "{${v.length()}}", true)
                    val nextAnc = ancestors + pathKey
                    v.keys().forEach { k -> walkJson(k, v.opt(k), depth + 1, nextAnc, "$pathKey.$k") }
                }
                is JSONArray -> {
                    out += StructuredNode(pathKey, ancestors, depth, name, "[${v.length()}]", true)
                    val nextAnc = ancestors + pathKey
                    for (i in 0 until minOf(v.length(), 150)) {
                        walkJson("[$i]", v.opt(i), depth + 1, nextAnc, "$pathKey[$i]")
                    }
                }
                else -> out += StructuredNode(pathKey, ancestors, depth, name, v?.toString() ?: "null", false)
            }
        }
        runCatching {
            if (trimmed.startsWith("{")) walkJson("root", JSONObject(trimmed), 0, emptyList(), "root")
            else if (trimmed.startsWith("[")) walkJson("root", JSONArray(trimmed), 0, emptyList(), "root")
        }.onSuccess { if (out.isNotEmpty()) return out }
    }
    // YAML / TOML key-value line parser fallback
    trimmed.lines().take(500).forEachIndexed { idx, line ->
        val raw = line.trimEnd()
        if (raw.isNotBlank() && !raw.trimStart().startsWith("#")) {
            val indent = raw.takeWhile { it == ' ' }.length / 2
            val clean = raw.trim()
            val eqIdx = clean.indexOf('=').takeIf { it > 0 && clean.indexOf(':') < 0 } ?: clean.indexOf(':')
            if (eqIdx > 0) {
                val k = clean.substring(0, eqIdx).trim()
                val v = clean.substring(eqIdx + 1).trim().takeIf { it.isNotBlank() }
                out += StructuredNode("l_$idx", emptyList(), indent, k, v, false)
            } else {
                out += StructuredNode("l_$idx", emptyList(), indent, clean, null, false)
            }
        }
    }
    return out
}

@Composable
private fun SpreadsheetTableViewer(file: File) {
    val scheme = MaterialTheme.colorScheme
    val delim = remember(file.name) { if (file.name.endsWith(".tsv", ignoreCase = true)) '\t' else ',' }
    val table by produceState(initialValue = emptyList<List<String>>(), file.absolutePath) {
        value = withContext(Dispatchers.IO) {
            runCatching { parseDelimitedTable(file.readText().take(250_000), delim) }.getOrDefault(emptyList())
        }
    }
    var filter by remember { mutableStateOf("") }
    var sortCol by remember { mutableStateOf<Int?>(null) }
    var sortAsc by remember { mutableStateOf(true) }

    val headers = table.firstOrNull().orEmpty()
    val rows = remember(table, filter, sortCol, sortAsc) {
        val body = table.drop(1).filter { row ->
            filter.isBlank() || row.any { it.contains(filter, ignoreCase = true) }
        }
        val col = sortCol
        if (col != null) {
            val sorted = body.sortedWith { a, b ->
                val av = a.getOrElse(col) { "" }
                val bv = b.getOrElse(col) { "" }
                val an = av.toDoubleOrNull()
                val bn = bv.toDoubleOrNull()
                if (an != null && bn != null) an.compareTo(bn) else av.compareTo(bv, ignoreCase = true)
            }
            if (sortAsc) sorted else sorted.reversed()
        } else body
    }

    val hScroll = rememberScrollState()
    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = filter,
            onValueChange = { filter = it },
            placeholder = { Text("Filter ${rows.size} rows…") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        )

        // Sticky header row
        if (headers.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(scheme.surfaceContainerHigh)
                    .horizontalScroll(hScroll)
                    .padding(horizontal = 8.dp, vertical = 10.dp)
            ) {
                headers.forEachIndexed { idx, h ->
                    val marker = if (sortCol == idx) (if (sortAsc) " ↑" else " ↓") else ""
                    Text(
                        text = "$h$marker",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .width(140.dp)
                            .clickable {
                                if (sortCol == idx) sortAsc = !sortAsc else {
                                    sortCol = idx
                                    sortAsc = true
                                }
                            }
                            .padding(horizontal = 6.dp)
                    )
                }
            }
            HorizontalDivider(color = scheme.outlineVariant)
        }

        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(rows.take(500)) { row ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(hScroll)
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    headers.indices.forEach { colIdx ->
                        Text(
                            text = row.getOrElse(colIdx) { "" },
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .width(140.dp)
                                .padding(horizontal = 6.dp)
                        )
                    }
                }
                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.25f))
            }
        }
    }
}

private fun parseDelimitedTable(text: String, delim: Char): List<List<String>> {
    val rows = mutableListOf<List<String>>()
    val currentRow = mutableListOf<String>()
    val cell = StringBuilder()
    var inQuotes = false
    var i = 0
    while (i < text.length && rows.size < 600) {
        val c = text[i]
        when {
            c == '"' -> {
                if (inQuotes && i + 1 < text.length && text[i + 1] == '"') {
                    cell.append('"')
                    i++
                } else {
                    inQuotes = !inQuotes
                }
            }
            c == delim && !inQuotes -> {
                currentRow += cell.toString().trim()
                cell.clear()
            }
            (c == '\n' || c == '\r') && !inQuotes -> {
                if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                currentRow += cell.toString().trim()
                cell.clear()
                if (currentRow.any { it.isNotEmpty() }) rows += currentRow.toList()
                currentRow.clear()
            }
            else -> cell.append(c)
        }
        i++
    }
    if (cell.isNotEmpty() || currentRow.isNotEmpty()) {
        currentRow += cell.toString().trim()
        rows += currentRow
    }
    return rows
}

@Composable
private fun ArchiveBrowserViewer(file: File) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    var search by remember { mutableStateOf("") }
    var extracting by remember { mutableStateOf(false) }

    val entries by produceState(initialValue = emptyList<ArchiveItemInfo>(), file.absolutePath) {
        value = withContext(Dispatchers.IO) { readArchiveEntries(file) }
    }
    val filtered = remember(entries, search) {
        if (search.isBlank()) entries else entries.filter { it.path.contains(search, ignoreCase = true) }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Filter ${entries.size} entries…") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(
                enabled = !extracting && entries.isNotEmpty(),
                onClick = {
                    extracting = true
                    scope.launch {
                        val destDir = File(
                            file.parentFile ?: file,
                            file.nameWithoutExtension.ifBlank { "extracted" }
                        )
                        val count = withContext(Dispatchers.IO) { extractArchiveSafely(file, destDir) }
                        extracting = false
                        Toast.makeText(
                            context,
                            if (count > 0) "Extracted $count files to ${destDir.name}/" else "Extraction failed",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            ) {
                Icon(Icons.Outlined.Unarchive, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (extracting) "Extracting…" else "Extract")
            }
        }

        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(filtered.take(400), key = { it.path }) { item ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = if (item.isDirectory) Icons.Outlined.FolderOpen else TnIcons.FileText,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = item.path,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurface,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!item.isDirectory && item.sizeBytes >= 0) {
                        Text(
                            text = formatViewerSize(item.sizeBytes),
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant
                        )
                    }
                }
                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.25f))
            }
        }
    }
}

private fun openArchiveStream(file: File): ArchiveInputStream<*>? {
    val name = file.name.lowercase(Locale.US)
    val raw = BufferedInputStream(FileInputStream(file))
    val unpacked = when {
        name.endsWith(".tar.gz") || name.endsWith(".tgz") -> BufferedInputStream(GzipCompressorInputStream(raw))
        name.endsWith(".tar.bz2") || name.endsWith(".tbz2") -> BufferedInputStream(BZip2CompressorInputStream(raw))
        name.endsWith(".tar.xz") || name.endsWith(".txz") -> BufferedInputStream(XZCompressorInputStream(raw))
        else -> raw
    }
    return ArchiveStreamFactory().createArchiveInputStream(unpacked)
}

private fun readArchiveEntries(file: File): List<ArchiveItemInfo> = runCatching {
    val items = mutableListOf<ArchiveItemInfo>()
    openArchiveStream(file)?.use { ais ->
        var entry: ArchiveEntry? = ais.nextEntry
        while (entry != null && items.size < 1000) {
            items += ArchiveItemInfo(entry.name, entry.isDirectory, entry.size)
            entry = ais.nextEntry
        }
    }
    items
}.getOrDefault(emptyList())

private fun extractArchiveSafely(file: File, destDir: File): Int = runCatching {
    destDir.mkdirs()
    val canonDest = destDir.canonicalFile
    var count = 0
    openArchiveStream(file)?.use { ais ->
        var entry = ais.nextEntry
        while (entry != null) {
            val outFile = File(canonDest, entry.name).canonicalFile
            if (outFile.path.startsWith(canonDest.path + File.separator)) {
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos -> ais.copyTo(fos) }
                    count++
                }
            }
            entry = ais.nextEntry
        }
    }
    count
}.getOrDefault(0)

@Composable
private fun FontSpecimenViewer(file: File) {
    val scheme = MaterialTheme.colorScheme
    val fontFamily = remember(file.absolutePath) {
        runCatching { FontFamily(Typeface.createFromFile(file)) }.getOrNull() ?: FontFamily.Default
    }
    val sample = "The quick brown fox jumps over the lazy dog"
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "ABCDEFGHIJKLMNOPQRSTUVWXYZ\nabcdefghijklmnopqrstuvwxyz\n0123456789 !@#\$%^&*()",
            fontFamily = fontFamily,
            fontSize = 18.sp,
            lineHeight = 26.sp,
            color = scheme.onSurface
        )
        HorizontalDivider(color = scheme.outlineVariant)
        listOf(14, 18, 24, 34).forEach { sz ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${sz}sp", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                Text(
                    text = sample,
                    fontFamily = fontFamily,
                    fontSize = sz.sp,
                    lineHeight = (sz * 1.3f).sp,
                    color = scheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun BinaryHexViewer(
    file: File,
    onOpenExternally: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val hexLines by produceState(initialValue = emptyList<String>(), file.absolutePath) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val maxBytes = minOf(file.length(), 65_536L).toInt()
                val bytes = ByteArray(maxBytes)
                FileInputStream(file).use { it.read(bytes) }
                val lines = ArrayList<String>((maxBytes + 15) / 16)
                var offset = 0
                while (offset < bytes.size) {
                    val end = minOf(offset + 16, bytes.size)
                    val hexPart = (offset until end).joinToString(" ") { b ->
                        String.format(Locale.US, "%02X", bytes[b].toInt() and 0xFF)
                    }.padEnd(47)
                    val asciiPart = (offset until end).joinToString("") { b ->
                        val ch = bytes[b].toInt() and 0xFF
                        if (ch in 32..126) ch.toChar().toString() else "."
                    }
                    lines += String.format(Locale.US, "%08X  %s  |%s|", offset, hexPart, asciiPart)
                    offset += 16
                }
                lines
            }.getOrDefault(emptyList())
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Binary preview (first 64 KB)",
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant
            )
            TextButton(onClick = onOpenExternally) {
                Text("Open externally")
            }
        }
        SelectionContainer {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp)
            ) {
                items(hexLines) { row ->
                    Text(
                        text = row,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = MapleMonoFontFamily),
                        color = scheme.onSurface,
                        softWrap = false
                    )
                }
            }
        }
    }
}

private fun formatViewerSize(bytes: Long): String = when {
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024f)
    else -> String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f))
}

private fun formatAudioMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format(Locale.US, "%d:%02d", mins, secs)
}
