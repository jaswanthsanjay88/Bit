package com.bit.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bit.ui.icons.TnIcons
import kotlinx.coroutines.delay

/**
 * Decodes standard HTML entities in model outputs (e.g. &quot; -> ", &#39; -> ').
 */
fun decodeHtmlEntities(input: String): String {
    if (input.isEmpty()) return ""
    return input
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&#39;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&amp;", "&")
        .replace("&nbsp;", " ")
        .replace("&#34;", "\"")
        .replace("&#38;", "&")
        .replace("&#60;", "<")
        .replace("&#62;", ">")
}

data class QuestionRequest(
    val callId: String,
    val question: String,
    val options: List<String> = emptyList(),
    val recommended: List<Int> = listOf(0),
    val multiSelect: Boolean = false,
    val autoContinueTimeoutMs: Long = 300_000L // 5 minutes default
)

@Composable
fun QuestionCard(
    question: QuestionRequest,
    onAnswer: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    key(question.callId, question.question, question.options) {
        QuestionCardBody(question, onAnswer, modifier)
    }
}

@Composable
private fun RecommendedBadge() {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.primaryContainer
    ) {
        Text(
            text = "Recommended",
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onPrimaryContainer
        )
    }
}

@Composable
private fun QuestionCardBody(
    question: QuestionRequest,
    onAnswer: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val decodedQuestion = remember(question.question) { decodeHtmlEntities(question.question) }
    val decodedOptions = remember(question.options) { question.options.map { decodeHtmlEntities(it) } }

    var selected by rememberSaveable { mutableStateOf(listOf<Int>()) }
    var writtenAnswer by rememberSaveable { mutableStateOf("") }
    var writing by rememberSaveable { mutableStateOf(decodedOptions.isEmpty()) }
    var submitted by rememberSaveable { mutableStateOf(false) }

    val autoContinueAt = remember(question.callId) {
        System.currentTimeMillis() + question.autoContinueTimeoutMs
    }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(autoContinueAt, submitted) {
        while (!submitted && now < autoContinueAt) {
            now = System.currentTimeMillis()
            delay(1000)
            if (now >= autoContinueAt && !submitted) {
                // Auto-pick the recommended option if user didn't answer in time
                val recommendedText = question.recommended.firstOrNull()
                    ?.let { decodedOptions.getOrNull(it) }
                    ?: decodedOptions.firstOrNull()
                if (!recommendedText.isNullOrBlank()) {
                    submitted = true
                    onAnswer(recommendedText)
                }
            }
        }
    }

    val answer = remember(selected, writing, writtenAnswer, decodedOptions) {
        val selectedAnswers = selected.sorted().mapNotNull { decodedOptions.getOrNull(it) }
        val written = if (writing && writtenAnswer.isNotBlank()) listOf(writtenAnswer.trim()) else emptyList()
        (selectedAnswers + written).joinToString("; ")
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = scheme.surfaceContainerHigh.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = scheme.primary.copy(alpha = 0.12f)
                ) {
                    Icon(
                        imageVector = TnIcons.Bulb,
                        contentDescription = null,
                        modifier = Modifier.padding(8.dp).size(20.dp),
                        tint = scheme.primary
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Question for you",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface
                    )
                    Text(
                        text = when {
                            decodedOptions.isEmpty() -> "Write your answer below"
                            question.multiSelect && selected.isNotEmpty() -> "${selected.size} selected (select all that apply)"
                            question.multiSelect -> "Select all that apply"
                            else -> "Choose one or write your own"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                }
            }

            SelectionContainer {
                Text(
                    text = decodedQuestion,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                    modifier = Modifier.semantics { heading() }
                )
            }

            if (decodedOptions.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .let { if (question.multiSelect) it else it.selectableGroup() },
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    decodedOptions.forEachIndexed { index, option ->
                        val isChecked = index in selected
                        val isRecommended = index in question.recommended
                        val choose = {
                            if (!question.multiSelect) writing = false
                            selected = if (!question.multiSelect) {
                                listOf(index)
                            } else {
                                if (isChecked) selected - index else selected + index
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isChecked) scheme.primary.copy(alpha = 0.08f) else scheme.surface,
                            border = BorderStroke(
                                1.dp,
                                if (isChecked) scheme.primary.copy(alpha = 0.8f) else scheme.outlineVariant.copy(alpha = 0.4f)
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 52.dp)
                                    .let {
                                        if (question.multiSelect) {
                                            it.toggleable(isChecked, enabled = !submitted, role = Role.Checkbox, onValueChange = { choose() })
                                        } else {
                                            it.selectable(isChecked, enabled = !submitted, role = Role.RadioButton, onClick = choose)
                                        }
                                    }
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (question.multiSelect) {
                                    Checkbox(checked = isChecked, onCheckedChange = null, enabled = !submitted)
                                } else {
                                    RadioButton(selected = isChecked, onClick = null, enabled = !submitted)
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = option,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isChecked) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (isChecked) scheme.primary else scheme.onSurface
                                    )
                                    if (isRecommended) {
                                        RecommendedBadge()
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (writing) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (selected.isEmpty()) "Your answer" else "Additional context",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant
                        )
                        if (decodedOptions.isNotEmpty()) {
                            IconButton(
                                onClick = { writtenAnswer = ""; writing = false },
                                enabled = !submitted,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = TnIcons.X,
                                    contentDescription = "Remove written answer",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = writtenAnswer,
                        onValueChange = { writtenAnswer = it },
                        enabled = !submitted,
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { contentDescription = "Written answer" },
                        placeholder = {
                            Text(if (selected.isEmpty()) "Write your answer..." else "Add extra context...")
                        },
                        textStyle = MaterialTheme.typography.bodyMedium,
                        shape = RoundedCornerShape(12.dp),
                        minLines = 1,
                        maxLines = 4,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
                    )
                }
            } else {
                TextButton(
                    onClick = {
                        if (!question.multiSelect) selected = emptyList()
                        writing = true
                    },
                    enabled = !submitted,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(imageVector = TnIcons.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (question.multiSelect && selected.isNotEmpty()) "Add a note" else "Write your own answer"
                    )
                }
            }

            // Countdown timer indicator
            val remainingSec = ((autoContinueAt - now) / 1000L).coerceAtLeast(0L)
            if (!submitted && remainingSec > 0 && decodedOptions.isNotEmpty()) {
                val mins = remainingSec / 60
                val secs = remainingSec % 60
                val timeStr = if (mins > 0) "${mins}m ${secs}s" else "${secs}s"
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = TnIcons.Clock,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                        tint = scheme.onSurfaceVariant.copy(alpha = 0.8f)
                    )
                    Text(
                        text = "Auto-continuing with recommended in $timeStr",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant.copy(alpha = 0.8f)
                    )
                }
            }

            Button(
                onClick = {
                    if (answer.isNotBlank() && !submitted) {
                        submitted = true
                        onAnswer(answer)
                    }
                },
                enabled = answer.isNotBlank() && !submitted,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Text(
                    text = if (submitted) "Answer sent" else "Send answer",
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.width(8.dp))
                Icon(
                    imageVector = TnIcons.ArrowRight,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
