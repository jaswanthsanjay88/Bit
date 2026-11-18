/*
 * Copyright (c) 2026 BIT Project. All rights reserved.
 * Licensed under the Apache License, Version 2.0.
 */

package com.bit.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bit.R
import com.bit.models.todo.TodoItem
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.AppleTokens

/**
 * Floating Task List Card (Read-Only, Agent-Only).
 *
 * Pinned above the composer. Displays agent-maintained task progress from todo_write.
 * The user can ONLY expand/collapse. All modifications come strictly from agent tools.
 */
@Composable
fun TodoChecklistCard(
    todos: List<TodoItem>,
    modifier: Modifier = Modifier
) {
    if (todos.isEmpty()) return

    var expanded by rememberSaveable { mutableStateOf(false) }
    val total = todos.size
    val done = todos.count { it.isCompleted }
    val inProgress = todos.firstOrNull { it.isInProgress }
    val nextPending = todos.firstOrNull { it.isPending }
    val allDone = done == total && total > 0

    val progress = if (total > 0) done.toFloat() / total else 0f
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = AppleTokens.Motion.snappy,
        label = "todo chevron rotation"
    )

    Surface(
        onClick = { expanded = !expanded },
        shape = AppleTokens.cardShape,
        color = AppleTokens.card,
        border = BorderStroke(AppleTokens.hairline, AppleTokens.separator.copy(alpha = AppleTokens.hairlineAlpha)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Header Row (48dp min touch target)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Monochrome Icon Tile
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(AppleTokens.tileSize)
                        .background(AppleTokens.tile, AppleTokens.tileShape)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Checklist,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = AppleTokens.glyph
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Tasks",
                            style = AppleTokens.Typography.rowTitle,
                            color = AppleTokens.textPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "$done / $total",
                            style = AppleTokens.Typography.tabularCounter,
                            color = AppleTokens.textSecondary
                        )
                    }

                    if (!expanded) {
                        val subtitle = when {
                            inProgress != null -> inProgress.content
                            nextPending != null -> nextPending.content
                            allDone -> "All tasks completed"
                            else -> ""
                        }
                        if (subtitle.isNotEmpty()) {
                            Text(
                                text = subtitle,
                                style = AppleTokens.Typography.rowDetail,
                                color = AppleTokens.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Icon(
                    imageVector = TnIcons.ChevronRight,
                    contentDescription = if (expanded) stringResource(R.string.ui_collapse) else stringResource(R.string.ui_expand),
                    tint = AppleTokens.textSecondary,
                    modifier = Modifier
                        .size(18.dp)
                        .rotate(chevronRotation)
                )
            }

            // Thin Hairline Progress Bar
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp)
                    .height(2.5.dp),
                color = AppleTokens.textSecondary,
                trackColor = AppleTokens.separator.copy(alpha = AppleTokens.hairlineAlpha)
            )

            // Collapsible Read-Only Item Checklist
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(animationSpec = AppleTokens.Motion.spatial) + fadeIn(AppleTokens.Motion.fade),
                exit = shrinkVertically(animationSpec = AppleTokens.Motion.spatial) + fadeOut(AppleTokens.Motion.fade)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .heightIn(max = 240.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    todos.forEachIndexed { index, todo ->
                        if (index > 0) {
                            HorizontalDivider(
                                color = AppleTokens.separator.copy(alpha = AppleTokens.hairlineAlpha),
                                modifier = Modifier.padding(start = AppleTokens.tileInset)
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Read-only Status Icon
                            Box(
                                modifier = Modifier.size(AppleTokens.tileSize),
                                contentAlignment = Alignment.Center
                            ) {
                                when {
                                    todo.isCompleted -> {
                                        Icon(
                                            imageVector = TnIcons.Check,
                                            contentDescription = "Completed",
                                            tint = AppleTokens.success,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    todo.isInProgress -> {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(14.dp),
                                            strokeWidth = 2.dp,
                                            color = AppleTokens.textSecondary
                                        )
                                    }
                                    else -> {
                                        Icon(
                                            imageVector = Icons.Outlined.RadioButtonUnchecked,
                                            contentDescription = "Pending",
                                            tint = AppleTokens.textTertiary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            Text(
                                text = todo.content,
                                style = AppleTokens.Typography.rowDetail.copy(
                                    fontSize = 13.5.sp,
                                    textDecoration = if (todo.isCompleted) TextDecoration.LineThrough else TextDecoration.None
                                ),
                                color = if (todo.isCompleted) AppleTokens.textSecondary else AppleTokens.textPrimary,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}
