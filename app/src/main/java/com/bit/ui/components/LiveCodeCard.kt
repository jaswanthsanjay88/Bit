package com.bit.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bit.agent.harness.coding.CodeDraftStage
import com.bit.agent.harness.coding.LiveCodeDraft
import com.bit.agent.harness.coding.LiveCodeFile
import com.bit.agent.harness.coding.LiveCodeLine
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.LocalBitHaptics
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun LiveCodeCard(
    draft: LiveCodeDraft,
    awaitingApproval: Boolean = false,
    onOpenFile: ((String) -> Unit)? = null,
    onOpenInEditor: ((String) -> Unit)? = null,
    onPreviewInBrowser: ((String) -> Unit)? = null,
    onRevert: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptics = LocalBitHaptics.current
    val scheme = MaterialTheme.colorScheme
    var showRevertConfirm by rememberSaveable(draft.id) { mutableStateOf(false) }

    if (showRevertConfirm) {
        AlertDialog(
            onDismissRequest = { showRevertConfirm = false },
            title = {
                Text(
                    text = "Revert file changes?",
                    style = MaterialTheme.typography.titleMedium
                )
            },
            text = {
                Text(
                    text = "Revert files changed in this turn? This will restore files to their state before the agent turn.",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRevertConfirm = false
                        onRevert?.invoke()
                    }
                ) {
                    Text(
                        text = "Revert",
                        color = scheme.error,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showRevertConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    val action = when {
        awaitingApproval -> "Awaiting approval"
        draft.stage == CodeDraftStage.FAILED -> "Not saved"
        draft.tool.contains("write") -> if (draft.stage == CodeDraftStage.SAVED) "Wrote" else "Writing"
        else -> if (draft.stage == CodeDraftStage.SAVED) "Edited" else "Editing"
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        draft.workspaceName?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.labelSmall,
                color = scheme.primary,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }

        val fileList = draft.files.ifEmpty {
            listOf(LiveCodeFile("File arriving…", 0, 0, emptyList()))
        }

        fileList.forEach { file ->
            key(draft.id, file.path) {
                var expanded by rememberSaveable(draft.id, file.path) { mutableStateOf(draft.stage != CodeDraftStage.SAVED) }
                val chevronRotation by animateFloatAsState(
                    targetValue = if (expanded) 180f else 0f,
                    animationSpec = tween(200),
                    label = "code_card_chevron"
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(scheme.surfaceContainerLow.copy(alpha = 0.5f))
                        .border(
                            width = 1.dp,
                            color = scheme.outlineVariant.copy(alpha = 0.35f),
                            shape = RoundedCornerShape(10.dp)
                        )
                ) {
                    // Header Bar
                    Surface(
                        onClick = {
                            haptics.selection()
                            expanded = !expanded
                        },
                        color = Color.Transparent,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Icon(
                                imageVector = if (draft.stage == CodeDraftStage.SAVED) TnIcons.Check else TnIcons.Edit,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = if (draft.stage == CodeDraftStage.FAILED) scheme.error
                                else if (draft.stage == CodeDraftStage.SAVED) Color(0xFF10B981)
                                else scheme.primary
                            )

                            Text(
                                text = action,
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                color = if (draft.stage == CodeDraftStage.FAILED) scheme.error else scheme.onSurfaceVariant
                            )

                            // Extension Badge
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = scheme.primary.copy(alpha = 0.12f),
                                modifier = Modifier.padding(horizontal = 2.dp)
                            ) {
                                Text(
                                    text = file.extension,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace
                                    ),
                                    color = scheme.primary,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                )
                            }

                            // Filename & Path
                            CodeFileName(
                                path = file.path,
                                modifier = Modifier.weight(1f)
                            )

                            // Delta lines counter
                            if (draft.comparisonAvailable || draft.stage != CodeDraftStage.SAVED) {
                                if (file.added > 0 || file.removed == 0) {
                                    AnimatedLineCount(count = file.added, sign = '+', color = Color(0xFF10B981))
                                }
                                if (file.removed > 0) {
                                    AnimatedLineCount(count = file.removed, sign = '-', color = scheme.error)
                                }
                            }

                            Icon(
                                imageVector = TnIcons.ChevronDown,
                                contentDescription = if (expanded) "Collapse preview" else "Expand preview",
                                tint = scheme.onSurfaceVariant.copy(alpha = 0.7f),
                                modifier = Modifier
                                    .size(16.dp)
                                    .rotate(chevronRotation)
                            )
                        }
                    }

                    // Expandable Code Box
                    AnimatedVisibility(
                        visible = expanded,
                        enter = fadeIn(tween(180)) + expandVertically(tween(180)),
                        exit = fadeOut(tween(140)) + shrinkVertically(tween(140))
                    ) {
                        val verticalScroll = rememberScrollState()
                        val horizontalScroll = rememberScrollState()
                        var autoFollow by remember(draft.id, file.path) { mutableStateOf(true) }

                        LaunchedEffect(verticalScroll.isScrollInProgress) {
                            if (verticalScroll.isScrollInProgress && verticalScroll.canScrollForward) {
                                autoFollow = false
                            }
                        }

                        LaunchedEffect(file.lines.size, draft.stage) {
                            if (autoFollow && draft.stage == CodeDraftStage.GENERATING) {
                                verticalScroll.scrollTo(verticalScroll.maxValue)
                            }
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            // Path & Language line
                            Text(
                                text = "${detectLanguage(file.path)} · ${file.path}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace
                                ),
                                color = scheme.onSurfaceVariant.copy(alpha = 0.8f)
                            )

                            // Code Container
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = scheme.surfaceContainerHighest.copy(alpha = 0.5f),
                                border = androidx.compose.foundation.BorderStroke(
                                    0.5.dp,
                                    scheme.outlineVariant.copy(alpha = 0.4f)
                                )
                            ) {
                                SelectionContainer {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = 240.dp)
                                            .verticalScroll(verticalScroll)
                                            .horizontalScroll(horizontalScroll)
                                            .padding(vertical = 6.dp)
                                    ) {
                                        if (file.lines.isEmpty()) {
                                            Text(
                                                text = "Waiting for code stream…",
                                                style = MaterialTheme.typography.bodySmall.copy(
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 12.sp
                                                ),
                                                color = scheme.onSurfaceVariant.copy(alpha = 0.5f),
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        } else {
                                            file.lines.forEach { line ->
                                                CodePreviewLine(line = line, path = file.path)
                                            }
                                        }
                                    }
                                }
                            }

                            // Metadata Status lines
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "≈ ${formatTokens(draft.estimatedTokens)} tool tokens · estimated",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                    color = scheme.onSurfaceVariant.copy(alpha = 0.7f)
                                )

                                if (draft.limited || file.lines.size >= 80) {
                                    Text(
                                        text = "Showing a bounded code preview",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                        color = scheme.onSurfaceVariant.copy(alpha = 0.7f)
                                    )
                                }

                                if (draft.stage != CodeDraftStage.SAVED) {
                                    Text(
                                        text = "Draft · not saved yet",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium
                                        ),
                                        color = Color(0xFFF59E0B)
                                    )
                                }
                            }

                            // Action buttons row
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val isWebFile = remember(file.path) {
                                    val ext = file.path.substringAfterLast('.', "").lowercase()
                                    ext in setOf("html", "htm", "svg")
                                }

                                if (isWebFile) {
                                    val openBrowser = LocalOpenBrowser.current
                                    FilledTonalButton(
                                        onClick = {
                                            haptics.selection()
                                            onPreviewInBrowser?.invoke(file.path) ?: openBrowser(file.path)
                                        },
                                        shape = RoundedCornerShape(6.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.height(32.dp)
                                    ) {
                                        Icon(
                                            imageVector = TnIcons.World,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text("Preview in Browser", fontSize = 12.sp)
                                    }
                                }

                                OutlinedButton(
                                    onClick = {
                                        haptics.selection()
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        val codeText = file.lines.joinToString("\n") { it.text }
                                        clipboard.setPrimaryClip(ClipData.newPlainText("code", codeText))
                                        Toast.makeText(context, "Code copied", Toast.LENGTH_SHORT).show()
                                    },
                                    shape = RoundedCornerShape(6.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.height(32.dp)
                                ) {
                                    Icon(
                                        imageVector = TnIcons.Copy,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Copy Code", fontSize = 12.sp)
                                }

                                val openEditorLocal = com.bit.ui.screen.workspace.LocalOpenEditor.current
                                val canOpenEditor = onOpenInEditor != null || onOpenFile != null || openEditorLocal != null
                                if (canOpenEditor) {
                                    OutlinedButton(
                                        onClick = {
                                            haptics.selection()
                                            onOpenInEditor?.invoke(file.path)
                                                ?: onOpenFile?.invoke(file.path)
                                                ?: openEditorLocal.invoke(file.path)
                                        },
                                        shape = RoundedCornerShape(6.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.height(32.dp)
                                    ) {
                                        Icon(
                                            imageVector = TnIcons.Code,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text("Open in Editor", fontSize = 12.sp)
                                    }
                                }

                                if (draft.stage == CodeDraftStage.SAVED && onRevert != null) {
                                    val hasWs = !draft.workspaceName.isNullOrBlank()
                                    OutlinedButton(
                                        onClick = {
                                            if (hasWs) {
                                                haptics.selection()
                                                showRevertConfirm = true
                                            } else {
                                                Toast.makeText(context, "Cannot revert: no workspace bound to this turn", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        enabled = hasWs,
                                        shape = RoundedCornerShape(6.dp),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            contentColor = if (hasWs) scheme.error else scheme.onSurfaceVariant.copy(alpha = 0.38f),
                                            disabledContentColor = scheme.onSurfaceVariant.copy(alpha = 0.38f)
                                        ),
                                        border = BorderStroke(1.dp, if (hasWs) scheme.error.copy(alpha = 0.5f) else scheme.outlineVariant.copy(alpha = 0.3f)),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.height(32.dp)
                                    ) {
                                        Icon(
                                            imageVector = TnIcons.Undo,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(if (hasWs) "Revert" else "Revert (no workspace)", fontSize = 12.sp)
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

@Composable
private fun CodeFileName(path: String, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val name = path.substringAfterLast('/')
    val folder = path.substringBeforeLast('/', "")

    val label = buildAnnotatedString {
        append(name)
        if (folder.isNotBlank()) {
            pushStyle(SpanStyle(color = scheme.onSurfaceVariant.copy(alpha = 0.6f)))
            append("  $folder/")
            pop()
        }
    }

    Text(
        text = label,
        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

@Composable
private fun AnimatedLineCount(count: Int, sign: Char, color: Color) {
    val displayed by animateIntAsState(
        targetValue = count,
        animationSpec = tween(150),
        label = "animated_line_count"
    )
    Text(
        text = "$sign$displayed",
        style = MaterialTheme.typography.labelSmall.copy(
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        ),
        color = color
    )
}

@Composable
private fun CodePreviewLine(line: LiveCodeLine, path: String) {
    val scheme = MaterialTheme.colorScheme
    val theme = resolveSyntaxTheme()
    val lang = detectLanguage(path)

    val tint = when (line.sign) {
        '+' -> Color(0xFF10B981)
        '-' -> scheme.error
        else -> scheme.onSurface
    }

    val highlighted = remember(line.text, lang, theme) {
        highlightCode(
            code = line.text,
            language = lang,
            theme = theme,
            applyLigatures = false
        )
    }

    val backgroundTint = when (line.sign) {
        '+' -> Color(0xFF10B981).copy(alpha = 0.08f)
        '-' -> scheme.error.copy(alpha = 0.08f)
        else -> Color.Transparent
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(backgroundTint)
            .padding(horizontal = 8.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = if (line.sign == '-') "- " else "${line.sign} ",
            color = tint,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = highlighted,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            softWrap = false
        )
    }
}

private fun detectLanguage(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
    "kt", "kts" -> "Kotlin"
    "java" -> "Java"
    "py", "pyw" -> "Python"
    "ts", "tsx" -> "TypeScript"
    "js", "jsx", "mjs" -> "JavaScript"
    "html", "htm", "vue", "svelte" -> "HTML"
    "xml", "svg" -> "XML"
    "css", "scss", "sass", "less" -> "CSS"
    "json", "jsonc" -> "JSON"
    "yml", "yaml" -> "YAML"
    "sh", "bash", "zsh" -> "Shell"
    "md" -> "Markdown"
    "rs" -> "Rust"
    "go" -> "Go"
    "c", "h" -> "C"
    "cpp", "hpp", "cc" -> "C++"
    else -> "Code"
}

private fun formatTokens(tokens: Int): String = when {
    tokens < 1000 -> "$tokens"
    tokens < 100_000 -> String.format(java.util.Locale.US, "%.1fK", tokens / 1000.0)
    else -> "${tokens / 1000}K"
}
