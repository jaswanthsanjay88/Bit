package com.bit.ui.screen.subagent

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bit.agent.harness.engine.SubagentSessionBus
import com.bit.global.Standards
import com.bit.ui.components.MarkdownText
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.extendedColors
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Navigate-to-subagent-session function provided app-wide (see MainActivity). */
val LocalSubagentNav = androidx.compose.runtime.compositionLocalOf<(String) -> Unit> { {} }

/**
 * Full-screen drill-down for a running (or finished) subagent session.
 *
 * Shows: the mission prompt the MAIN AGENT gave this subagent, its live thinking/tool
 * activity, and the final result. User messaging is intentionally BLOCKED — only the
 * main agent drives subagents — with an explicit "Return to Main Agent" action.
 */
@Composable
fun SubagentSessionScreen(
    subagentId: String,
    onBack: () -> Unit
) {
    val sessions by SubagentSessionBus.sessions.collectAsStateWithLifecycle()
    val session = sessions[subagentId]
    val haptics = LocalBitHaptics.current
    val listState = rememberLazyListState()

    // Follow live activity while running
    LaunchedEffect(session?.activity?.size, session?.isRunning) {
        if (session?.isRunning == true && session.activity.isNotEmpty()) {
            runCatching { listState.animateScrollToItem(session.activity.size) }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = Standards.SpacingMd, vertical = Standards.SpacingSm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Standards.SpacingSm)
                ) {
                    IconButton(
                        onClick = {
                            haptics.selection()
                            onBack()
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(imageVector = TnIcons.ChevronLeft, contentDescription = "Back")
                    }
                    if (session != null) {
                        val childPrefs = com.bit.ui.theme.LocalAvatarPrefs.current.copy(
                            shapeId = session.shapeId,
                            colorId = session.colorId
                        )
                        val childState = when (session.status) {
                            "RUNNING" -> com.bit.ui.bitbot.AvatarState.Thinking
                            "FAILED" -> com.bit.ui.bitbot.AvatarState.Error
                            else -> com.bit.ui.bitbot.AvatarState.Success
                        }
                        com.bit.ui.bitbot.CustomizableBitAvatar(
                            expression = when (session.status) {
                                "RUNNING" -> com.bit.ui.bitbot.BitExpression.Working
                                "FAILED" -> com.bit.ui.bitbot.BitExpression.Error
                                else -> com.bit.ui.bitbot.BitExpression.Success
                            },
                            avatarState = childState,
                            prefsOverride = childPrefs,
                            size = 28.dp
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = session?.name?.ifBlank { session.role } ?: session?.role ?: "Subagent Session",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val status = session?.status ?: "UNKNOWN"
                            val ext = MaterialTheme.extendedColors
                            val statusColor = when (status) {
                                "RUNNING" -> MaterialTheme.colorScheme.primary
                                "COMPLETED" -> ext.positive
                                "WARNING" -> ext.warning
                                else -> MaterialTheme.colorScheme.error
                            }
                            Text(
                                text = buildString {
                                    if (!session?.role.isNullOrBlank() && session?.role != session?.name) {
                                        append(session?.role)
                                        append(" · ")
                                    }
                                    when {
                                        status == "RUNNING" && session != null ->
                                            append(if (session.currentRound > 0) "Running · round ${session.currentRound}" else "Running")
                                        status == "COMPLETED" -> append("Done")
                                        else -> append(status.lowercase().replaceFirstChar { it.uppercaseChar() })
                                    }
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = statusColor,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        },
        bottomBar = {
            // Blocked composer: subagents are driven by the main agent only.
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(Standards.SpacingMd)
                        .padding(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = TnIcons.AlertCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Only the main agent can send prompts here — you can't message this subagent.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                        )
                    }
                    Button(
                        onClick = {
                            haptics.selection()
                            onBack()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("← Return to Main Agent")
                    }
                }
            }
        }
    ) { padding ->
        if (session == null) {
            Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(
                    "This subagent session has ended or was not found.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            return@Scaffold
        }

        val scheme = MaterialTheme.colorScheme
        var showActivity by remember(session.id) { mutableStateOf(false) }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(Standards.SpacingMd),
            verticalArrangement = Arrangement.spacedBy(Standards.SpacingSm)
        ) {
            // ── Mission: the prompt the main agent gave this subagent ──
            item(key = "mission") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(Standards.RadiusMd),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(Standards.SpacingMd)) {
                        Text(
                            text = "MISSION · from main agent",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = session.missionPrompt,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f)
                        )
                    }
                }
            }

            // ── Collapsed-by-default minimal activity lines above the rendered report ──
            item(key = "activity-header") {
                Surface(
                    onClick = { showActivity = !showActivity },
                    shape = RoundedCornerShape(16.dp),
                    color = scheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, scheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (session.isRunning) {
                                "Activity (${session.activity.size}) · running"
                            } else {
                                "Activity (${session.activity.size})"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = scheme.onSurface
                        )
                        Icon(
                            imageVector = if (showActivity) TnIcons.ChevronUp else TnIcons.ChevronDown,
                            contentDescription = if (showActivity) "Collapse activity" else "Expand activity",
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            if (showActivity) {
                if (session.activity.isEmpty()) {
                    item(key = "activity-empty") {
                        Text(
                            text = if (session.isRunning) "Setting up…" else "No recorded activity.",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }
                } else {
                    items(session.activity, key = { "${it.timestampMs}_${it.text.hashCode()}" }) { line ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "R${line.round}",
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant
                            )
                            Text(
                                text = line.text,
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurface
                            )
                        }
                    }
                }
            }

            // ── Rendered Markdown Report ──
            if (!session.result.isNullOrBlank()) {
                item(key = "result") {
                    Spacer(modifier = Modifier.height(Standards.SpacingXs))
                    MarkdownText(text = session.result)
                }
            }

            item(key = "bottom-space") { Spacer(modifier = Modifier.height(Standards.SpacingLg)) }
        }
    }
}
