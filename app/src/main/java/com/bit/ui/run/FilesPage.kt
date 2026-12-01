package com.bit.ui.run

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bit.agent.harness.coding.Diff
import com.bit.agent.harness.coding.DiffLineType
import com.bit.agent.harness.coding.SessionFileChange
import com.bit.agent.harness.coding.ShadowGitManager
import com.bit.ui.icons.TnIcons
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.MapleMonoFontFamily
import com.bit.ui.theme.extendedColors
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class DiffDisplayMode(val label: String) {
    UNIFIED("Unified"),
    SPLIT("Split")
}

/**
 * Full-screen File Changes page launched from [RunStreamItem.ChangesCard], "Show full" on live edits,
 * or after-run pills. Provides file switcher pills, Unified/Split diff mode, hunk navigation,
 * Open file, and Copy path.
 */
@Composable
fun FilesChangedDialog(
    files: ImmutableList<SessionFileChange>,
    workspaceRoot: File? = null,
    previewImagePaths: ImmutableList<String> = persistentListOf(),
    initialSelectedPath: String? = null,
    onOpenFile: (String) -> Unit = {},
    onUndoAll: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val listState = rememberLazyListState()

    var displayMode by remember { mutableStateOf(DiffDisplayMode.UNIFIED) }
    var focusedPath by remember(initialSelectedPath, files) {
        mutableStateOf(
            initialSelectedPath?.takeIf { sel -> files.any { it.relPath == sel } }
                ?: files.firstOrNull()?.relPath
        )
    }
    val expandedPaths = remember(initialSelectedPath, files) {
        mutableStateMapOf<String, Boolean>().apply {
            val autoExpand = focusedPath ?: if (files.size == 1) files.first().relPath else null
            if (autoExpand != null) this[autoExpand] = true
        }
    }

    LaunchedEffect(focusedPath) {
        val target = focusedPath ?: return@LaunchedEffect
        val idx = files.indexOfFirst { it.relPath == target }
        if (idx >= 0) {
            expandedPaths[target] = true
            listState.animateScrollToItem(idx)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = scheme.surface
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 720.dp)
                        .fillMaxSize()
                ) {
                    // Header with floating back button, title, Unified/Split toggle, and Undo
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            onClick = onDismiss,
                            shape = CircleShape,
                            color = scheme.surfaceContainerLowest,
                            border = BorderStroke(1.dp, scheme.outlineVariant),
                            modifier = Modifier
                                .size(48.dp)
                                .semantics { contentDescription = "Back" }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = TnIcons.ChevronLeft,
                                    contentDescription = null,
                                    tint = scheme.onSurface,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "File changes",
                                style = MaterialTheme.typography.titleLarge,
                                color = scheme.onSurface,
                                maxLines = 1
                            )
                            Text(
                                text = "${files.size} ${if (files.size == 1) "file" else "files"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant
                            )
                        }

                        SingleChoiceSegmentedButtonRow {
                            DiffDisplayMode.entries.forEachIndexed { idx, mode ->
                                SegmentedButton(
                                    selected = displayMode == mode,
                                    onClick = { displayMode = mode },
                                    shape = SegmentedButtonDefaults.itemShape(idx, DiffDisplayMode.entries.size),
                                    icon = {}
                                ) {
                                    Text(mode.label, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }

                        if (onUndoAll != null) {
                            TextButton(
                                onClick = {
                                    onUndoAll()
                                    onDismiss()
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Undo", color = scheme.primary)
                            }
                        }
                    }

                    // File switcher bar when >1 file changed
                    if (files.size > 1) {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(files, key = { "switcher_${it.relPath}" }) { entry ->
                                val isSel = entry.relPath == focusedPath
                                val name = entry.relPath.substringAfterLast('/')
                                FilterChip(
                                    selected = isSel,
                                    onClick = {
                                        focusedPath = entry.relPath
                                        expandedPaths[entry.relPath] = true
                                        val idx = files.indexOfFirst { it.relPath == entry.relPath }
                                        if (idx >= 0) {
                                            scope.launch { listState.animateScrollToItem(idx) }
                                        }
                                    },
                                    label = {
                                        Text(
                                            text = "$name +${entry.added}/-${entry.removed}",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = scheme.primaryContainer,
                                        selectedLabelColor = scheme.onPrimaryContainer
                                    )
                                )
                            }
                        }
                    }

                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                            .drawWithContent {
                                drawContent()
                                val fadePx = 28.dp.toPx().coerceAtMost(size.height * 0.15f)
                                if (fadePx > 0f) {
                                    drawRect(
                                        brush = Brush.verticalGradient(
                                            0f to Color.Transparent,
                                            1f to Color.Black,
                                            startY = 0f,
                                            endY = fadePx
                                        ),
                                        blendMode = BlendMode.DstIn
                                    )
                                }
                            },
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val previewPath = previewImagePaths.firstOrNull()
                        if (!previewPath.isNullOrBlank()) {
                            item(key = "files_preview_header") {
                                FilePreviewHeaderImage(path = previewPath)
                            }
                        }

                        if (files.isEmpty()) {
                            item(key = "files_empty") {
                                Text(
                                    text = "No Changes",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = scheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 24.dp)
                                )
                            }
                        } else {
                            items(files, key = { it.relPath }) { change ->
                                val isExpanded = expandedPaths[change.relPath] == true
                                FileDiffAccordionRow(
                                    change = change,
                                    workspaceRoot = workspaceRoot,
                                    isExpanded = isExpanded,
                                    displayMode = displayMode,
                                    reduceMotion = reduceMotion,
                                    positiveColor = ext.positive,
                                    positiveContainer = ext.positiveContainer,
                                    onPositiveContainer = ext.onPositiveContainer,
                                    onToggle = {
                                        expandedPaths[change.relPath] = !isExpanded
                                    },
                                    onOpenFile = { onOpenFile(change.relPath) },
                                    onCopyPath = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("File path", change.relPath))
                                        Toast.makeText(context, "Copied path", Toast.LENGTH_SHORT).show()
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilePreviewHeaderImage(path: String) {
    val bmp by produceState<ImageBitmap?>(initialValue = null, path) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val f = File(path)
                if (f.exists() && f.isFile) android.graphics.BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap()
                else null
            }.getOrNull()
        }
    }
    bmp?.let { image ->
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 200.dp)
        ) {
            Image(
                bitmap = image,
                contentDescription = "Run verification preview",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun FileDiffAccordionRow(
    change: SessionFileChange,
    workspaceRoot: File?,
    isExpanded: Boolean,
    displayMode: DiffDisplayMode,
    reduceMotion: Boolean,
    positiveColor: Color,
    positiveContainer: Color,
    onPositiveContainer: Color,
    onToggle: () -> Unit,
    onOpenFile: () -> Unit,
    onCopyPath: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val chevronRot by animateFloatAsState(
        targetValue = if (isExpanded) 90f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "file_chevron"
    )
    val fileName = remember(change.relPath) { change.relPath.substringAfterLast('/') }
    val folderPath = remember(change.relPath) {
        change.relPath.substringBeforeLast('/', "").ifBlank { "workspace" }
    }
    val extBadge = remember(fileName) {
        fileName.substringAfterLast('.', "").uppercase().take(3).ifBlank { "TXT" }
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = scheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, scheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = scheme.surfaceContainerHigh,
                    modifier = Modifier.size(width = 34.dp, height = 24.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = extBadge,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MapleMonoFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurfaceVariant
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = fileName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = folderPath,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (change.added > 0) {
                        Text(
                            text = "+${change.added}",
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = positiveColor,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (change.removed > 0) {
                        Text(
                            text = "-${change.removed}",
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = scheme.error,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Icon(
                        imageVector = TnIcons.ChevronRight,
                        contentDescription = if (isExpanded) "Collapse diff" else "Expand diff",
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(18.dp)
                            .rotate(if (reduceMotion) (if (isExpanded) 90f else 0f) else chevronRot)
                    )
                }
            }

            AnimatedVisibility(
                visible = isExpanded,
                enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(140)) + expandVertically(spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow)),
                exit = if (reduceMotion) ExitTransition.None else fadeOut(tween(100)) + shrinkVertically(spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow))
            ) {
                InlineExpandedFileDiff(
                    change = change,
                    workspaceRoot = workspaceRoot,
                    displayMode = displayMode,
                    positiveContainer = positiveContainer,
                    onPositiveContainer = onPositiveContainer,
                    onOpenFile = onOpenFile,
                    onCopyPath = onCopyPath
                )
            }
        }
    }
}

@Composable
private fun InlineExpandedFileDiff(
    change: SessionFileChange,
    workspaceRoot: File?,
    displayMode: DiffDisplayMode,
    positiveContainer: Color,
    onPositiveContainer: Color,
    onOpenFile: () -> Unit,
    onCopyPath: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val diffText by produceState<String?>(initialValue = null, change.relPath, workspaceRoot) {
        value = withContext(Dispatchers.IO) {
            val root = workspaceRoot ?: return@withContext null
            val diskFile = File(root, change.relPath)
            val shadowDir = ShadowGitManager.resolveShadowStorage(root)
            val snapshotsDir = File(shadowDir, "snapshots")
            val latestSnap = snapshotsDir.listFiles()?.filter { it.isDirectory }?.maxByOrNull { it.lastModified() }
                ?: File(File(root, ".bit"), "shadow_snapshots").listFiles()?.filter { it.isDirectory }?.maxByOrNull { it.lastModified() }
            val snapFile = latestSnap?.let { File(it, change.relPath) }
            val oldText = if (snapFile != null && snapFile.exists() && snapFile.isFile) {
                runCatching { snapFile.readText() }.getOrDefault("")
            } else ""
            val newText = if (diskFile.exists() && diskFile.isFile) {
                runCatching { diskFile.readText() }.getOrDefault("")
            } else ""
            val raw = when {
                change.isDeleted -> Diff.unified(oldText, "", change.relPath)
                change.isNew -> Diff.unified("", newText, change.relPath)
                else -> Diff.unified(oldText, newText, change.relPath)
            }
            raw.takeIf { it.isNotBlank() }
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        HorizontalDivider(color = scheme.outlineVariant)
        val parsed = remember(diffText) { diffText?.let { Diff.parseUnified(it) } }
        val hunks = parsed?.hunks ?: emptyList()
        var currentHunkIdx by remember(change.relPath, hunks.size) { mutableIntStateOf(0) }

        // Action & Hunk navigation strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (hunks.size > 1) {
                Text(
                    text = "Hunk ${currentHunkIdx + 1}/${hunks.size}",
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = scheme.onSurfaceVariant
                )
                IconButton(
                    onClick = { if (currentHunkIdx > 0) currentHunkIdx-- },
                    enabled = currentHunkIdx > 0,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(TnIcons.ChevronUp, contentDescription = "Previous hunk", modifier = Modifier.size(16.dp))
                }
                IconButton(
                    onClick = { if (currentHunkIdx < hunks.lastIndex) currentHunkIdx++ },
                    enabled = currentHunkIdx < hunks.lastIndex,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(TnIcons.ChevronDown, contentDescription = "Next hunk", modifier = Modifier.size(16.dp))
                }
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onCopyPath, modifier = Modifier.heightIn(min = 40.dp)) {
                Text("Copy path", color = scheme.onSurfaceVariant)
            }
            TextButton(onClick = onOpenFile, modifier = Modifier.heightIn(min = 40.dp)) {
                Text("Open file", color = scheme.primary)
            }
        }

        if (hunks.isEmpty()) {
            Text(
                text = "No text diff available",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
            )
        } else {
            val activeLines = hunks.getOrNull(currentHunkIdx)?.lines ?: hunks.flatMap { it.lines }
            UnifiedOrSplitDiffBlock(
                lines = activeLines,
                displayMode = displayMode,
                positiveContainer = positiveContainer,
                onPositiveContainer = onPositiveContainer
            )
        }
    }
}

/**
 * Shared Unified / Split side-by-side diff renderer reused by [FilesChangedDialog] and [com.bit.ui.screen.workspace.WorkspaceGitTab].
 */
@Composable
fun UnifiedOrSplitDiffBlock(
    lines: List<com.bit.agent.harness.coding.DiffLine>,
    displayMode: DiffDisplayMode,
    positiveContainer: Color,
    onPositiveContainer: Color,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    if (displayMode == DiffDisplayMode.UNIFIED) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(vertical = 6.dp)
        ) {
            lines.take(200).forEach { line ->
                val bg = when (line.type) {
                    DiffLineType.ADD -> positiveContainer
                    DiffLineType.REMOVE -> scheme.errorContainer
                    DiffLineType.CONTEXT, DiffLineType.HEADER -> Color.Transparent
                }
                val fg = when (line.type) {
                    DiffLineType.ADD -> onPositiveContainer
                    DiffLineType.REMOVE -> scheme.onErrorContainer
                    DiffLineType.CONTEXT, DiffLineType.HEADER -> scheme.onSurfaceVariant
                }
                val num = (line.newNum ?: line.oldNum)?.toString().orEmpty()
                val prefix = when (line.type) {
                    DiffLineType.ADD -> "+"
                    DiffLineType.REMOVE -> "-"
                    DiffLineType.CONTEXT -> " "
                    DiffLineType.HEADER -> "@"
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(bg)
                        .padding(horizontal = 12.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = num.padStart(3),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = MapleMonoFontFamily),
                        color = scheme.onSurfaceVariant.copy(alpha = 0.72f)
                    )
                    Text(
                        text = "$prefix ${line.text}",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = MapleMonoFontFamily),
                        color = fg
                    )
                }
            }
        }
    } else {
        val oldLines = lines.filter { it.type != DiffLineType.ADD }
        val newLines = lines.filter { it.type != DiffLineType.REMOVE }
        val rowCount = maxOf(oldLines.size, newLines.size).coerceAtMost(140)
        Column(
            modifier = modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(vertical = 6.dp)
        ) {
            for (idx in 0 until rowCount) {
                val left = oldLines.getOrNull(idx)
                val right = newLines.getOrNull(idx)
                Row(modifier = Modifier.fillMaxWidth()) {
                    val lBg = if (left?.type == DiffLineType.REMOVE) scheme.errorContainer else Color.Transparent
                    val lFg = if (left?.type == DiffLineType.REMOVE) scheme.onErrorContainer else scheme.onSurfaceVariant
                    Row(
                        modifier = Modifier
                            .widthIn(min = 240.dp)
                            .background(lBg)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = (left?.oldNum?.toString() ?: "").padStart(3),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MapleMonoFontFamily),
                            color = scheme.onSurfaceVariant.copy(alpha = 0.65f)
                        )
                        Text(
                            text = left?.text ?: "",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MapleMonoFontFamily),
                            color = lFg,
                            softWrap = false
                        )
                    }
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(18.dp)
                            .background(scheme.outlineVariant)
                    )
                    val rBg = if (right?.type == DiffLineType.ADD) positiveContainer else Color.Transparent
                    val rFg = if (right?.type == DiffLineType.ADD) onPositiveContainer else scheme.onSurfaceVariant
                    Row(
                        modifier = Modifier
                            .widthIn(min = 240.dp)
                            .background(rBg)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = (right?.newNum?.toString() ?: "").padStart(3),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MapleMonoFontFamily),
                            color = scheme.onSurfaceVariant.copy(alpha = 0.65f)
                        )
                        Text(
                            text = right?.text ?: "",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MapleMonoFontFamily),
                            color = rFg,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}
