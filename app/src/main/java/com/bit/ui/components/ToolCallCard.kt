/*
 * Copyright (c) 2026 BIT Project. All rights reserved.
 * Licensed under the Apache License, Version 2.0.
 */

package com.bit.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bit.R
import com.bit.agent.harness.coding.LiveCodeDraft
import com.bit.agent.harness.coding.LiveCodePreview
import com.bit.models.messages.ToolChainStepData
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.AppleTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * Normalized data container for a single tool call invocation.
 */
data class ToolCallData(
    val id: String,
    val name: String,
    val argumentsJson: String
)

/**
 * Result data associated with a completed tool call.
 */
data class ToolCallResult(
    val isError: Boolean = false,
    val text: String = "",
    val images: List<String> = emptyList()
)

fun ToolChainStepData.toToolCallData(): ToolCallData = ToolCallData(
    id = toolCallId ?: "step-${round}-${toolName}",
    name = toolName,
    argumentsJson = args
)

fun ToolChainStepData.toToolCallResult(): ToolCallResult = ToolCallResult(
    isError = !success,
    text = result
)

/**
 * One tool call = one compact, quiet row adhering to AppleTokens design layer.
 * Flat hairline card, category-tinted 29dp icon tile, SemiBold 15sp title, tabular status slot.
 */
@Composable
fun ToolCallCard(
    call: ToolCallData,
    result: ToolCallResult?,
    running: Boolean,
    onOpenFile: (path: String, line: Int?) -> Unit,
    showLiveCode: Boolean = true,
    codeDraft: LiveCodeDraft? = null,
    awaitingApproval: Boolean = false,
    onWatchBrowser: ((String?) -> Unit)? = null,
    browserTarget: String? = null,
    modifier: Modifier = Modifier
) {
    if (call.name == "todo_write" || call.name == "todo") return

    // 1. File tools dispatch -> LiveCodeCard
    if (showLiveCode && call.name in LiveCodePreview.tools) {
        if (codeDraft != null) {
            LiveCodeCard(
                draft = codeDraft,
                awaitingApproval = awaitingApproval,
                onOpenFile = { path -> onOpenFile(path, null) },
                modifier = modifier
            )
            return
        } else {
            val savedPreview by produceState<LiveCodeDraft?>(initialValue = null, call, result, running) {
                value = withContext(Dispatchers.Default) {
                    LiveCodePreview.fromCall(
                        id = call.id,
                        tool = call.name,
                        argumentsJson = call.argumentsJson,
                        resultText = result?.text,
                        isError = result?.isError ?: false,
                        running = running
                    )
                }
            }
            savedPreview?.let { draft ->
                LiveCodeCard(
                    draft = draft,
                    awaitingApproval = awaitingApproval,
                    onOpenFile = { path -> onOpenFile(path, null) },
                    modifier = modifier
                )
                return
            }
        }
    }

    // 2. Browser tools dispatch -> LiveBrowserCard
    if (call.name.contains("browser") || call.name.contains("navigate") || call.name.contains("click") || call.name.contains("scroll")) {
        val url = runCatching {
            JSONObject(call.argumentsJson).optString("url")
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: browserTarget
        if (!url.isNullOrBlank()) {
            LiveBrowserCard(
                url = url,
                title = null,
                onOpenBrowser = { onWatchBrowser?.invoke(url) },
                modifier = modifier
            )
            return
        }
    }

    // 3. Generic tool row
    var expanded by rememberSaveable(call.id) { mutableStateOf(false) }
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = AppleTokens.Motion.snappy,
        label = "tool card chevron"
    )

    val presentation = remember(call.name, call.argumentsJson, result?.text, result?.isError) {
        toolPresentation(call.name, call.argumentsJson, result?.text, result?.isError ?: false)
    }

    val details by produceState<ToolCardDetails?>(initialValue = null, call.name, call.argumentsJson) {
        value = withContext(Dispatchers.Default) {
            ToolCardDetails(
                name = call.name,
                raw = call.argumentsJson,
                arguments = prettyArgs(call.argumentsJson),
                patch = if (call.name == "apply_patch" || call.name.contains("patch")) {
                    runCatching {
                        JSONObject(call.argumentsJson).optString("patch").takeIf { it.isNotBlank() }
                    }.getOrNull()
                } else null
            )
        }
    }

    val currentDetails = details?.takeIf { it.name == call.name && it.raw == call.argumentsJson }
    val pretty = currentDetails?.arguments ?: call.argumentsJson.take(3000)
    val patchDiff = currentDetails?.patch
    val active = running && result == null
    val ok = result?.let { !it.isError }

    Surface(
        onClick = { expanded = !expanded },
        shape = AppleTokens.cardShape,
        color = AppleTokens.card,
        border = BorderStroke(AppleTokens.hairline, AppleTokens.separator.copy(alpha = AppleTokens.hairlineAlpha)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                // Category Tile
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(AppleTokens.tileSize)
                        .background(AppleTokens.categoryTint(call.name), AppleTokens.tileShape)
                ) {
                    Icon(
                        imageVector = toolIcon(call.name),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = AppleTokens.glyph
                    )
                }

                Spacer(Modifier.width(12.dp))

                Column(Modifier.weight(1f)) {
                    Text(
                        text = presentation.title,
                        style = AppleTokens.Typography.rowTitle,
                        color = AppleTokens.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    presentation.detail?.let { detail ->
                        Text(
                            text = detail,
                            style = AppleTokens.Typography.rowDetail,
                            color = AppleTokens.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(Modifier.width(8.dp))

                // Status Slot: spinner while active, bare checkmark with 150ms spring, red failure
                val statusKey = when {
                    active -> 0
                    ok == true -> 1
                    ok == false -> 2
                    else -> 3
                }
                Crossfade(
                    targetState = statusKey,
                    animationSpec = AppleTokens.Motion.fade,
                    label = "tool status"
                ) { key ->
                    when (key) {
                        0 -> CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = AppleTokens.textSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        1 -> {
                            val checkScale by animateFloatAsState(
                                targetValue = 1f,
                                animationSpec = AppleTokens.Motion.scaleDone,
                                label = "checkScale"
                            )
                            Icon(
                                imageVector = TnIcons.Check,
                                contentDescription = stringResource(R.string.ui_done),
                                tint = AppleTokens.success,
                                modifier = Modifier
                                    .size(16.dp)
                                    .scale(checkScale)
                            )
                        }
                        2 -> Icon(
                            imageVector = TnIcons.AlertCircle,
                            contentDescription = stringResource(R.string.ui_failed),
                            tint = AppleTokens.failure,
                            modifier = Modifier.size(16.dp)
                        )
                        else -> Spacer(Modifier.size(16.dp))
                    }
                }

                Icon(
                    imageVector = TnIcons.ChevronRight,
                    contentDescription = if (expanded) stringResource(R.string.ui_collapse) else stringResource(R.string.ui_expand),
                    tint = AppleTokens.textSecondary,
                    modifier = Modifier
                        .padding(start = 4.dp)
                        .size(18.dp)
                        .rotate(chevronRotation)
                )
            }

            if (active) {
                ToolCallProgress(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 10.dp)
                )
            }

            result?.images?.takeIf { it.isNotEmpty() }?.let { imgs ->
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(start = AppleTokens.tileInset, end = 14.dp, bottom = 10.dp)
                ) {
                    imgs.forEach { imgPath ->
                        ToolResultImage(imgPath)
                    }
                }
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(animationSpec = AppleTokens.Motion.spatial) + fadeIn(AppleTokens.Motion.fade),
                exit = shrinkVertically(animationSpec = AppleTokens.Motion.spatial) + fadeOut(AppleTokens.Motion.fade)
            ) {
                Column(Modifier.padding(start = AppleTokens.tileInset, end = 14.dp, bottom = 12.dp)) {
                    HorizontalDivider(
                        color = AppleTokens.separator.copy(alpha = AppleTokens.hairlineAlpha),
                        modifier = Modifier.padding(bottom = 10.dp)
                    )
                    Text(
                        text = call.name,
                        style = AppleTokens.Typography.monoCode,
                        color = AppleTokens.textSecondary,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )
                    if (patchDiff != null) {
                        VisualDiffViewer(
                            diffText = patchDiff,
                            maxHeight = 280.dp,
                            showFileHeader = false,
                            onOpenFile = { path -> onOpenFile(path, null) }
                        )
                    } else {
                        MonoBlock(pretty)
                    }
                    result?.let { res ->
                        Spacer(Modifier.height(8.dp))
                        if (call.name in listOf("grep", "search_files", "web_search")) {
                            ClickableOutput(res.text.take(4000), onOpenFile)
                        } else {
                            MonoBlock(res.text.take(4000))
                        }
                    }
                }
            }
        }
    }
}

/**
 * Collapses a run of consecutive tool calls behind one quiet Apple-style grouped card.
 * In expanded mode, child calls render as a flat list of inset rows separated by hairlines
 * (start inset = 41dp = 29dp tile + 12dp spacing). No nested cards inside cards.
 */
@Composable
fun ToolGroupCard(
    calls: List<ToolCallData>,
    results: Map<String, ToolCallResult?>,
    runningIds: Set<String>,
    onOpenFile: (path: String, line: Int?) -> Unit,
    showLiveCode: Boolean = true,
    onWatchBrowser: ((String?) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (calls.isEmpty()) return

    var expanded by rememberSaveable(calls.joinToString(",") { it.id }) { mutableStateOf(false) }
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = AppleTokens.Motion.snappy,
        label = "tool group chevron"
    )

    val activeIds = remember(calls, results, runningIds) {
        activeToolIds(calls.map { it.id }, results.filter { it.value != null }.keys, runningIds)
    }
    val anyRunning = activeIds.isNotEmpty()
    val failedCount = remember(calls, results) { calls.count { results[it.id]?.isError == true } }
    val doneCount = remember(calls, results) { calls.count { results[it.id] != null && results[it.id]?.isError == false } }
    val allSubagents = remember(calls) { calls.isNotEmpty() && calls.all { it.name == "task" || it.name == "subagent" } }

    Surface(
        onClick = { expanded = !expanded },
        shape = AppleTokens.cardShape,
        color = AppleTokens.card,
        border = BorderStroke(AppleTokens.hairline, AppleTokens.separator.copy(alpha = AppleTokens.hairlineAlpha)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                // Header Tile
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(AppleTokens.tileSize)
                        .background(
                            if (allSubagents) AppleTokens.categoryTint("subagent") else AppleTokens.categoryTint("tool"),
                            AppleTokens.tileShape
                        )
                ) {
                    Icon(
                        imageVector = if (allSubagents) TnIcons.Sparkles else TnIcons.Settings,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = AppleTokens.glyph
                    )
                }

                Spacer(Modifier.width(12.dp))

                Column(Modifier.weight(1f)) {
                    Text(
                        text = when {
                            allSubagents && anyRunning ->
                                stringResource(R.string.ui_running_of_subagents, activeIds.size.toString(), calls.size.toString())
                            allSubagents -> stringResource(R.string.ui_spawned_subagents, calls.size.toString())
                            anyRunning -> stringResource(R.string.ui_running_tools)
                            else -> stringResource(R.string.ui_ran_tools, calls.size.toString())
                        },
                        style = AppleTokens.Typography.rowTitle,
                        color = AppleTokens.textPrimary
                    )

                    val summary = buildString {
                        if (doneCount > 0) append("$doneCount done")
                        if (failedCount > 0) {
                            if (isNotEmpty()) append(" · ")
                            append("$failedCount failed")
                        }
                        if (anyRunning) {
                            if (isNotEmpty()) append(" · ")
                            append("${activeIds.size} running")
                        }
                    }
                    if (summary.isNotEmpty()) {
                        Text(
                            text = summary,
                            style = AppleTokens.Typography.tabularCounter,
                            color = if (failedCount > 0) AppleTokens.warning else AppleTokens.textSecondary
                        )
                    }
                }

                Spacer(Modifier.width(8.dp))

                // Status slot
                Crossfade(
                    targetState = anyRunning,
                    animationSpec = AppleTokens.Motion.fade,
                    label = "tool group status"
                ) { running ->
                    when {
                        running -> CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = AppleTokens.textSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        failedCount > 0 -> Icon(
                            imageVector = TnIcons.AlertCircle,
                            contentDescription = stringResource(R.string.ui_failed),
                            tint = AppleTokens.warning,
                            modifier = Modifier.size(16.dp)
                        )
                        else -> Icon(
                            imageVector = TnIcons.Check,
                            contentDescription = stringResource(R.string.ui_done),
                            tint = AppleTokens.success,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                Icon(
                    imageVector = TnIcons.ChevronRight,
                    contentDescription = if (expanded) stringResource(R.string.ui_collapse) else stringResource(R.string.ui_expand),
                    tint = AppleTokens.textSecondary,
                    modifier = Modifier
                        .padding(start = 4.dp)
                        .size(18.dp)
                        .rotate(chevronRotation)
                )
            }

            if (anyRunning) {
                ToolCallProgress(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 10.dp)
                )
            }

            // Expanded: flat list of inset rows separated by hairlines (no nested cards)
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(animationSpec = AppleTokens.Motion.spatial) + fadeIn(AppleTokens.Motion.fade),
                exit = shrinkVertically(animationSpec = AppleTokens.Motion.spatial) + fadeOut(AppleTokens.Motion.fade)
            ) {
                Column(Modifier.fillMaxWidth()) {
                    calls.forEach { call ->
                        HorizontalDivider(
                            modifier = Modifier.padding(start = AppleTokens.tileInset),
                            color = AppleTokens.separator.copy(alpha = AppleTokens.hairlineAlpha)
                        )
                        FlatToolRow(
                            call = call,
                            result = results[call.id],
                            running = call.id in activeIds,
                            onOpenFile = onOpenFile,
                            showLiveCode = showLiveCode,
                            onWatchBrowser = onWatchBrowser
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }
        }
    }
}

/**
 * Flat row inside an expanded group card or work summary.
 * Avoids card-in-card nesting, maintains 41dp inset line alignment.
 */
@Composable
private fun FlatToolRow(
    call: ToolCallData,
    result: ToolCallResult?,
    running: Boolean,
    onOpenFile: (path: String, line: Int?) -> Unit,
    showLiveCode: Boolean = true,
    onWatchBrowser: ((String?) -> Unit)? = null
) {
    if (call.name == "todo_write" || call.name == "todo") return

    if (showLiveCode && call.name in LiveCodePreview.tools) {
        val savedPreview by produceState<LiveCodeDraft?>(initialValue = null, call, result, running) {
            value = withContext(Dispatchers.Default) {
                LiveCodePreview.fromCall(
                    id = call.id,
                    tool = call.name,
                    argumentsJson = call.argumentsJson,
                    resultText = result?.text,
                    isError = result?.isError ?: false,
                    running = running
                )
            }
        }
        savedPreview?.let { draft ->
            LiveCodeCard(
                draft = draft,
                awaitingApproval = false,
                onOpenFile = { path -> onOpenFile(path, null) },
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
            )
            return
        }
    }

    var rowExpanded by rememberSaveable(call.id) { mutableStateOf(false) }
    val presentation = remember(call.name, call.argumentsJson, result?.text, result?.isError) {
        toolPresentation(call.name, call.argumentsJson, result?.text, result?.isError ?: false)
    }
    val details by produceState<ToolCardDetails?>(initialValue = null, call.name, call.argumentsJson) {
        value = withContext(Dispatchers.Default) {
            ToolCardDetails(
                name = call.name,
                raw = call.argumentsJson,
                arguments = prettyArgs(call.argumentsJson),
                patch = if (call.name == "apply_patch" || call.name.contains("patch")) {
                    runCatching {
                        JSONObject(call.argumentsJson).optString("patch").takeIf { it.isNotBlank() }
                    }.getOrNull()
                } else null
            )
        }
    }

    val active = running && result == null
    val ok = result?.let { !it.isError }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { rowExpanded = !rowExpanded }
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(AppleTokens.tileSize)
                    .background(AppleTokens.categoryTint(call.name), AppleTokens.tileShape)
            ) {
                Icon(
                    imageVector = toolIcon(call.name),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = AppleTokens.glyph
                )
            }

            Spacer(Modifier.width(12.dp))

            Column(Modifier.weight(1f)) {
                Text(
                    text = presentation.title,
                    style = AppleTokens.Typography.rowTitle,
                    color = AppleTokens.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                presentation.detail?.let { detail ->
                    Text(
                        text = detail,
                        style = AppleTokens.Typography.rowDetail,
                        color = AppleTokens.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(Modifier.width(8.dp))

            when {
                active -> CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    color = AppleTokens.textSecondary,
                    modifier = Modifier.size(16.dp)
                )
                ok == true -> Icon(
                    imageVector = TnIcons.Check,
                    contentDescription = stringResource(R.string.ui_done),
                    tint = AppleTokens.success,
                    modifier = Modifier.size(16.dp)
                )
                ok == false -> Icon(
                    imageVector = TnIcons.AlertCircle,
                    contentDescription = stringResource(R.string.ui_failed),
                    tint = AppleTokens.warning,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        AnimatedVisibility(
            visible = rowExpanded,
            enter = expandVertically(animationSpec = AppleTokens.Motion.spatial) + fadeIn(AppleTokens.Motion.fade),
            exit = shrinkVertically(animationSpec = AppleTokens.Motion.spatial) + fadeOut(AppleTokens.Motion.fade)
        ) {
            Column(Modifier.padding(start = AppleTokens.tileInset, top = 8.dp)) {
                details?.patch?.let { patch ->
                    VisualDiffViewer(
                        diffText = patch,
                        maxHeight = 240.dp,
                        showFileHeader = false,
                        onOpenFile = { path -> onOpenFile(path, null) }
                    )
                } ?: MonoBlock(details?.arguments ?: call.argumentsJson.take(2000))

                result?.let { res ->
                    Spacer(Modifier.height(6.dp))
                    if (call.name in listOf("grep", "search_files", "web_search")) {
                        ClickableOutput(res.text.take(3000), onOpenFile)
                    } else {
                        MonoBlock(res.text.take(3000))
                    }
                }
            }
        }
    }
}

/**
 * TurnActivityCard = "Work summary" card.
 * Finished-turn receipt: quiet summary row by default, full tool activity history on tap.
 * Final assistant answer remains outside the card.
 */
@Composable
fun TurnActivityCard(
    calls: List<ToolCallData>,
    results: Map<String, ToolCallResult?>,
    workedLabel: String = "",
    onOpenFile: (path: String, line: Int?) -> Unit,
    showLiveCode: Boolean = true,
    onWatchBrowser: ((String?) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val visibleCalls = remember(calls) {
        calls.filter { it.name != "todo_write" && it.name != "todo" }
    }
    if (visibleCalls.isEmpty()) return

    var expanded by rememberSaveable(visibleCalls.joinToString(",") { it.id }) { mutableStateOf(false) }
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = AppleTokens.Motion.snappy,
        label = "work summary chevron"
    )

    val failedCount = remember(visibleCalls, results) { visibleCalls.count { results[it.id]?.isError == true } }
    val completedCount = remember(visibleCalls, results) { visibleCalls.count { results[it.id] != null } }

    val summaryTitle = remember(visibleCalls, results, workedLabel) {
        val editedCount = visibleCalls.count {
            it.name in listOf("edit_file", "write_file", "edit_file_slice", "apply_diff", "write_file_slice", "create_file")
        }
        val cmdCount = visibleCalls.count {
            it.name in listOf("run_command", "bash", "terminal", "exec")
        }
        val readCount = visibleCalls.count {
            it.name in listOf("read_file", "read_slice", "view_file")
        }
        when {
            workedLabel.isNotBlank() ->
                "Worked for $workedLabel"
            editedCount > 0 && cmdCount > 0 ->
                "Edited $editedCount ${if (editedCount == 1) "file" else "files"} · ran $cmdCount ${if (cmdCount == 1) "cmd" else "cmds"}"
            editedCount > 0 ->
                "Edited $editedCount ${if (editedCount == 1) "file" else "files"}"
            cmdCount > 0 ->
                "Ran $cmdCount ${if (cmdCount == 1) "command" else "commands"}"
            readCount > 0 ->
                "Read $readCount ${if (readCount == 1) "file" else "files"}"
            else ->
                "Work summary · ${visibleCalls.size} ${if (visibleCalls.size == 1) "step" else "steps"}"
        }
    }

    Surface(
        onClick = { expanded = !expanded },
        shape = AppleTokens.summaryShape,
        color = AppleTokens.card,
        border = BorderStroke(AppleTokens.hairline, AppleTokens.separator.copy(alpha = AppleTokens.hairlineAlpha)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                // Work Summary Icon (Monochrome tile)
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(AppleTokens.tileSize)
                        .background(AppleTokens.tile, AppleTokens.tileShape)
                ) {
                    Icon(
                        imageVector = if (failedCount > 0) TnIcons.AlertCircle else TnIcons.Check,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = if (failedCount > 0) AppleTokens.warning else AppleTokens.glyph
                    )
                }

                Spacer(Modifier.width(12.dp))

                Text(
                    text = summaryTitle,
                    style = AppleTokens.Typography.rowDetail.copy(fontWeight = FontWeight.Medium),
                    color = AppleTokens.textPrimary,
                    modifier = Modifier.weight(1f)
                )

                Text(
                    text = if (failedCount > 0) {
                        "$completedCount/${visibleCalls.size} · $failedCount note"
                    } else if (workedLabel.isNotBlank() && !summaryTitle.startsWith("Worked for")) {
                        workedLabel
                    } else {
                        "$completedCount / ${visibleCalls.size}"
                    },
                    style = AppleTokens.Typography.tabularCounter,
                    color = if (failedCount > 0) AppleTokens.warning else AppleTokens.textSecondary
                )

                Icon(
                    imageVector = TnIcons.ChevronRight,
                    contentDescription = if (expanded) stringResource(R.string.ui_collapse_activity) else stringResource(R.string.ui_expand_activity),
                    tint = AppleTokens.textSecondary,
                    modifier = Modifier
                        .padding(start = 6.dp)
                        .size(16.dp)
                        .rotate(chevronRotation)
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(animationSpec = AppleTokens.Motion.spatial) + fadeIn(AppleTokens.Motion.fade),
                exit = shrinkVertically(animationSpec = AppleTokens.Motion.spatial) + fadeOut(AppleTokens.Motion.fade)
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp)
                ) {
                    if (workedLabel.isNotBlank()) {
                        Text(
                            text = stringResource(R.string.ui_worked_for, workedLabel),
                            style = AppleTokens.Typography.rowDetail,
                            color = AppleTokens.textSecondary
                        )
                    }

                    visibleCalls.forEach { call ->
                        ToolCallCard(
                            call = call,
                            result = results[call.id],
                            running = false,
                            onOpenFile = onOpenFile,
                            showLiveCode = showLiveCode,
                            onWatchBrowser = onWatchBrowser
                        )
                    }
                }
            }
        }
    }
}

/**
 * Inline tool result image preview (e.g. browser screenshots) with full screen dialog on tap.
 */
@Composable
fun ToolResultImage(
    imagePath: String,
    caption: String? = null,
    previewHeight: Dp? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var fullScreen by rememberSaveable(imagePath) { mutableStateOf(false) }

    if (fullScreen) {
        val file = File(imagePath).takeIf { it.exists() }
            ?: File(context.filesDir, "images/$imagePath").takeIf { it.exists() }
        if (file != null) {
            ImagePreviewDialog(imageFile = file, onDismiss = { fullScreen = false })
        }
    }

    val bitmap by produceState<Bitmap?>(initialValue = null, imagePath) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val file = File(imagePath).takeIf { it.exists() }
                    ?: File(context.filesDir, "images/$imagePath").takeIf { it.exists() }
                    ?: return@runCatching null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, bounds)
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1024) {
                    sample *= 2
                }
                BitmapFactory.decodeFile(
                    file.absolutePath,
                    BitmapFactory.Options().apply { inSampleSize = sample }
                )
            }.getOrNull()
        }
    }

    bitmap?.let { bmp ->
        BoxWithConstraints(modifier.fillMaxWidth()) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = caption ?: stringResource(R.string.ui_open_image),
                contentScale = if (previewHeight == null) ContentScale.FillWidth else ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (previewHeight != null) Modifier.heightIn(max = previewHeight) else Modifier)
                    .clip(RoundedCornerShape(10.dp))
                    .border(AppleTokens.hairline, AppleTokens.separator.copy(alpha = AppleTokens.hairlineAlpha), RoundedCornerShape(10.dp))
                    .clickable { fullScreen = true }
            )
        }
    }
}

private data class ToolCardDetails(
    val name: String,
    val raw: String,
    val arguments: String,
    val patch: String?
)
