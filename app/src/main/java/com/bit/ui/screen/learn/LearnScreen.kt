package com.bit.ui.screen.learn

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CheckCircle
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
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bit.ui.components.BitSearchField
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.extendedColors
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LearnScreen(
    initialLessonId: String? = null,
    onNavigateBack: () -> Unit,
    onTryInApp: (String) -> Unit
) {
    val context = LocalContext.current
    val repo = remember(context) { LearnRepository(context) }
    val learnedIds by repo.learnedIds.collectAsStateWithLifecycle()
    val savedIds by repo.savedIds.collectAsStateWithLifecycle()

    var lessons by remember { mutableStateOf<List<LearnLesson>>(emptyList()) }
    var activeLessonId by rememberSaveable { mutableStateOf(initialLessonId?.takeIf { it.isNotBlank() }) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedFilter by rememberSaveable { mutableStateOf("All lessons") }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val haptics = LocalBitHaptics.current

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
            com.bit.ui.components.BitHeaderRow(
                title = if (activeLesson != null) activeLesson.tag else "Learn BIT",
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
                        com.bit.ui.components.FloatingGlassCircleButton(
                            icon = if (isSaved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                            contentDescription = if (isSaved) "Remove bookmark" else "Save lesson",
                            tint = if (isSaved) scheme.primary else scheme.onSurfaceVariant,
                            onClick = {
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
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "learn_navigation"
        ) { lesson ->
            if (lesson == null) {
                LearnIndexContent(
                    lessons = lessons,
                    learnedIds = learnedIds,
                    savedIds = savedIds,
                    searchQuery = searchQuery,
                    selectedFilter = selectedFilter,
                    onSearchChange = { searchQuery = it },
                    onFilterSelect = { selectedFilter = it },
                    onOpenLesson = { activeLessonId = it.id },
                    onToggleSave = { repo.toggleSaved(it.id) }
                )
            } else {
                LearnLessonDetailContent(
                    lesson = lesson,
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
                    onTryInApp = { target ->
                        onTryInApp(target)
                    }
                )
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
    onSearchChange: (String) -> Unit,
    onFilterSelect: (String) -> Unit,
    onOpenLesson: (LearnLesson) -> Unit,
    onToggleSave: (LearnLesson) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val categories = remember(lessons) {
        listOf("All lessons", "Saved") + lessons.map { it.category }.distinct()
    }
    val filtered = remember(lessons, savedIds, searchQuery, selectedFilter) {
        val q = searchQuery.trim().lowercase()
        lessons.filter { lesson ->
            val matchesFilter = when (selectedFilter) {
                "All lessons" -> true
                "Saved" -> savedIds.contains(lesson.id)
                else -> lesson.category == selectedFilter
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
    val nextUnlearned = lessons.firstOrNull { !learnedIds.contains(it.id) }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Search bar
            item(key = "learn_search") {
                BitSearchField(
                    query = searchQuery,
                    onQueryChange = onSearchChange,
                    placeholder = "Search guides, modes, tools…"
                )
            }

            // Category chips
            item(key = "learn_chips") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    categories.forEach { cat ->
                        val selected = selectedFilter == cat
                        FilterChip(
                            selected = selected,
                            onClick = { onFilterSelect(cat) },
                            label = {
                                val text = if (cat == "Saved" && savedIds.isNotEmpty()) {
                                    "Saved (${savedIds.size})"
                                } else cat
                                Text(text)
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = scheme.primaryContainer,
                                selectedLabelColor = scheme.onPrimaryContainer
                            )
                        )
                    }
                }
            }

            // Hero card
            item(key = "learn_hero") {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = scheme.surfaceContainerHigh,
                    border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                com.bit.ui.bitbot.CustomizableBitAvatar(
                                    expression = com.bit.ui.bitbot.BitExpression.Happy,
                                    size = 36.dp
                                )
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = ext.positiveContainer
                                ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.CloudOff,
                                        contentDescription = null,
                                        tint = ext.onPositiveContainer,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = "Available offline",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = ext.onPositiveContainer,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                            }
                            Text(
                                text = "$learnedCount of ${lessons.size} learned",
                                style = MaterialTheme.typography.labelLarge,
                                color = scheme.onSurfaceVariant
                            )
                        }

                        Text(
                            text = "Your guide, at your pace",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurface
                        )
                        Text(
                            text = "Short, hands-on walkthroughs stored right on your phone—no connection needed.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurfaceVariant
                        )

                        LinearProgressIndicator(
                            progress = { (learnedCount.toFloat() / totalCount.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape),
                            color = scheme.primary,
                            trackColor = scheme.surfaceContainerHighest
                        )

                        if (nextUnlearned != null) {
                            TextButton(
                                onClick = { onOpenLesson(nextUnlearned) },
                                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Continue: ${nextUnlearned.title}")
                            }
                        }
                    }
                }
            }

            if (grouped.isEmpty()) {
                item(key = "learn_empty") {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = scheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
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
                                text = "Try clearing your search or selecting All lessons.",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                grouped.forEach { (categoryName, items) ->
                    item(key = "cat_$categoryName") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = categoryName,
                                style = MaterialTheme.typography.labelLarge,
                                color = scheme.onSurfaceVariant,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            )
                            Surface(
                                shape = RoundedCornerShape(24.dp),
                                color = scheme.surfaceContainerLow,
                                border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column {
                                    items.forEachIndexed { idx, lesson ->
                                        val isLearned = learnedIds.contains(lesson.id)
                                        val isSaved = savedIds.contains(lesson.id)
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { onOpenLesson(lesson) }
                                                .padding(horizontal = 16.dp, vertical = 14.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(40.dp)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(
                                                        if (isLearned) ext.positiveContainer
                                                        else scheme.primaryContainer
                                                    ),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = if (isLearned) Icons.Outlined.Check else categoryIcon(lesson.category),
                                                    contentDescription = null,
                                                    tint = if (isLearned) ext.onPositiveContainer else scheme.onPrimaryContainer,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                            Column(modifier = Modifier.weight(1f)) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Text(
                                                        text = lesson.title,
                                                        style = MaterialTheme.typography.bodyLarge,
                                                        fontWeight = FontWeight.Medium,
                                                        color = scheme.onSurface,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f, fill = false)
                                                    )
                                                    if (lesson.isDraft) {
                                                        Surface(
                                                            shape = RoundedCornerShape(8.dp),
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
                                                    text = lesson.summary,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = scheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            IconButton(
                                                onClick = { onToggleSave(lesson) },
                                                modifier = Modifier.size(36.dp)
                                            ) {
                                                Icon(
                                                    imageVector = if (isSaved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                                                    contentDescription = "Save lesson",
                                                    tint = if (isSaved) scheme.primary else scheme.onSurfaceVariant,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                                contentDescription = null,
                                                tint = scheme.onSurfaceVariant,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        if (idx < items.lastIndex) {
                                            HorizontalDivider(
                                                modifier = Modifier.padding(start = 68.dp, end = 16.dp),
                                                color = scheme.outlineVariant.copy(alpha = 0.4f)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.navigationBarsPadding().height(24.dp)) }
        }
    }
}

@Composable
private fun LearnLessonDetailContent(
    lesson: LearnLesson,
    isLearned: Boolean,
    onToggleLearned: () -> Unit,
    onCopyPrompt: (String) -> Unit,
    onTryInApp: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(key = "header") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = scheme.secondaryContainer
                        ) {
                            Text(
                                text = "${lesson.category} · ${lesson.readMinutes} min",
                                style = MaterialTheme.typography.labelMedium,
                                color = scheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                        if (lesson.isDraft) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = ext.warningContainer
                            ) {
                                Text(
                                    text = "Draft",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ext.onWarningContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = lesson.title,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface
                    )
                    Text(
                        text = lesson.summary,
                        style = MaterialTheme.typography.bodyLarge,
                        color = scheme.onSurfaceVariant
                    )
                }
            }

            if (lesson.whereToGo.isNotBlank()) {
                item(key = "where_to_go") {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = scheme.surfaceContainerLow,
                        border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(scheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Folder,
                                    contentDescription = null,
                                    tint = scheme.onPrimaryContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Column {
                                Text(
                                    text = "Where to go",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = scheme.onSurfaceVariant
                                )
                                Text(
                                    text = lesson.whereToGo,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = scheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            if (lesson.beforeYouStart.isNotEmpty()) {
                item(key = "before_start") {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = scheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Before you start",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.onSurface
                            )
                            lesson.beforeYouStart.forEach { item ->
                                Text(
                                    text = "• $item",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = scheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // Numbered steps
            if (lesson.steps.isNotEmpty()) {
                item(key = "steps_block") {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        lesson.steps.forEach { step ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(scheme.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = step.number.toString(),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = scheme.onPrimaryContainer
                                    )
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = step.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = scheme.onSurface
                                    )
                                    Text(
                                        text = step.detail,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = scheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 4 callout variants
            lesson.callouts.forEachIndexed { idx, callout ->
                item(key = "callout_$idx") {
                    val (bg, fg, icon) = when (callout.type) {
                        LearnCalloutType.TIP -> Triple(scheme.primaryContainer.copy(alpha = 0.55f), scheme.onSurface, Icons.Outlined.Lightbulb)
                        LearnCalloutType.WARNING -> Triple(ext.warningContainer, ext.onWarningContainer, Icons.Outlined.WarningAmber)
                        LearnCalloutType.GOOD_TO_KNOW -> Triple(scheme.secondaryContainer, scheme.onSecondaryContainer, Icons.Outlined.Info)
                        LearnCalloutType.TRY_SAYING_THIS -> Triple(scheme.tertiaryContainer, scheme.onTertiaryContainer, Icons.Outlined.AutoAwesome)
                    }
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = bg,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = fg,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = callout.title,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = fg
                                    )
                                }
                                callout.copyText?.let { copyStr ->
                                    TextButton(
                                        onClick = { onCopyPrompt(copyStr) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.ContentCopy,
                                            contentDescription = "Copy prompt",
                                            tint = fg,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Copy", color = fg)
                                    }
                                }
                            }
                            Text(
                                text = callout.body,
                                style = MaterialTheme.typography.bodyMedium,
                                color = fg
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
                    lesson.tryAction?.let { act ->
                        OutlinedButton(
                            onClick = { onTryInApp(act.routeTarget) },
                            modifier = Modifier.fillMaxWidth()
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
                        modifier = Modifier.fillMaxWidth()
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

            item { Spacer(modifier = Modifier.navigationBarsPadding().height(24.dp)) }
        }
    }
}

private fun categoryIcon(category: String): ImageVector = when {
    category.contains("Start", ignoreCase = true) -> Icons.Outlined.MenuBook
    category.contains("Mode", ignoreCase = true) || category.contains("Safety", ignoreCase = true) -> Icons.Outlined.Shield
    category.contains("Work", ignoreCase = true) || category.contains("Tool", ignoreCase = true) -> Icons.Outlined.Build
    else -> Icons.Outlined.Tune
}
