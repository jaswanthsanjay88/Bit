package com.bit.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bit.agent.harness.tools.AskUserBatchRequest
import com.bit.agent.harness.tools.AskUserCompletedSummary
import com.bit.agent.harness.tools.AskUserQuestionSpec
import com.bit.agent.harness.tools.AskUserQuestionType
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.DesignStyle
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.LocalDesignStyle

/**
 * Apple-grade multi-question clarification panel docked cleanly above the composer.
 * Max height 55% of screen height, `1 of N` dot progress, Skip button, checkmark rows,
 * Recommended prefill badges, inline Other text entry, and Continue/Send progression.
 */
@Composable
fun AskUserDockedPanel(
    batch: AskUserBatchRequest,
    onSubmit: (answers: Map<String, Any?>, skipped: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalBitHaptics.current
    val isGlass = LocalDesignStyle.current == DesignStyle.LIQUID_GLASS
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val maxPanelHeight = (LocalConfiguration.current.screenHeightDp * 0.55f).dp.coerceIn(240.dp, 460.dp)
    if (batch.questions.isEmpty()) return

    key(batch.callId) {
        var stepIndex by remember { mutableIntStateOf(0) }
        val singleSelections = remember {
            mutableStateMapOf<String, String>().apply {
                batch.questions.forEach { q ->
                    if (q.type == AskUserQuestionType.SINGLE || q.type == AskUserQuestionType.CONFIRM) {
                        q.defaultValues.firstOrNull()?.let { put(q.id, it) }
                    }
                }
            }
        }
        val multiSelections = remember {
            mutableStateMapOf<String, Set<String>>().apply {
                batch.questions.forEach { q ->
                    if (q.type == AskUserQuestionType.MULTI && q.defaultValues.isNotEmpty()) {
                        put(q.id, q.defaultValues.toSet())
                    }
                }
            }
        }
        val textInputs = remember {
            mutableStateMapOf<String, String>().apply {
                batch.questions.forEach { q ->
                    if (q.type == AskUserQuestionType.TEXT && q.defaultValues.isNotEmpty()) {
                        put(q.id, q.defaultValues.first())
                    }
                }
            }
        }
        val otherEnabled = remember { mutableStateMapOf<String, Boolean>() }
        val otherText = remember { mutableStateMapOf<String, String>() }

        val total = batch.questions.size
        val safeIdx = stepIndex.coerceIn(0, total - 1)
        val currentQ = batch.questions[safeIdx]

        fun buildAllAnswers(): Map<String, Any?> {
            val out = LinkedHashMap<String, Any?>()
            batch.questions.forEach { q ->
                when (q.type) {
                    AskUserQuestionType.SINGLE, AskUserQuestionType.CONFIRM -> {
                        val custom = if (otherEnabled[q.id] == true) otherText[q.id]?.trim() else null
                        val valStr = custom?.takeIf { it.isNotBlank() } ?: singleSelections[q.id]
                        if (q.type == AskUserQuestionType.CONFIRM && valStr != null) {
                            out[q.id] = valStr.equals("Yes", ignoreCase = true)
                        } else if (!valStr.isNullOrBlank()) {
                            out[q.id] = valStr
                        }
                    }
                    AskUserQuestionType.MULTI -> {
                        val list = multiSelections[q.id].orEmpty().toMutableList()
                        val custom = if (otherEnabled[q.id] == true) otherText[q.id]?.trim() else null
                        if (!custom.isNullOrBlank()) list += custom
                        if (list.isNotEmpty()) out[q.id] = list
                    }
                    AskUserQuestionType.TEXT -> {
                        val t = textInputs[q.id]?.trim()
                        if (!t.isNullOrBlank()) out[q.id] = t
                    }
                }
            }
            return out
        }

        fun hasValidAnswer(q: AskUserQuestionSpec): Boolean = when (q.type) {
            AskUserQuestionType.SINGLE, AskUserQuestionType.CONFIRM -> {
                val custom = otherEnabled[q.id] == true && !otherText[q.id].isNullOrBlank()
                custom || !singleSelections[q.id].isNullOrBlank()
            }
            AskUserQuestionType.MULTI -> {
                val custom = otherEnabled[q.id] == true && !otherText[q.id].isNullOrBlank()
                custom || !multiSelections[q.id].isNullOrEmpty()
            }
            AskUserQuestionType.TEXT -> !textInputs[q.id].isNullOrBlank()
        }

        Surface(
            shape = RoundedCornerShape(24.dp),
            color = if (isGlass) scheme.surfaceContainerHigh.copy(alpha = 0.92f) else scheme.surfaceContainerLow,
            border = BorderStroke(1.dp, scheme.outlineVariant),
            tonalElevation = 2.dp,
            modifier = modifier
                .fillMaxWidth()
                .heightIn(max = maxPanelHeight)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Header: Progress dots / "1 of N" + Optional title + Skip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        if (total > 1) {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                for (idx in 0 until total) {
                                    Box(
                                        modifier = Modifier
                                            .size(if (idx == stepIndex) 8.dp else 6.dp)
                                            .clip(CircleShape)
                                            .background(
                                                when {
                                                    idx == stepIndex -> scheme.primary
                                                    idx < stepIndex -> scheme.primary.copy(alpha = 0.45f)
                                                    else -> scheme.outlineVariant
                                                }
                                            )
                                    )
                                }
                            }
                            Text(
                                text = "${stepIndex + 1} of $total",
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                color = scheme.onSurfaceVariant
                            )
                        }
                        batch.title?.let { title ->
                            Text(
                                text = title,
                                style = MaterialTheme.typography.labelLarge,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    TextButton(
                        onClick = {
                            haptics.selection()
                            onSubmit(emptyMap(), true)
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier.heightIn(min = 40.dp)
                    ) {
                        Text("Skip", color = scheme.onSurfaceVariant)
                    }
                }

                // Question content (scrollable inside the 55% cap)
                AnimatedContent(
                    targetState = currentQ,
                    transitionSpec = {
                        if (reduceMotion) fadeIn(tween(80)) togetherWith fadeOut(tween(80))
                        else fadeIn(tween(150)) togetherWith fadeOut(tween(100))
                    },
                    label = "ask_user_step",
                    modifier = Modifier.weight(1f, fill = false)
                ) { q ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = q.question,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium,
                            color = scheme.onSurface
                        )

                        when (q.type) {
                            AskUserQuestionType.SINGLE, AskUserQuestionType.CONFIRM -> {
                                val selectedLabel = singleSelections[q.id]
                                val usingOther = otherEnabled[q.id] == true
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = scheme.surfaceContainerLowest,
                                    border = BorderStroke(1.dp, scheme.outlineVariant),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        q.options.forEachIndexed { idx, opt ->
                                            val isSelected = !usingOther && selectedLabel == opt.label
                                            val isRecommended = q.defaultValues.any { it.equals(opt.label, ignoreCase = true) }
                                            QuestionChoiceRow(
                                                label = opt.label,
                                                description = opt.description,
                                                selected = isSelected,
                                                isRecommended = isRecommended,
                                                onClick = {
                                                    haptics.selection()
                                                    otherEnabled[q.id] = false
                                                    singleSelections[q.id] = opt.label
                                                }
                                            )
                                            if (idx < q.options.lastIndex || q.allowOther) {
                                                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.45f))
                                            }
                                        }
                                        if (q.allowOther) {
                                            QuestionChoiceRow(
                                                label = "Other…",
                                                description = null,
                                                selected = usingOther,
                                                isRecommended = false,
                                                onClick = {
                                                    haptics.selection()
                                                    otherEnabled[q.id] = true
                                                }
                                            )
                                        }
                                    }
                                }
                                AnimatedVisibility(visible = usingOther && q.allowOther) {
                                    OutlinedTextField(
                                        value = otherText[q.id].orEmpty(),
                                        onValueChange = { otherText[q.id] = it },
                                        placeholder = { Text("Type your answer…") },
                                        singleLine = false,
                                        maxLines = 3,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }

                            AskUserQuestionType.MULTI -> {
                                val selectedSet = multiSelections[q.id].orEmpty()
                                val usingOther = otherEnabled[q.id] == true
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = scheme.surfaceContainerLowest,
                                    border = BorderStroke(1.dp, scheme.outlineVariant),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        q.options.forEachIndexed { idx, opt ->
                                            val isSelected = opt.label in selectedSet
                                            val isRecommended = q.defaultValues.any { it.equals(opt.label, ignoreCase = true) }
                                            QuestionChoiceRow(
                                                label = opt.label,
                                                description = opt.description,
                                                selected = isSelected,
                                                isRecommended = isRecommended,
                                                onClick = {
                                                    haptics.selection()
                                                    val next = if (isSelected) selectedSet - opt.label else selectedSet + opt.label
                                                    multiSelections[q.id] = next
                                                }
                                            )
                                            if (idx < q.options.lastIndex || q.allowOther) {
                                                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.45f))
                                            }
                                        }
                                        if (q.allowOther) {
                                            QuestionChoiceRow(
                                                label = "Other…",
                                                description = null,
                                                selected = usingOther,
                                                isRecommended = false,
                                                onClick = {
                                                    haptics.selection()
                                                    otherEnabled[q.id] = !usingOther
                                                }
                                            )
                                        }
                                    }
                                }
                                AnimatedVisibility(visible = usingOther && q.allowOther) {
                                    OutlinedTextField(
                                        value = otherText[q.id].orEmpty(),
                                        onValueChange = { otherText[q.id] = it },
                                        placeholder = { Text("Add another detail…") },
                                        maxLines = 3,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }

                            AskUserQuestionType.TEXT -> {
                                OutlinedTextField(
                                    value = textInputs[q.id].orEmpty(),
                                    onValueChange = { textInputs[q.id] = it },
                                    placeholder = { Text("Type your answer…") },
                                    minLines = 2,
                                    maxLines = 5,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }

                // Bottom navigation row: optional Back + Continue / Send CTA
                val isLast = stepIndex >= total - 1
                val canAdvance = hasValidAnswer(currentQ)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (stepIndex > 0) {
                        TextButton(
                            onClick = {
                                haptics.selection()
                                stepIndex = (stepIndex - 1).coerceAtLeast(0)
                            },
                            modifier = Modifier.heightIn(min = 44.dp)
                        ) {
                            Text("Back")
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Button(
                        enabled = canAdvance,
                        onClick = {
                            if (isLast) {
                                haptics.success()
                                onSubmit(buildAllAnswers(), false)
                            } else {
                                haptics.selection()
                                stepIndex += 1
                            }
                        },
                        shape = CircleShape,
                        modifier = Modifier.heightIn(min = 44.dp)
                    ) {
                        Text(if (isLast) "Send" else "Continue")
                    }
                }
            }
        }
    }
}

@Composable
private fun QuestionChoiceRow(
    label: String,
    description: String?,
    selected: Boolean,
    isRecommended: Boolean,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clickable(onClick = onClick)
            .semantics { role = Role.Button }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(if (selected) scheme.primary else scheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = "Selected",
                    tint = scheme.onPrimary,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                    color = scheme.onSurface,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (isRecommended) {
                    Surface(
                        shape = CircleShape,
                        color = scheme.secondaryContainer
                    ) {
                        Text(
                            text = "Recommended",
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            if (!description.isNullOrBlank()) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun AskedQuestionsSummarySheet(
    summary: AskUserCompletedSummary,
    onDismiss: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                summary.title ?: if (summary.skipped) "Skipped questions" else "Asked ${summary.questionCount} ${if (summary.questionCount == 1) "question" else "questions"}"
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (summary.skipped) {
                    Text(
                        "You skipped answering so BIT continued with defaults.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant
                    )
                } else {
                    summary.pairs.forEach { (q, a) ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(q, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                            Text(a.ifBlank { "No answer" }, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurface)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}
