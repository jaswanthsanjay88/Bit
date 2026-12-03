package com.bit.ui.screen.learn

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bit.data.AppMode
import com.bit.data.AppSettingsDataStore
import com.bit.ui.components.GlassElevation
import com.bit.ui.components.GlassSurface
import com.bit.ui.components.LocalBackdrop
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.screen.settings.AppleSectionHeader
import com.bit.ui.screen.settings.AppleSettingsCard
import com.bit.ui.theme.AppearancePrefs
import com.bit.ui.theme.BitTheme
import com.bit.ui.theme.ColorMode
import com.bit.ui.theme.DesignStyle
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.extendedColors
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.launch

private val LEARN_FILTER_PILLS = listOf(
    "All",
    "Start here",
    "Models and keys",
    "Agent and tools",
    "Privacy",
    "Appearance",
    "Saved"
)

private fun learnFilterBucket(lesson: LearnLesson): String = when {
    lesson.category.equals("Start here", ignoreCase = true) -> "Start here"
    lesson.category.contains("Model", ignoreCase = true) ||
        lesson.category.contains("Local", ignoreCase = true) -> "Models and keys"
    lesson.category.contains("Safety", ignoreCase = true) ||
        lesson.category.contains("Mode", ignoreCase = true) ||
        lesson.category.contains("data", ignoreCase = true) -> "Privacy"
    lesson.category.contains("Make it yours", ignoreCase = true) -> "Appearance"
    else -> "Agent and tools"
}

private fun isAgentOnlyLesson(lesson: LearnLesson): Boolean {
    if (learnFilterBucket(lesson) == "Agent and tools") return true
    val tag = lesson.tag.uppercase()
    return tag in setOf("AGENT", "COMPOSER", "MCP", "GITHUB", "WORKSPACE", "SKILLS", "AUTOMATION")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LearnScreen(
    initialLessonId: String? = null,
    onNavigateBack: () -> Unit,
    onTryInApp: (String) -> Unit
) {
    val context = LocalContext.current
    val repo = remember(context) { LearnRepository(context) }
    val appSettings = remember(context) { AppSettingsDataStore(context) }
    val appMode by appSettings.appMode.collectAsStateWithLifecycle(initialValue = AppMode.BOTH)
    val learnedIds by repo.learnedIds.collectAsStateWithLifecycle()
    val savedIds by repo.savedIds.collectAsStateWithLifecycle()

    var lessons by remember { mutableStateOf<List<LearnLesson>>(emptyList()) }
    var activeLessonId by rememberSaveable { mutableStateOf(initialLessonId?.takeIf { it.isNotBlank() }) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedFilter by rememberSaveable { mutableStateOf("All") }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val haptics = LocalBitHaptics.current
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val indexListState = rememberLazyListState()
    val indexCollapse by com.bit.ui.components.rememberCollapseProgress(indexListState)
    val learnBackdrop = rememberLayerBackdrop()
    var showBottomSearch by remember { mutableStateOf(true) }
    val searchNestedScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < -8f && searchQuery.isEmpty()) showBottomSearch = false
                else if (available.y > 8f) showBottomSearch = true
                return Offset.Zero
            }
        }
    }
    LaunchedEffect(indexListState.firstVisibleItemIndex, indexListState.firstVisibleItemScrollOffset) {
        if (indexListState.firstVisibleItemIndex == 0 && indexListState.firstVisibleItemScrollOffset < 24) {
            showBottomSearch = true
        }
    }

    LaunchedEffect(Unit) {
        lessons = repo.loadLessons()
    }

    val activeLesson = remember(lessons, activeLessonId) {
        activeLessonId?.let { id -> lessons.firstOrNull { it.id == id } }
    }

    BackHandler {
        if (activeLesson != null) {
            activeLessonId = null
        } else {
            onNavigateBack()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            val scheme = MaterialTheme.colorScheme
            val titleAlpha = if (activeLesson != null) {
                1f
            } else {
                ((indexCollapse - 0.35f) / 0.45f).coerceIn(0f, 1f)
            }
            com.bit.ui.components.BitHeaderRow(
                title = if (activeLesson != null) activeLesson.tag else "Learn BIT",
                titleAlpha = titleAlpha,
                onBack = {
                    if (activeLesson != null) {
                        activeLessonId = null
                    } else {
                        onNavigateBack()
                    }
                },
                backgroundColor = scheme.background,
                actions = {
                    if (activeLesson != null) {
                        val isSaved = savedIds.contains(activeLesson.id)
                        com.bit.ui.components.LiquidGlassCircleToggle(
                            checked = isSaved,
                            icon = if (isSaved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                            contentDescription = if (isSaved) "Remove bookmark" else "Save lesson",
                            onCheckedChange = {
                                val nowSaved = repo.toggleSaved(activeLesson.id)
                                scope.launch {
                                    snackbarHostState.showSnackbar(
                                        if (nowSaved) "Saved to bookmarks" else "Removed bookmark"
                                    )
                                }
                            }
                        )
                    }
                }
            )
        }
    ) { padding ->
        AnimatedContent(
            targetState = activeLesson,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            transitionSpec = {
                val dur = if (reduceMotion) 80 else 180
                fadeIn(tween(dur)) togetherWith fadeOut(tween(dur))
            },
            label = "learn_navigation"
        ) { lesson ->
            if (lesson == null) {
                Box(modifier = Modifier.fillMaxSize()) {
                    androidx.compose.runtime.CompositionLocalProvider(LocalBackdrop provides null) {
                        LearnIndexContent(
                            lessons = lessons,
                            learnedIds = learnedIds,
                            savedIds = savedIds,
                            searchQuery = searchQuery,
                            selectedFilter = selectedFilter,
                            listState = indexListState,
                            collapseProgress = indexCollapse,
                            searchNestedScroll = searchNestedScroll,
                            onFilterSelect = { selectedFilter = it },
                            onOpenLesson = { activeLessonId = it.id },
                            onToggleSave = { repo.toggleSaved(it.id) },
                            modifier = Modifier.layerBackdrop(learnBackdrop)
                        )
                    }
                    LearnBottomSearchPill(
                        backdrop = learnBackdrop,
                        visible = showBottomSearch || searchQuery.isNotEmpty(),
                        reduceMotion = reduceMotion,
                        query = searchQuery,
                        onQueryChange = { searchQuery = it },
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            } else {
                val lessonIdx = lessons.indexOfFirst { it.id == lesson.id }
                val nextLesson = if (lessonIdx >= 0 && lessonIdx + 1 < lessons.size) lessons[lessonIdx + 1] else null
                LearnLessonDetailContent(
                    lesson = lesson,
                    allLessons = lessons,
                    nextLesson = nextLesson,
                    isOfflineOnly = appMode == AppMode.OFFLINE,
                    isLearned = learnedIds.contains(lesson.id),
                    onToggleLearned = {
                        haptics.success()
                        val nowLearned = repo.toggleLearned(lesson.id)
                        Toast.makeText(
                            context,
                            if (nowLearned) "Marked as learned" else "Unmarked as learned",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onCopyPrompt = { text ->
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("BIT prompt", text))
                        scope.launch { snackbarHostState.showSnackbar("Copied prompt") }
                    },
                    onOpenRelated = { relId -> activeLessonId = relId },
                    onTryInApp = { target ->
                        onTryInApp(target)
                    }
                )
            }
        }
    }
}

@Composable
private fun LearnBottomSearchPill(
    backdrop: com.kyant.backdrop.Backdrop,
    visible: Boolean,
    reduceMotion: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val pillOffsetDp by animateDpAsState(
        targetValue = if (visible) 0.dp else 104.dp,
        animationSpec = tween(if (reduceMotion) 80 else 220),
        label = "learn_search_pill_offset"
    )
    GlassSurface(
        shape = RoundedCornerShape(percent = 50),
        backdrop = backdrop,
        interactive = true,
        elevation = GlassElevation.High,
        modifier = modifier
            .imePadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .offset(y = pillOffsetDp)
            .widthIn(max = 560.dp)
            .fillMaxWidth()
            .height(54.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = "Search lessons",
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(19.dp)
            )
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) {
                    Text(
                        text = "Search lessons",
                        style = MaterialTheme.typography.bodyLarge,
                        color = scheme.onSurfaceVariant.copy(alpha = 0.78f)
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface),
                    cursorBrush = SolidColor(scheme.primary),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Clear search",
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun LearnIndexContent(
    lessons: List<LearnLesson>,
    learnedIds: Set<String>,
    savedIds: Set<String>,
    searchQuery: String,
    selectedFilter: String,
    listState: LazyListState,
    collapseProgress: Float,
    searchNestedScroll: NestedScrollConnection = remember { object : NestedScrollConnection {} },
    onFilterSelect: (String) -> Unit,
    onOpenLesson: (LearnLesson) -> Unit,
    onToggleSave: (LearnLesson) -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val haptics = LocalBitHaptics.current
    val filtered = remember(lessons, savedIds, searchQuery, selectedFilter) {
        val q = searchQuery.trim().lowercase()
        lessons.filter { lesson ->
            val matchesFilter = when (selectedFilter) {
                "All" -> true
                "Saved" -> savedIds.contains(lesson.id)
                else -> learnFilterBucket(lesson) == selectedFilter
            }
            val matchesQuery = q.isBlank() ||
                lesson.title.lowercase().contains(q) ||
                lesson.summary.lowercase().contains(q) ||
                lesson.category.lowercase().contains(q) ||
                lesson.tag.lowercase().contains(q)
            matchesFilter && matchesQuery
        }
    }
    val grouped = remember(filtered) { filtered.groupBy { it.category } }
    val learnedCount = lessons.count { learnedIds.contains(it.id) }
    val totalCount = lessons.size.coerceAtLeast(1)
    val nextUnlearned = lessons.firstOrNull { !learnedIds.contains(it.id) } ?: lessons.firstOrNull()

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize()
                .nestedScroll(searchNestedScroll)
                .background(scheme.background),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 0.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            item(key = "learn_large_title") {
                com.bit.ui.components.LargePageTitle(
                    title = "Learn BIT",
                    collapseProgress = collapseProgress,
                    subtitle = "Your guide, at your pace"
                )
            }

            // Featured next-lesson card with soft avatar scene, Start button, and progress bar
            item(key = "learn_hero") {
                AppleSettingsCard {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.horizontalGradient(
                                    listOf(
                                        scheme.primaryContainer.copy(alpha = 0.36f),
                                        scheme.surfaceContainerLow
                                    )
                                )
                            )
                            .padding(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(scheme.primaryContainer.copy(alpha = 0.72f)),
                                contentAlignment = Alignment.Center
                            ) {
                                com.bit.ui.bitbot.CustomizableBitAvatar(
                                    expression = com.bit.ui.bitbot.BitExpression.Happy,
                                    size = 42.dp,
                                    staticBlinkOnly = true
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                if (nextUnlearned != null) {
                                    Text(
                                        text = "${nextUnlearned.title}, ${nextUnlearned.readMinutes} min",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = scheme.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = nextUnlearned.summary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = scheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                } else {
                                    Text(
                                        text = "All lessons complete",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = scheme.onSurface
                                    )
                                }
                            }
                            if (nextUnlearned != null) {
                                Button(
                                    onClick = {
                                        haptics.selection()
                                        onOpenLesson(nextUnlearned)
                                    },
                                    shape = CircleShape,
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                                ) {
                                    Text(if (learnedCount < lessons.size) "Start" else "Review")
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.35f))

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "$learnedCount of ${lessons.size} lessons learned",
                                style = MaterialTheme.typography.labelMedium,
                                color = scheme.onSurfaceVariant
                            )
                            Text(
                                text = "Works offline",
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.primary,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        LinearProgressIndicator(
                            progress = { (learnedCount.toFloat() / totalCount.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(CircleShape),
                            color = scheme.primary,
                            trackColor = scheme.surfaceContainerHighest
                        )
                    }
                }
            }

            // Category filter pills
            item(key = "learn_chips") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LEARN_FILTER_PILLS.forEach { cat ->
                        val selected = selectedFilter == cat
                        val labelText = if (cat == "Saved" && savedIds.isNotEmpty()) {
                            "Saved (${savedIds.size})"
                        } else cat
                        Surface(
                            onClick = {
                                haptics.selection()
                                onFilterSelect(cat)
                            },
                            shape = CircleShape,
                            color = if (selected) scheme.primary else scheme.surfaceContainerHigh,
                            border = if (selected) null else BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.35f)),
                            modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = labelText,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) scheme.onPrimary else scheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            if (grouped.isEmpty()) {
                item(key = "learn_empty") {
                    AppleSettingsCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.MenuBook,
                                contentDescription = null,
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(32.dp)
                            )
                            Text(
                                text = "No matching lessons",
                                style = MaterialTheme.typography.titleMedium,
                                color = scheme.onSurface
                            )
                            Text(
                                text = "Try clearing your search or selecting All.",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                grouped.forEach { (categoryName, items) ->
                    item(key = "cat_$categoryName") {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            AppleSectionHeader(title = categoryName)
                            AppleSettingsCard {
                                items.forEachIndexed { idx, lesson ->
                                    val isLearned = learnedIds.contains(lesson.id)
                                    val isSaved = savedIds.contains(lesson.id)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .defaultMinSize(minHeight = 62.dp)
                                            .clickable {
                                                haptics.selection()
                                                onOpenLesson(lesson)
                                            }
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(percent = 22),
                                            color = if (isLearned) ext.positiveContainer else scheme.primaryContainer,
                                            modifier = Modifier.size(40.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = if (isLearned) Icons.Outlined.Check else categoryIcon(lesson.category),
                                                    contentDescription = null,
                                                    tint = if (isLearned) ext.onPositiveContainer else scheme.onPrimaryContainer,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = lesson.title,
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    fontWeight = FontWeight.Medium,
                                                    color = scheme.onSurface,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false)
                                                )
                                                if (lesson.isDraft) {
                                                    Surface(
                                                        shape = RoundedCornerShape(6.dp),
                                                        color = ext.warningContainer
                                                    ) {
                                                        Text(
                                                            text = "Draft",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = ext.onWarningContainer,
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }
                                            }
                                            Text(
                                                text = "${lesson.readMinutes} min · ${lesson.summary}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = scheme.onSurfaceVariant,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        com.bit.ui.components.LiquidGlassCircleToggle(
                                            checked = isSaved,
                                            icon = if (isSaved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                                            contentDescription = if (isSaved) "Remove bookmark" else "Save lesson",
                                            onCheckedChange = { onToggleSave(lesson) },
                                            visualSize = 34.dp
                                        )
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                            contentDescription = null,
                                            tint = scheme.onSurfaceVariant.copy(alpha = 0.65f),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    if (idx < items.lastIndex) {
                                        HorizontalDivider(
                                            modifier = Modifier.padding(start = 70.dp, end = 16.dp),
                                            color = scheme.outlineVariant.copy(alpha = 0.42f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.navigationBarsPadding().height(20.dp)) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LearnLessonDetailContent(
    lesson: LearnLesson,
    allLessons: List<LearnLesson> = emptyList(),
    nextLesson: LearnLesson? = null,
    isOfflineOnly: Boolean = false,
    isLearned: Boolean,
    onToggleLearned: () -> Unit,
    onCopyPrompt: (String) -> Unit,
    onOpenRelated: (String) -> Unit = {},
    onTryInApp: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val detailContext = LocalContext.current
    val relatedLessons = remember(lesson.relatedIds, allLessons) {
        if (lesson.relatedIds.isEmpty() || allLessons.isEmpty()) emptyList()
        else lesson.relatedIds.mapNotNull { rid -> allLessons.firstOrNull { it.id == rid } }
    }
    val breadcrumbs = remember(lesson.whereToGo) {
        lesson.whereToGo
            .split("->", "→")
            .map { it.trim().trimEnd('.') }
            .filter { it.isNotBlank() }
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize()
                .background(scheme.background),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Editorial Header: 34.sp semibold + meta line
            item(key = "header") {
                Column(
                    modifier = Modifier.padding(horizontal = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = lesson.title,
                        style = MaterialTheme.typography.headlineLarge.copy(
                            fontSize = 34.sp,
                            lineHeight = 40.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = scheme.onSurface
                    )
                    Text(
                        text = "${lesson.readMinutes} min read, works offline",
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onSurfaceVariant
                    )
                    Text(
                        text = lesson.summary,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontSize = 17.sp,
                            lineHeight = 25.sp
                        ),
                        color = scheme.onSurfaceVariant
                    )
                }
            }

            if (isOfflineOnly && isAgentOnlyLesson(lesson)) {
                item(key = "offline_mode_notice") {
                    AppleSettingsCard {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onTryInApp("settings_operating_mode") }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CloudOff,
                                contentDescription = null,
                                tint = scheme.tertiary,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "Available in BYOK and Agent mode",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = scheme.onSurface
                                )
                                Text(
                                    text = "Tap to view Operating mode settings.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = scheme.onSurfaceVariant.copy(alpha = 0.65f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            // Where to go breadcrumb chips
            if (breadcrumbs.isNotEmpty()) {
                item(key = "where_to_go") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        AppleSectionHeader("Where to go")
                        AppleSettingsCard {
                            FlowRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                itemVerticalAlignment = Alignment.CenterVertically
                            ) {
                                breadcrumbs.forEachIndexed { idx, crumb ->
                                    Surface(
                                        shape = CircleShape,
                                        color = scheme.surfaceContainerHigh
                                    ) {
                                        Text(
                                            text = crumb,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = scheme.onSurface,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                        )
                                    }
                                    if (idx < breadcrumbs.lastIndex) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                            contentDescription = null,
                                            tint = scheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Before you start
            if (lesson.beforeYouStart.isNotEmpty()) {
                item(key = "before_start") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        AppleSectionHeader("Before you start")
                        AppleSettingsCard {
                            lesson.beforeYouStart.forEachIndexed { idx, item ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "•",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = scheme.primary,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = item,
                                        style = MaterialTheme.typography.bodyLarge.copy(
                                            fontSize = 17.sp,
                                            lineHeight = 25.sp
                                        ),
                                        color = scheme.onSurface
                                    )
                                }
                                if (idx < lesson.beforeYouStart.lastIndex) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = 36.dp, end = 16.dp),
                                        color = scheme.outlineVariant.copy(alpha = 0.42f)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Numbered steps grouped cleanly like Apple Tips walkthrough
            if (lesson.steps.isNotEmpty()) {
                item(key = "steps_block") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        AppleSectionHeader("Step by step")
                        AppleSettingsCard {
                            lesson.steps.forEachIndexed { idx, step ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Surface(
                                        modifier = Modifier.size(28.dp),
                                        shape = CircleShape,
                                        color = scheme.primary
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = step.number.toString(),
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold,
                                                color = scheme.onPrimary
                                            )
                                        }
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Text(
                                            text = step.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = scheme.onSurface
                                        )
                                        Text(
                                            text = step.detail,
                                            style = MaterialTheme.typography.bodyLarge.copy(
                                                fontSize = 17.sp,
                                                lineHeight = 25.sp
                                            ),
                                            color = scheme.onSurfaceVariant
                                        )
                                    }
                                }
                                if (idx < lesson.steps.lastIndex) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = 58.dp, end = 16.dp),
                                        color = scheme.outlineVariant.copy(alpha = 0.42f)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Clean Apple inset callout cards
            lesson.callouts.forEachIndexed { idx, callout ->
                item(key = "callout_$idx") {
                    val (badgeBg, badgeFg, icon) = when (callout.type) {
                        LearnCalloutType.TIP -> Triple(scheme.primaryContainer, scheme.onPrimaryContainer, Icons.Outlined.Lightbulb)
                        LearnCalloutType.WARNING -> Triple(ext.warningContainer, ext.onWarningContainer, Icons.Outlined.WarningAmber)
                        LearnCalloutType.GOOD_TO_KNOW -> Triple(scheme.secondaryContainer, scheme.onSecondaryContainer, Icons.Outlined.Info)
                        LearnCalloutType.TRY_SAYING_THIS -> Triple(scheme.tertiaryContainer, scheme.onTertiaryContainer, Icons.Outlined.AutoAwesome)
                    }
                    AppleSettingsCard {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Surface(
                                        modifier = Modifier.size(30.dp),
                                        shape = RoundedCornerShape(8.dp),
                                        color = badgeBg
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = icon,
                                                contentDescription = null,
                                                tint = badgeFg,
                                                modifier = Modifier.size(17.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = callout.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = scheme.onSurface
                                    )
                                }
                                callout.copyText?.let { copyStr ->
                                    TextButton(
                                        onClick = { onCopyPrompt(copyStr) },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.ContentCopy,
                                            contentDescription = "Copy prompt",
                                            tint = scheme.primary,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Copy", color = scheme.primary)
                                    }
                                }
                            }
                            Text(
                                text = callout.body,
                                style = MaterialTheme.typography.bodyMedium,
                                color = scheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Action & Mark as learned
            item(key = "actions") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    lesson.allActions.forEach { act ->
                        FilledTonalButton(
                            onClick = { onTryInApp(act.routeTarget) },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 50.dp)
                        ) {
                            Text(act.label)
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Button(
                        onClick = onToggleLearned,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 50.dp)
                    ) {
                        Icon(
                            imageVector = if (isLearned) Icons.Filled.CheckCircle else Icons.Outlined.Check,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (isLearned) "Learned" else "Mark as learned")
                    }
                }
            }

            if (lesson.links.isNotEmpty()) {
                item(key = "official_links") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        AppleSectionHeader("Official links")
                        AppleSettingsCard {
                            lesson.links.forEachIndexed { idx, link ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .clickable {
                                            val launched = runCatching {
                                                detailContext.startActivity(
                                                    android.content.Intent(
                                                        android.content.Intent.ACTION_VIEW,
                                                        android.net.Uri.parse(link.url)
                                                    )
                                                )
                                            }.isSuccess
                                            if (!launched) onCopyPrompt(link.url)
                                        }
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text(
                                        text = link.label,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = scheme.primary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                        contentDescription = "Open link",
                                        tint = scheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                if (idx < lesson.links.lastIndex) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = 16.dp, end = 16.dp),
                                        color = scheme.outlineVariant.copy(alpha = 0.42f)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (relatedLessons.isNotEmpty()) {
                item(key = "related_lessons") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        AppleSectionHeader("Related guides")
                        AppleSettingsCard {
                            relatedLessons.forEachIndexed { idx, rel ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 52.dp)
                                        .clickable { onOpenRelated(rel.id) }
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = rel.title,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.Medium,
                                            color = scheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = rel.summary,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = scheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = scheme.onSurfaceVariant.copy(alpha = 0.65f),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                if (idx < relatedLessons.lastIndex) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = 16.dp, end = 16.dp),
                                        color = scheme.outlineVariant.copy(alpha = 0.42f)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (nextLesson != null) {
                item(key = "next_lesson_card") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        AppleSectionHeader("Next lesson")
                        AppleSettingsCard {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 56.dp)
                                    .clickable { onOpenRelated(nextLesson.id) }
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(percent = 22),
                                    color = scheme.primaryContainer,
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = categoryIcon(nextLesson.category),
                                            contentDescription = null,
                                            tint = scheme.onPrimaryContainer,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = nextLesson.title,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                        color = scheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${nextLesson.readMinutes} min · ${nextLesson.summary}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = scheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = scheme.onSurfaceVariant.copy(alpha = 0.65f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.navigationBarsPadding().height(24.dp)) }
        }
    }
}

private fun categoryIcon(category: String): ImageVector = when {
    category.contains("Start", ignoreCase = true) -> Icons.Outlined.MenuBook
    category.contains("Mode", ignoreCase = true) || category.contains("Safety", ignoreCase = true) -> Icons.Outlined.Shield
    category.contains("Work", ignoreCase = true) || category.contains("Code", ignoreCase = true) -> Icons.Outlined.Build
    category.contains("Chat", ignoreCase = true) -> Icons.Outlined.AutoAwesome
    category.contains("Skill", ignoreCase = true) || category.contains("MCP", ignoreCase = true) -> Icons.Outlined.Build
    category.contains("GitHub", ignoreCase = true) || category.contains("Data", ignoreCase = true) -> Icons.Outlined.Folder
    category.contains("Help", ignoreCase = true) -> Icons.Outlined.Info
    else -> Icons.Outlined.Tune
}

private val previewSampleLessons = listOf(
    LearnLesson(
        id = "offline-chat",
        category = "Getting Started",
        tag = "Offline Mode",
        title = "Chat privately without internet",
        summary = "Run local GGUF models on-device as a focused chatbot with zero external network calls.",
        status = "published",
        sortOrder = 1,
        readMinutes = 2,
        whereToGo = "Settings -> Models and chat -> Operating mode",
        beforeYouStart = listOf("Download a local GGUF model from Model Store."),
        steps = listOf(
            LearnStep(1, "Switch Operating mode", "Open Settings and choose Offline chatbot."),
            LearnStep(2, "Start chatting", "Send messages locally with full memory and voice support.")
        ),
        callouts = listOf(
            LearnCallout(LearnCalloutType.TIP, "Switch anytime", "You can re-enable BYOK & Agent in Settings whenever you need tools or workspaces.")
        ),
        tryAction = LearnTryAction("Open Operating mode", "settings")
    )
)

@Preview(showBackground = true, name = "Learn Index - Light")
@Composable
private fun PreviewLearnIndexLight() {
    BitTheme(
        darkTheme = false,
        appearanceOverride = AppearancePrefs(colorMode = ColorMode.LIGHT)
    ) {
        LearnIndexContent(
            lessons = previewSampleLessons,
            learnedIds = emptySet(),
            savedIds = emptySet(),
            searchQuery = "",
            selectedFilter = "All",
            listState = rememberLazyListState(),
            collapseProgress = 0f,
            onFilterSelect = {},
            onOpenLesson = {},
            onToggleSave = {}
        )
    }
}

@Preview(showBackground = true, name = "Learn Detail - AMOLED Glass")
@Composable
private fun PreviewLearnDetailAmoled() {
    BitTheme(
        darkTheme = true,
        amoled = true,
        appearanceOverride = AppearancePrefs(colorMode = ColorMode.AMOLED, designStyle = DesignStyle.LIQUID_GLASS)
    ) {
        LearnLessonDetailContent(
            lesson = previewSampleLessons.first(),
            isLearned = false,
            onToggleLearned = {},
            onCopyPrompt = {},
            onTryInApp = {}
        )
    }
}

@Preview(showBackground = true, fontScale = 2.0f, name = "Learn Index - 200% Font")
@Composable
private fun PreviewLearnIndexScaled() {
    BitTheme(
        darkTheme = true,
        fontScaleOverride = 2.0f,
        appearanceOverride = AppearancePrefs(colorMode = ColorMode.DARK, fontScale = 2.0f)
    ) {
        LearnIndexContent(
            lessons = previewSampleLessons,
            learnedIds = setOf("offline-chat"),
            savedIds = setOf("offline-chat"),
            searchQuery = "",
            selectedFilter = "All",
            listState = rememberLazyListState(),
            collapseProgress = 0f,
            onFilterSelect = {},
            onOpenLesson = {},
            onToggleSave = {}
        )
    }
}
