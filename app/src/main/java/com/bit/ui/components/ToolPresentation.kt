/*
 * Copyright (c) 2026 BIT Project. All rights reserved.
 * Licensed under the Apache License, Version 2.0.
 */

package com.bit.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bit.R
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.AppleTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import android.graphics.BitmapFactory

enum class ToolActivityKind { READ, SEARCH, EDIT, COMMAND, VERIFY, WEB, QUESTION, SUBAGENT, MEMORY, OTHER }

data class ToolPresentation(
    val title: String,
    val action: String,
    val detail: String? = null,
    val kind: ToolActivityKind = ToolActivityKind.OTHER
)

fun toolPresentation(
    toolName: String,
    argumentsJson: String,
    resultText: String? = null,
    isError: Boolean = false
): ToolPresentation {
    val norm = toolName.lowercase().trim()
    val args = runCatching { JSONObject(argumentsJson) }.getOrNull()

    fun arg(key: String): String? = args?.optString(key)?.takeIf { it.isNotBlank() }
    fun target(defaultKey: String = "path"): String =
        arg(defaultKey) ?: arg("file") ?: arg("filePath") ?: "file"
    fun leaf(p: String): String = p.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\').ifBlank { p }

    fun okTitle(success: String, failure: String = success): String = when {
        resultText == null -> success
        isError -> failure
        else -> success
    }

    return when {
        norm.contains("write_file") || norm.contains("create_file") -> {
            val path = target()
            ToolPresentation(
                title = if (resultText == null) "Create ${leaf(path)}" else okTitle("Created ${leaf(path)}", "Failed to create ${leaf(path)}"),
                action = "Creating $path…",
                detail = path,
                kind = ToolActivityKind.EDIT
            )
        }
        norm.contains("edit_file") || norm.contains("str_replace") -> {
            val path = target()
            ToolPresentation(
                title = if (resultText == null) "Edit ${leaf(path)}" else okTitle("Edited ${leaf(path)}", "Edit failed: ${leaf(path)}"),
                action = "Editing $path…",
                detail = path,
                kind = ToolActivityKind.EDIT
            )
        }
        norm.contains("apply_patch") || norm.contains("patch") -> {
            ToolPresentation(
                title = if (resultText == null) "Apply patch" else okTitle("Applied patch", "Patch failed"),
                action = "Applying patch…",
                kind = ToolActivityKind.EDIT
            )
        }
        norm.contains("read_file") || norm.contains("file_info") -> {
            val path = target()
            ToolPresentation(
                title = "Read ${leaf(path)}",
                action = "Reading $path…",
                detail = path,
                kind = ToolActivityKind.READ
            )
        }
        norm.contains("list_dir") || norm.contains("list_files") -> {
            val path = target()
            ToolPresentation(
                title = "List ${leaf(path).ifBlank { "workspace" }}",
                action = "Listing $path…",
                detail = path,
                kind = ToolActivityKind.READ
            )
        }
        norm.contains("search_files") || norm.contains("grep") -> {
            val query = arg("query") ?: arg("pattern") ?: "code"
            ToolPresentation(
                title = "Search \"$query\"",
                action = "Searching for $query…",
                detail = query,
                kind = ToolActivityKind.SEARCH
            )
        }
        norm.contains("shell") || norm.contains("bash") || norm.contains("terminal") -> {
            val cmd = arg("command")?.trim() ?: "command"
            val shortCmd = cmd.substringBefore('\n').take(40)
            ToolPresentation(
                title = shortCmd,
                action = "Running $shortCmd…",
                detail = if (cmd.length > 40) cmd else null,
                kind = ToolActivityKind.COMMAND
            )
        }
        norm.contains("todo") -> {
            ToolPresentation(
                title = "Update tasks",
                action = "Updating task list…",
                kind = ToolActivityKind.OTHER
            )
        }
        norm.contains("browser") || norm.contains("web") -> {
            val url = arg("url") ?: "web page"
            ToolPresentation(
                title = "Browse $url",
                action = "Navigating to $url…",
                detail = url,
                kind = ToolActivityKind.WEB
            )
        }
        norm.contains("task") || norm.contains("subagent") -> {
            val desc = arg("description") ?: arg("prompt") ?: "subagent"
            ToolPresentation(
                title = "Subagent: ${desc.take(30)}",
                action = "Running subagent…",
                detail = desc,
                kind = ToolActivityKind.SUBAGENT
            )
        }
        norm.contains("pkg_install") || norm.contains("install") -> {
            val pkg = arg("package") ?: arg("name") ?: "package"
            ToolPresentation(
                title = "Install $pkg",
                action = "Installing $pkg…",
                detail = pkg,
                kind = ToolActivityKind.OTHER
            )
        }
        else -> {
            ToolPresentation(
                title = norm,
                action = "Running $norm…",
                detail = argumentsJson.take(60),
                kind = ToolActivityKind.OTHER
            )
        }
    }
}

fun toolIcon(name: String): ImageVector {
    val norm = name.lowercase().trim()
    return when {
        norm.contains("shell") || norm.contains("terminal") || norm.contains("bash") || norm.contains("exec") -> TnIcons.Terminal
        norm.contains("read") || norm.contains("file_info") -> TnIcons.FileText
        norm.contains("write") || norm.contains("edit") || norm.contains("patch") -> TnIcons.Edit
        norm.contains("list") || norm.contains("dir") || norm.contains("folder") -> TnIcons.Folder
        norm.contains("search") || norm.contains("grep") || norm.contains("find") -> TnIcons.Search
        norm.contains("browser") || norm.contains("web") || norm.contains("fetch") || norm.contains("http") -> TnIcons.Globe
        norm.contains("todo") -> TnIcons.Check
        norm.contains("pkg") || norm.contains("install") -> TnIcons.Package
        norm.contains("git") || norm.contains("pull_request") -> TnIcons.Code
        norm.contains("task") || norm.contains("subagent") -> TnIcons.Sparkles
        else -> TnIcons.Settings
    }
}

fun activeToolIds(
    allCallIds: List<String>,
    completedCallIds: Set<String>,
    runningIds: Set<String>
): Set<String> = allCallIds.filter { id ->
    id in runningIds && id !in completedCallIds
}.toSet()

fun prettyArgs(argumentsJson: String): String = runCatching {
    val trimmed = argumentsJson.trim()
    if (trimmed.startsWith("{")) {
        JSONObject(trimmed).toString(2).take(3000)
    } else if (trimmed.startsWith("[")) {
        JSONArray(trimmed).toString(2).take(3000)
    } else {
        argumentsJson.take(3000)
    }
}.getOrDefault(argumentsJson.take(3000))

@Composable
fun MonoBlock(text: String, modifier: Modifier = Modifier) {
    Surface(
        color = AppleTokens.raised,
        shape = AppleTokens.tileShape,
        modifier = modifier.fillMaxWidth()
    ) {
        Text(
            text = text,
            style = AppleTokens.Typography.monoCode,
            color = AppleTokens.textPrimary,
            modifier = Modifier
                .padding(10.dp)
                .heightIn(max = 260.dp)
                .verticalScroll(rememberScrollState())
                .horizontalScroll(rememberScrollState())
        )
    }
}

private val LINE_PATTERN = Regex("^(?s)(.+?):(\\d+): (.+)$")

@Composable
fun ClickableOutput(
    text: String,
    onOpenFile: (path: String, line: Int?) -> Unit,
    modifier: Modifier = Modifier
) {
    val lines = remember(text) { text.lines() }
    val matches = remember(lines) { lines.map { LINE_PATTERN.find(it) } }

    Column(modifier = modifier.fillMaxWidth()) {
        lines.take(200).forEachIndexed { index, raw ->
            val match = matches[index]
            if (match != null) {
                val (path, lineNum, content) = match.destructured
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenFile(path, lineNum.toIntOrNull()) }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "$path:$lineNum",
                        style = AppleTokens.Typography.monoCode,
                        color = AppleTokens.glyph
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = content,
                        style = AppleTokens.Typography.monoCode,
                        color = AppleTokens.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                Text(
                    text = raw,
                    style = AppleTokens.Typography.monoCode,
                    color = AppleTokens.textSecondary
                )
            }
        }
        if (lines.size > 200) {
            Text(
                text = stringResource(R.string.ui_more_lines, (lines.size - 200).toString()),
                style = AppleTokens.Typography.rowDetail,
                color = AppleTokens.textTertiary,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

@Composable
fun ToolCallProgress(
    modifier: Modifier = Modifier,
    color: Color = AppleTokens.glyph
) {
    LinearProgressIndicator(
        modifier = modifier
            .fillMaxWidth()
            .height(2.dp),
        color = color,
        trackColor = AppleTokens.separator.copy(alpha = AppleTokens.hairlineAlpha)
    )
}

@Composable
fun <T> CardHistory(
    entries: List<T>,
    key: (T) -> String,
    content: @Composable (T) -> Unit
) {
    if (entries.size <= 12) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            entries.forEach { entry ->
                androidx.compose.runtime.key(key(entry)) {
                    content(entry)
                }
            }
        }
    } else {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.65f).dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(entries, key = key) { entry ->
                content(entry)
            }
        }
    }
}

@Composable
fun ImagePreviewDialog(
    imageFile: File,
    onDismiss: () -> Unit
) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, imageFile) {
        value = withContext(Dispatchers.IO) {
            if (!imageFile.exists()) return@withContext null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(imageFile.absolutePath, bounds)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2048) sample *= 2
            val bmp = BitmapFactory.decodeFile(
                imageFile.absolutePath,
                BitmapFactory.Options().apply { inSampleSize = sample }
            )
            bmp?.asImageBitmap()
        }
    }

    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 6f)
                        offset = if (scale <= 1.01f) Offset.Zero else offset + pan
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            val img = bitmap
            if (img != null) {
                androidx.compose.foundation.Image(
                    bitmap = img,
                    contentDescription = stringResource(R.string.ui_open_image),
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
            } else {
                CircularProgressIndicator(color = Color.White, modifier = Modifier.size(28.dp))
            }

            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .systemBarsPadding()
                    .padding(8.dp)
            ) {
                Icon(TnIcons.X, contentDescription = stringResource(R.string.ui_collapse), tint = Color.White)
            }
        }
    }
}
