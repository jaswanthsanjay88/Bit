package com.bit.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import com.bit.ui.files.CodeTokenColors
import com.bit.ui.files.CodeTokenizer
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.AppleTokens
import com.bit.ui.theme.LocalBitHaptics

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
    val haptics = LocalBitHaptics.current
    val scheme = MaterialTheme.colorScheme

    val statusText = when {
        awaitingApproval -> "Awaiting approval"
        draft.stage == CodeDraftStage.FAILED -> {
            if (!draft.failureReason.isNullOrBlank()) "Failed (${draft.failureReason})" else "Failed"
        }
        draft.stage == CodeDraftStage.GENERATING -> "Generating draft"
        draft.stage == CodeDraftStage.SAVED -> "Saved"
        draft.tool.contains("write") -> "Writing"
        else -> "Editing"
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        draft.workspaceName?.let {
            Text(
                text = it,
                style = AppleTokens.Typography.rowDetail,
                color = AppleTokens.textSecondary,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }

        val fileList = draft.files.ifEmpty {
            listOf(LiveCodeFile("File arriving…", 0, 0, emptyList()))
        }

        fileList.forEach { file ->
            key(draft.id, file.path) {
                var expanded by rememberSaveable(draft.id, file.path) { mutableStateOf(draft.stage != CodeDraftStage.SAVED && file.lines.isNotEmpty()) }
                val chevronRotation by animateFloatAsState(
                    targetValue = if (expanded) 90f else 0f,
                    animationSpec = AppleTokens.Motion.snappy,
                    label = "code_card_chevron"
                )

                Surface(
                    shape = AppleTokens.cardShape,
                    color = AppleTokens.card,
                    border = BorderStroke(AppleTokens.hairline, AppleTokens.separator.copy(alpha = AppleTokens.hairlineAlpha)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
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
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                            ) {
                                // 29dp Monochrome Category Tile for File Tools
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(AppleTokens.tileSize)
                                        .background(AppleTokens.categoryTint("file"), AppleTokens.tileShape)
                                ) {
                                    Icon(
                                        imageVector = TnIcons.Edit,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = AppleTokens.glyph
                                    )
                                }

                                Spacer(Modifier.width(12.dp))

                                // Filename & Path
                                CodeFileName(
                                    path = file.path,
                                    modifier = Modifier.weight(1f)
                                )

                                Spacer(Modifier.width(8.dp))

                                // Delta lines counter (+N neutral, -N in soft red, tabular figures)
                                if (draft.comparisonAvailable || draft.stage != CodeDraftStage.SAVED) {
                                    if (file.added > 0) {
                                        AnimatedLineCount(count = file.added, sign = '+', color = AppleTokens.textSecondary)
                                        Spacer(Modifier.width(4.dp))
                                    }
                                    if (file.removed > 0) {
                                        AnimatedLineCount(count = file.removed, sign = '-', color = AppleTokens.failure)
                                        Spacer(Modifier.width(4.dp))
                                    }
                                }

                                // Status indicator
                                when (draft.stage) {
                                    CodeDraftStage.SAVED -> Icon(
                                        imageVector = TnIcons.Check,
                                        contentDescription = "Saved",
                                        tint = AppleTokens.success,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    CodeDraftStage.FAILED -> Icon(
                                        imageVector = TnIcons.X,
                                        contentDescription = if (!draft.failureReason.isNullOrBlank()) "Failed: ${draft.failureReason}" else "Failed",
                                        tint = AppleTokens.failure,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    else -> CircularProgressIndicator(
                                        strokeWidth = 2.dp,
                                        color = AppleTokens.textSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }

                                Icon(
                                    imageVector = TnIcons.ChevronRight,
                                    contentDescription = if (expanded) "Collapse preview" else "Expand preview",
                                    tint = AppleTokens.textSecondary,
                                    modifier = Modifier
                                        .padding(start = 4.dp)
                                        .size(18.dp)
                                        .rotate(chevronRotation)
                                )
                            }
                        }

                        // Expandable Code Box
                        AnimatedVisibility(
                            visible = expanded,
                            enter = fadeIn(AppleTokens.Motion.fade) + expandVertically(AppleTokens.Motion.spatial),
                            exit = fadeOut(AppleTokens.Motion.fade) + shrinkVertically(AppleTokens.Motion.spatial)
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
                                if (autoFollow && draft.stage != CodeDraftStage.SAVED) {
                                    verticalScroll.scrollTo(verticalScroll.maxValue)
                                }
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = AppleTokens.tileInset, end = 14.dp, bottom = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                HorizontalDivider(
                                    color = AppleTokens.separator.copy(alpha = AppleTokens.hairlineAlpha),
                                    modifier = Modifier.padding(bottom = 6.dp)
                                )

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "${detectLanguage(file.path)} · ${file.path}",
                                        style = AppleTokens.Typography.rowDetail,
                                        color = AppleTokens.textSecondary
                                    )

                                    if (file.lines.isNotEmpty()) {
                                        Text(
                                            text = "${file.lines.size} lines",
                                            style = AppleTokens.Typography.tabularCounter,
                                            color = AppleTokens.textSecondary
                                        )
                                    }
                                }

                                if (!draft.failureReason.isNullOrBlank()) {
                                    Text(
                                        text = "Reason: ${draft.failureReason}",
                                        style = AppleTokens.Typography.rowDetail,
                                        color = AppleTokens.failure,
                                        modifier = Modifier.padding(vertical = 2.dp)
                                    )
                                }

                                // Code preview box
                                Surface(
                                    color = AppleTokens.raised,
                                    shape = AppleTokens.tileShape,
                                    modifier = Modifier.fillMaxWidth()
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
                                            file.lines.forEach { line ->
                                                CodePreviewLine(line, file.path)
                                            }
                                        }
                                    }
                                }

                                // Open file button if callback provided
                                val openEditorLocal = com.bit.ui.screen.workspace.LocalOpenEditor.current
                                if (file.path.isNotBlank()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End
                                    ) {
                                        TextButton(
                                            onClick = {
                                                haptics.selection()
                                                onOpenFile?.invoke(file.path)
                                                    ?: onOpenInEditor?.invoke(file.path)
                                                    ?: openEditorLocal.invoke(file.path)
                                            },
                                            modifier = Modifier.heightIn(min = 48.dp),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                        ) {
                                            Icon(
                                                imageVector = TnIcons.Code,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = "Open file",
                                                style = AppleTokens.Typography.rowDetail.copy(fontWeight = FontWeight.SemiBold),
                                                color = MaterialTheme.colorScheme.primary
                                            )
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

@Composable
private fun CodeFileName(path: String, modifier: Modifier = Modifier) {
    val name = path.substringAfterLast('/')
    val folder = path.substringBeforeLast('/', "")

    Column(modifier = modifier) {
        Text(
            text = name,
            style = AppleTokens.Typography.rowTitle,
            color = AppleTokens.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (folder.isNotBlank()) {
            Text(
                text = "$folder/",
                style = AppleTokens.Typography.rowDetail,
                color = AppleTokens.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun AnimatedLineCount(count: Int, sign: Char, color: Color) {
    val displayed by animateIntAsState(
        targetValue = count,
        animationSpec = AppleTokens.Motion.intFade,
        label = "animated_line_count"
    )
    Text(
        text = "$sign$displayed",
        style = AppleTokens.Typography.tabularCounter,
        color = color
    )
}

@Composable
private fun CodePreviewLine(line: LiveCodeLine, path: String) {
    val scheme = MaterialTheme.colorScheme
    val addedColor = AppleTokens.success
    val tint = when (line.sign) {
        '+' -> addedColor
        '-' -> scheme.error
        else -> scheme.onSurface
    }

    val dark = CodeTokenColors.isDarkSurface(scheme.surface)
    val highlighted = remember(line.text, path, dark, scheme.onSurface) {
        buildAnnotatedString {
            append(line.text)
            val langConfig = CodeTokenizer.langFor(path.lowercase())
            CodeTokenizer.tokenizeLine(langConfig, line.text).forEach { token ->
                if (token.start >= 0 && token.end <= line.text.length && token.start <= token.end) {
                    addStyle(
                        SpanStyle(color = CodeTokenColors.of(token.type, dark, scheme.onSurface)),
                        token.start,
                        token.end
                    )
                }
            }
        }
    }

    val backgroundTint = when (line.sign) {
        '+' -> addedColor.copy(alpha = 0.08f)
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
