package com.bit.ui.screen.home

import android.graphics.BitmapFactory
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.bit.models.messages.Messages
import com.bit.ui.components.ExpandCollapseIcon
import com.bit.ui.components.GlassCard
import com.bit.ui.components.MarkdownText
import com.bit.ui.components.UserBubbleShape
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.Glass
import com.bit.ui.theme.Motion
import kotlinx.coroutines.delay
import android.util.Base64
import com.bit.global.Standards
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.unit.sp
import com.bit.ui.components.InlineColors
import com.bit.ui.components.buildInlineFormatted
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign

// ── UserMessageBubble ──

private val userImageBitmapCache = android.util.LruCache<String, androidx.compose.ui.graphics.ImageBitmap>(50)

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun UserMessageBubble(
    message: Messages,
    editable: Boolean = false,
    onLongClick: ((Messages) -> Unit)? = null
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val storeNames = remember(message.content.imageData, message.content.imageRefNames) {
        message.content.resolvedImageStoreNames()
    }
    val imageBitmaps = remember(message.content.imageData, storeNames) {
        if (storeNames.isNotEmpty()) {
            val store = com.bit.data.ImageStore.getInstance(context)
            storeNames.mapNotNull { name ->
                synchronized(userImageBitmapCache) {
                    userImageBitmapCache.get(name)?.let { return@mapNotNull it }
                }
                val file = store.savedImageFile(name) ?: return@mapNotNull null
                runCatching {
                    val bmp = BitmapFactory.decodeFile(file.absolutePath) ?: return@mapNotNull null
                    bmp.asImageBitmap().also { imgBmp ->
                        synchronized(userImageBitmapCache) {
                            userImageBitmapCache.put(name, imgBmp)
                        }
                    }
                }.getOrNull()
            }
        } else {
            val b64 = message.content.imageData?.takeIf { it.isNotBlank() }
            if (b64 != null) {
                val cached = synchronized(userImageBitmapCache) { userImageBitmapCache.get(b64) }
                if (cached != null) listOf(cached)
                else {
                    val decoded = try {
                        val bytes = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()?.also { imgBmp ->
                            synchronized(userImageBitmapCache) {
                                userImageBitmapCache.put(b64, imgBmp)
                            }
                        }
                    } catch (_: Exception) {
                        null
                    }
                    listOfNotNull(decoded)
                }
            } else {
                emptyList()
            }
        }
    }

    val (visibleText, attachmentChips) = remember(message.content.content) {
        com.bit.util.FileAttachments.splitForDisplay(message.content.content.trim())
    }

    val chatLayout = com.bit.ui.theme.LocalChatLayoutPrefs.current
    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = chatLayout.sideMarginDp.dp, vertical = 2.dp),
        contentAlignment = Alignment.CenterEnd
    ) {
        val bubbleMaxWidth = minOf(560.dp, maxWidth * 0.80f)
        val bubbleShape = MaterialTheme.shapes.large

        val haptics = com.bit.ui.theme.LocalBitHaptics.current
        Column(horizontalAlignment = Alignment.End) {
            Surface(
                modifier = Modifier
                    .widthIn(min = 40.dp, max = bubbleMaxWidth)
                    .then(
                        if (onLongClick != null) {
                            Modifier.combinedClickable(
                                onClick = {},
                                onLongClick = {
                                    haptics.selection()
                                    onLongClick(message)
                                }
                            )
                        } else Modifier
                    ),
                shape = bubbleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface
            ) {
            Column {
                if (imageBitmaps.size == 1) {
                    Image(
                        bitmap = imageBitmaps.first(),
                        contentDescription = "User attached image",
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 240.dp)
                            .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)),
                        contentScale = ContentScale.Crop
                    )
                } else if (imageBitmaps.size > 1) {
                    Row(
                        modifier = Modifier
                            .padding(start = 10.dp, end = 10.dp, top = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        imageBitmaps.forEach { bmp ->
                            Image(
                                bitmap = bmp,
                                contentDescription = "User attached image",
                                modifier = Modifier
                                    .size(96.dp)
                                    .clip(RoundedCornerShape(10.dp)),
                                contentScale = ContentScale.Crop
                            )
                        }
                    }
                }
                if (attachmentChips.isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier.padding(
                            start = 12.dp,
                            end = 12.dp,
                            top = if (imageBitmaps.isNotEmpty()) 8.dp else 10.dp,
                            bottom = if (visibleText.isNotBlank()) 0.dp else 10.dp
                        ),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        attachmentChips.forEach { chip ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = if (chip.workspacePath != null) TnIcons.Folder else TnIcons.FileText,
                                        contentDescription = null,
                                        modifier = Modifier.size(13.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = chip.name,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1
                                    )
                                    if (chip.sizeLabel.isNotBlank()) {
                                        Text(
                                            text = "· ${chip.sizeLabel}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (visibleText.isNotBlank()) {
                    SelectionContainer {
                        val userBody = MaterialTheme.typography.bodyLarge
                        androidx.compose.material3.ProvideTextStyle(
                            userBody.copy(
                                fontWeight = FontWeight.Normal,
                                lineHeight = (userBody.fontSize.value * chatLayout.lineSpacingMultiplier).sp
                            )
                        ) {
                            UserMessageContent(
                                text = visibleText,
                                modifier = Modifier.padding(
                                    horizontal = 15.dp,
                                    vertical = 10.dp
                                )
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
private fun UserMessageContent(
    text: String,
    modifier: Modifier = Modifier
) {
    val slashCommandRegex = remember { Regex("""(?<=^|\s)/([a-zA-Z0-9_-]+)""") }
    val hasSlash = remember(text) { text.contains("/") && slashCommandRegex.containsMatchIn(text) }

    if (!hasSlash) {
        MarkdownText(
            text = text,
            modifier = modifier
        )
    } else {
        val matches = remember(text) { slashCommandRegex.findAll(text).toList() }
        val primary = MaterialTheme.colorScheme.primary
        val primaryContainer = MaterialTheme.colorScheme.primaryContainer
        val isDark = com.bit.ui.theme.LocalDarkMode.current
        val surfaceContainer = MaterialTheme.colorScheme.surfaceContainerHighest
        val onSurface = MaterialTheme.colorScheme.onSurface
        val inlineColors = remember(isDark, surfaceContainer, onSurface, primary) {
            InlineColors(
                codeBg = if (isDark) surfaceContainer.copy(alpha = 0.65f) else surfaceContainer.copy(alpha = 0.85f),
                codeTextColor = onSurface,
                highlightBg = primary.copy(alpha = 0.25f),
                mathColor = primary
            )
        }

        val annotatedString = remember(text, primary, primaryContainer, inlineColors) {
            buildAnnotatedString {
                var cursor = 0
                matches.forEachIndexed { index, match ->
                    val start = match.range.first
                    val end = match.range.last + 1
                    val slug = match.groupValues[1]

                    if (start > cursor) {
                        append(buildInlineFormatted(text.substring(cursor, start), inlineColors))
                    }

                    // Inline badge token: [icon] slug
                    val inlineId = "cmd_icon_$index"
                    appendInlineContent(id = inlineId, alternateText = "/")
                    withStyle(
                        SpanStyle(
                            color = primary,
                            background = primaryContainer.copy(alpha = 0.75f),
                            fontWeight = FontWeight.Bold
                        )
                    ) {
                        append(slug)
                    }

                    cursor = end
                }
                if (cursor < text.length) {
                    append(buildInlineFormatted(text.substring(cursor), inlineColors))
                }
            }
        }

        val inlineContent = remember(matches, primary, primaryContainer) {
            matches.mapIndexed { index, match ->
                val slug = match.groupValues[1]
                val iconVector = when (slug.lowercase()) {
                    "search", "web-search" -> TnIcons.Search
                    "image", "draw", "paint" -> TnIcons.Sparkles
                    "terminal", "bash", "cmd" -> TnIcons.Terminal
                    "storage", "memory" -> TnIcons.Database
                    "code", "dev" -> TnIcons.Code
                    else -> TnIcons.Sparkles
                }
                val inlineId = "cmd_icon_$index"
                inlineId to InlineTextContent(
                    Placeholder(
                        width = 18.sp,
                        height = 18.sp,
                        placeholderVerticalAlign = PlaceholderVerticalAlign.Center
                    )
                ) {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .background(
                                color = primaryContainer.copy(alpha = 0.85f),
                                shape = RoundedCornerShape(4.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = iconVector,
                            contentDescription = null,
                            modifier = Modifier.size(11.dp),
                            tint = primary
                        )
                    }
                }
            }.toMap()
        }

        Text(
            text = annotatedString,
            inlineContent = inlineContent,
            style = MaterialTheme.typography.bodyLarge.copy(
                fontWeight = FontWeight.Normal,
                lineHeight = 22.sp
            ),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = modifier
        )
    }
}

// ── AssistantStreamingBubble ──

@Composable
internal fun AssistantStreamingBubble(
    message: Messages? = null,
    text: String,
    thinkingEnabled: Boolean = false,
    suppressThinking: Boolean = false,
    onLongClick: ((Messages) -> Unit)? = null,
    modelName: String = "",
    provider: String = "",
    tokenRate: Float = 0f,
    reasoningTokens: Int = 0
) {
    if (text.isEmpty()) {
        if (!suppressThinking) {
            GeneratingIndicator(thinkingEnabled = thinkingEnabled)
        }
    } else {
        val cleanDisplayed = remember(text) {
            com.bit.ui.components.markdown.MarkdownPreprocessor.stripRawToolCallTagsPreservingWhitespace(text)
        }
        val parsedMessage = remember(cleanDisplayed) { parseThinkingTags(cleanDisplayed) }
        val streamingState = remember { com.bit.ui.components.markdown.StreamingMarkdownRenderState() }

        LaunchedEffect(parsedMessage.actualContent.isNotEmpty()) {
            if (parsedMessage.actualContent.isNotEmpty()) {
                android.util.Log.w(
                    "BIT_PERF",
                    "PERF_UI_STREAMING_BUBBLE_SHOWN len=${parsedMessage.actualContent.length} preview='${parsedMessage.actualContent.take(24)}'"
                )
            }
        }
        LaunchedEffect(parsedMessage.actualContent) {
            streamingState.offer(parsedMessage.actualContent, isStreaming = true)
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = Standards.SpacingSm),
            verticalArrangement = Arrangement.spacedBy(Standards.SpacingSm)
        ) {
            val hasThinking = parsedMessage.thinkingContent != null || parsedMessage.isThinkingInProgress
            if (hasThinking) {
                ThinkingBlock(
                    thinkingText = parsedMessage.thinkingContent ?: "",
                    isStreaming = parsedMessage.isThinkingInProgress,
                    tokens = reasoningTokens
                )
            }

            if (parsedMessage.actualContent.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Standards.SpacingMd)
                ) {
                    val bodyStyle = MaterialTheme.typography.bodyLarge
                    val bodyColor = MaterialTheme.colorScheme.onSurface
                    com.bit.ui.components.markdown.IncrementalStreamingMarkdownView(
                        state = streamingState,
                        modifier = Modifier.fillMaxWidth(),
                        renderLiveTail = { tailText ->
                            Text(
                                text = tailText,
                                style = bodyStyle,
                                color = bodyColor,
                                modifier = Modifier.padding(horizontal = Standards.SpacingXs)
                            )
                        }
                    ) { blockText ->
                        MarkdownText(text = blockText)
                    }
                }
            }
        }
    }
}

// ── ImageMessageBubble ──

/**
 * Detect if a decoded bitmap is solid black (or nearly solid black, < 15 brightness per channel).
 * This occurs when remote Stable Diffusion safety checkers zero-out an image on flagged prompts,
 * or when VAE NaN outputs cause blank frames.
 */
private fun isBitmapAllBlack(bitmap: android.graphics.Bitmap): Boolean {
    val width = bitmap.width
    val height = bitmap.height
    if (width <= 0 || height <= 0) return false

    val stepX = (width / 32).coerceAtLeast(1)
    val stepY = (height / 32).coerceAtLeast(1)

    for (x in 0 until width step stepX) {
        for (y in 0 until height step stepY) {
            val pixel = bitmap.getPixel(x, y)
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            if (r > 15 || g > 15 || b > 15) {
                return false
            }
        }
    }
    return true
}

@Composable
internal fun ImageMessageBubble(message: Messages, imageBlurEnabled: Boolean = false) {
    var isImageRevealed by remember(imageBlurEnabled) { mutableStateOf(!imageBlurEnabled) }
    var showFullscreenDialog by remember { mutableStateOf(false) }

    Column(
        verticalArrangement = Arrangement.spacedBy(Standards.SpacingSm),
        modifier = Modifier.padding(Standards.SpacingMd)
    ) {
        message.content.imagePrompt?.let { prompt ->
            val cleanDisplayPrompt = prompt.replace(Regex("^(?i)(generate\\s+image|create\\s+image|/image|/draw|/paint)[:\\s]*"), "").trim()
            Text(
                text = "Prompt: $cleanDisplayPrompt",
                style = MaterialTheme.typography.bodySmall,
                color = Glass.TextSecondary,
                modifier = Modifier.padding(horizontal = Standards.SpacingXs)
            )
        }

        message.content.imageData?.let { rawBase64 ->
            val bitmap = remember(rawBase64) {
                try {
                    val cleanB64 = if (rawBase64.contains(",")) {
                        rawBase64.substringAfter(",")
                    } else {
                        rawBase64
                    }.replace("\\s".toRegex(), "")
                    val imageBytes = Base64.decode(cleanB64, Base64.DEFAULT)
                    BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
                } catch (e: Exception) {
                    null
                }
            }

            if (bitmap != null) {
                val isAllBlack = remember(bitmap) { isBitmapAllBlack(bitmap) }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(Standards.RadiusLg))
                        .clickable {
                            if (!isImageRevealed) {
                                isImageRevealed = true
                            } else {
                                showFullscreenDialog = true
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxSize()
                            .border(1.dp, Glass.BorderSubtle, RoundedCornerShape(Standards.RadiusLg)),
                        shape = RoundedCornerShape(Standards.RadiusLg),
                        color = Glass.Surface
                    ) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = message.content.content,
                            modifier = Modifier
                                .fillMaxSize()
                                .then(
                                    if (!isImageRevealed) Modifier.blur(radius = 60.dp)
                                    else Modifier
                                ),
                            contentScale = ContentScale.Crop
                        )
                    }

                    // Soft frosted glass veil when image is blurred (never pitch black!)
                    if (!isImageRevealed) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.45f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = Glass.SurfaceElevated.copy(alpha = 0.85f),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Glass.BorderActive)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = TnIcons.Eye,
                                        contentDescription = "Reveal image",
                                        modifier = Modifier.size(18.dp),
                                        tint = Glass.TextPrimary
                                    )
                                    Text(
                                        text = "Tap to reveal",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Glass.TextPrimary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }

                // If remote API/diffusers returned an all-black image due to safety filter or VAE NaN
                if (isAllBlack) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = Standards.SpacingXs),
                        shape = RoundedCornerShape(Standards.RadiusMd),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f))
                    ) {
                        Row(
                            modifier = Modifier.padding(Standards.SpacingMd),
                            horizontalArrangement = Arrangement.spacedBy(Standards.SpacingSm),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = TnIcons.AlertTriangle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp).padding(top = 2.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "Blank / Black Image Detected",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.error,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "The image model returned a completely black image. This occurs when the safety filter flags sensitive keywords in the prompt (e.g. minors, beach, swimwear) or due to model precision limits. Try rephrasing your prompt.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Glass.TextSecondary
                                )
                            }
                        }
                    }
                }

                // Fullscreen Lightbox Dialog
                if (showFullscreenDialog) {
                    androidx.compose.ui.window.Dialog(
                        onDismissRequest = { showFullscreenDialog = false },
                        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.92f))
                                .clickable { showFullscreenDialog = false },
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                bitmap = bitmap.asImageBitmap(),
                                contentDescription = message.content.content,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(Standards.SpacingMd)
                                    .clip(RoundedCornerShape(Standards.RadiusLg)),
                                contentScale = ContentScale.Fit
                            )

                            // Close button
                            IconButton(
                                onClick = { showFullscreenDialog = false },
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(24.dp)
                                    .background(Glass.SurfaceElevated.copy(alpha = 0.7f), CircleShape)
                            ) {
                                Icon(
                                    imageVector = TnIcons.X,
                                    contentDescription = "Close",
                                    tint = Glass.TextPrimary
                                )
                            }
                        }
                    }
                }
            } else {
                // Bitmap decode error fallback
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f),
                    shape = RoundedCornerShape(Standards.RadiusLg),
                    color = Glass.Surface,
                    border = androidx.compose.foundation.BorderStroke(1.dp, Glass.BorderSubtle)
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(Standards.SpacingMd),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = TnIcons.AlertTriangle,
                            contentDescription = "Image decode failed",
                            tint = Glass.TextMuted,
                            modifier = Modifier.size(32.dp)
                        )
                        Spacer(Modifier.height(Standards.SpacingSm))
                        Text(
                            text = "Unable to load image preview",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Glass.TextSecondary
                        )
                    }
                }
            }
        }

        message.content.imageSeed?.let { seed ->
            Text(
                text = "Seed: $seed",
                style = MaterialTheme.typography.labelSmall,
                color = Glass.TextMuted,
                modifier = Modifier.padding(horizontal = Standards.SpacingXs)
            )
        }
    }
}

// ── ThinkingBlock ──

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun ThinkingBlock(
    thinkingText: String,
    isStreaming: Boolean = false,
    tokens: Int = 0,
    stateKey: String? = null
) {
    val blockKey = stateKey ?: "think_${thinkingText.hashCode()}"
    var isExpanded by rememberSaveable(blockKey) { mutableStateOf(false) }
    val reduceMotion = com.bit.ui.motion.LocalBitMotionPolicy.current.reduceMotion
    val haptics = com.bit.ui.theme.LocalBitHaptics.current
    val context = androidx.compose.ui.platform.LocalContext.current

    // Live elapsed timer tracking
    val startTime = remember(blockKey) { System.currentTimeMillis() }
    var elapsedMs by remember(blockKey) { mutableLongStateOf(0L) }

    LaunchedEffect(isStreaming) {
        if (isStreaming) {
            while (true) {
                elapsedMs = System.currentTimeMillis() - startTime
                kotlinx.coroutines.delay(200)
            }
        }
    }

    val elapsedSeconds = (elapsedMs / 1000f)

    // Debug token counts hidden from main stream (BIT v2 Mandatory fixes)
    val labelText = when {
        isStreaming && elapsedSeconds >= 1f -> "Thinking · ${elapsedSeconds.toInt()}s"
        isStreaming -> "Thinking…"
        elapsedSeconds >= 1f -> "Thought for ${elapsedSeconds.toInt()}s"
        else -> "Thought for 1s"
    }

    val chevronRotation by animateFloatAsState(
        targetValue = if (isExpanded) 90f else 0f,
        animationSpec = tween(if (reduceMotion) 0 else 180),
        label = "thinking_chevron"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp)
    ) {
        // Collapsed row: accessible 48dp touch height, readable contrast
        Row(
            modifier = Modifier
                .wrapContentWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    haptics.selection()
                    isExpanded = !isExpanded
                }
                .padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = labelText,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Icon(
                imageVector = TnIcons.ChevronRight,
                contentDescription = if (isExpanded) "Collapse thinking" else "Expand thinking",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(14.dp)
                    .rotate(chevronRotation)
            )
        }

        // Expanded content: compact, indented block with thin left border and 48dp copy target
        AnimatedVisibility(
            visible = isExpanded,
            enter = if (reduceMotion) EnterTransition.None else fadeIn() + expandVertically(),
            exit = if (reduceMotion) ExitTransition.None else fadeOut() + shrinkVertically()
        ) {
            val outlineVariant = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 6.dp, top = 2.dp, bottom = 4.dp)
                    .drawBehind {
                        drawLine(
                            color = outlineVariant,
                            start = Offset(0f, 0f),
                            end = Offset(0f, size.height),
                            strokeWidth = 1.5.dp.toPx()
                        )
                    }
                    .combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                        onLongClick = {
                            haptics.selection()
                            try {
                                val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                val clip = android.content.ClipData.newPlainText("Thinking", thinkingText)
                                clipboard.setPrimaryClip(clip)
                                android.widget.Toast.makeText(context, "Copied thinking", android.widget.Toast.LENGTH_SHORT).show()
                            } catch (_: Exception) {}
                        }
                    )
                    .padding(start = 10.dp, top = 2.dp, bottom = 2.dp, end = 4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    SelectionContainer(modifier = Modifier.weight(1f)) {
                        Text(
                            text = thinkingText.trim(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontFamily = FontFamily.Default
                        )
                    }
                    IconButton(
                        onClick = {
                            haptics.selection()
                            try {
                                val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                val clip = android.content.ClipData.newPlainText("Thinking", thinkingText)
                                clipboard.setPrimaryClip(clip)
                                android.widget.Toast.makeText(context, "Copied thinking", android.widget.Toast.LENGTH_SHORT).show()
                            } catch (_: Exception) {}
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = TnIcons.Copy,
                            contentDescription = "Copy thinking",
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
