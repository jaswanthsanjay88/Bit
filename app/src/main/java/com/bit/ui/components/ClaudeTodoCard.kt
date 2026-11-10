package com.bit.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bit.models.todo.TodoItem
import com.bit.ui.screen.workspace.WorkspaceStatusColors

/**
 * Claude-style Task List Card.
 *
 * Invariants:
 * - Header: "Tasks X of Y" or "All Y tasks done" (collapsed when all done).
 * - States:
 *     - pending: empty circle
 *     - in_progress: small animated circular spinner
 *     - completed: filled check, text dimmed with animated strikethrough (~250ms), checkbox scale pop
 * - User interactive controls (48dp touch targets):
 *     - Tick / Untick
 *     - Add task
 *     - Edit task text
 *     - Delete task
 * - Items preserve order.
 */
@Composable
fun ClaudeTodoCard(
    todos: List<TodoItem>,
    onToggle: (String) -> Unit,
    onAdd: (String) -> Unit,
    onEdit: (String, String) -> Unit,
    onDelete: (String) -> Unit,
    modifier: Modifier = Modifier,
    initiallyExpanded: Boolean = true
) {
    if (todos.isEmpty()) return

    val total = todos.size
    val completedCount = todos.count { it.isCompleted }
    val allDone = (completedCount == total && total > 0)
    var expanded by rememberSaveable(allDone) { mutableStateOf(if (allDone) false else initiallyExpanded) }
    var isAddingTask by remember { mutableStateOf(false) }
    var newTaskText by remember { mutableStateOf("") }

    val scheme = MaterialTheme.colorScheme
    val successColor = WorkspaceStatusColors.success()

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp)),
        color = scheme.surfaceContainerLow,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.4f))
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            // Header Row (48dp touch target)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (allDone) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = "All tasks done",
                            tint = successColor,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "All $total tasks done",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = successColor
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Checklist,
                            contentDescription = "Tasks",
                            tint = scheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Tasks $completedCount of $total",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurface
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Add Task Button (48dp)
                    IconButton(
                        onClick = {
                            isAddingTask = true
                            expanded = true
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = "Add Task",
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    // Chevron Button (48dp)
                    IconButton(
                        onClick = { expanded = !expanded },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = if (expanded) "Collapse tasks" else "Expand tasks",
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // Inline Add Task Input
            AnimatedVisibility(visible = isAddingTask) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp)
                ) {
                    OutlinedTextField(
                        value = newTaskText,
                        onValueChange = { newTaskText = it },
                        placeholder = { Text("New task...", fontSize = 13.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        trailingIcon = {
                            Row {
                                IconButton(
                                    onClick = {
                                        if (newTaskText.isNotBlank()) {
                                            onAdd(newTaskText.trim())
                                            newTaskText = ""
                                            isAddingTask = false
                                        }
                                    },
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Icon(Icons.Filled.Check, contentDescription = "Save", tint = successColor)
                                }
                                IconButton(
                                    onClick = {
                                        newTaskText = ""
                                        isAddingTask = false
                                    },
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Icon(Icons.Filled.Close, contentDescription = "Cancel", tint = scheme.error)
                                }
                            }
                        }
                    )
                }
            }

            // Expanded Item List
            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    todos.forEach { todo ->
                        key(todo.id) {
                            ClaudeTodoItemRow(
                                todo = todo,
                                onToggle = { onToggle(todo.id) },
                                onEdit = { newText -> onEdit(todo.id, newText) },
                                onDelete = { onDelete(todo.id) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ClaudeTodoItemRow(
    todo: TodoItem,
    onToggle: () -> Unit,
    onEdit: (String) -> Unit,
    onDelete: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val successColor = WorkspaceStatusColors.success()
    var isEditing by remember { mutableStateOf(false) }
    var editContent by remember(todo.content) { mutableStateOf(todo.content) }

    // Checkbox scale pop animation
    val scalePop = remember { Animatable(1f) }
    LaunchedEffect(todo.isCompleted) {
        if (todo.isCompleted) {
            scalePop.snapTo(1.25f)
            scalePop.animateTo(1f, animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing))
        }
    }

    // Strikethrough progress animation (~250ms)
    val strikeProgress by animateFloatAsState(
        targetValue = if (todo.isCompleted) 1f else 0f,
        animationSpec = tween(durationMillis = 250, easing = FastOutSlowInEasing),
        label = "strikeProgress"
    )

    if (isEditing) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = editContent,
                onValueChange = { editContent = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium
            )
            IconButton(
                onClick = {
                    if (editContent.isNotBlank()) {
                        onEdit(editContent.trim())
                    }
                    isEditing = false
                },
                modifier = Modifier.size(48.dp)
            ) {
                Icon(Icons.Filled.Check, contentDescription = "Save edit", tint = successColor)
            }
            IconButton(
                onClick = {
                    editContent = todo.content
                    isEditing = false
                },
                modifier = Modifier.size(48.dp)
            ) {
                Icon(Icons.Filled.Close, contentDescription = "Cancel edit", tint = scheme.error)
            }
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable { onToggle() }
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // State Icon Button (48dp touch target)
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clickable { onToggle() },
                contentAlignment = Alignment.Center
            ) {
                when {
                    todo.isCompleted -> {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = "Completed",
                            tint = successColor,
                            modifier = Modifier
                                .size(20.dp)
                                .scale(scalePop.value)
                        )
                    }
                    todo.isInProgress -> {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = scheme.primary
                        )
                    }
                    else -> {
                        Icon(
                            imageVector = Icons.Outlined.RadioButtonUnchecked,
                            contentDescription = "Pending",
                            tint = scheme.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // Task Content with animated strike-through & dimming
            Text(
                text = todo.content,
                style = MaterialTheme.typography.bodyMedium.copy(
                    textDecoration = if (strikeProgress > 0.5f) TextDecoration.LineThrough else TextDecoration.None
                ),
                color = if (todo.isCompleted) {
                    scheme.onSurfaceVariant.copy(alpha = 0.55f)
                } else {
                    scheme.onSurface
                },
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 4.dp)
            )

            // Edit button (48dp touch target)
            IconButton(
                onClick = { isEditing = true },
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Edit,
                    contentDescription = "Edit task",
                    tint = scheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.size(16.dp)
                )
            }

            // Delete button (48dp touch target)
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.DeleteOutline,
                    contentDescription = "Delete task",
                    tint = scheme.error.copy(alpha = 0.7f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/**
 * Pinned collapsed bar above composer while run is active.
 * Shows the current in-progress item as one line: e.g. "Running tests · 3/7"
 * Tap to expand full task list.
 */
@Composable
fun ActiveTodoPinnedBar(
    todos: List<TodoItem>,
    isGenerating: Boolean,
    onToggle: (String) -> Unit,
    onAdd: (String) -> Unit,
    onEdit: (String, String) -> Unit,
    onDelete: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (!isGenerating || todos.isEmpty()) return

    val total = todos.size
    val done = todos.count { it.isCompleted }
    val inProgress = todos.firstOrNull { it.isInProgress }
    val displayTask = inProgress ?: todos.firstOrNull { it.isPending } ?: todos.first()

    var showExpandedCard by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme

    Column(modifier = modifier.fillMaxWidth()) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable { showExpandedCard = !showExpandedCard },
            color = scheme.surfaceContainerHigh,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, scheme.primary.copy(alpha = 0.35f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = scheme.primary
                )
                Text(
                    text = "${displayTask.content} · $done/$total",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (showExpandedCard) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (showExpandedCard) "Collapse" else "Expand",
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        AnimatedVisibility(visible = showExpandedCard) {
            Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                ClaudeTodoCard(
                    todos = todos,
                    onToggle = onToggle,
                    onAdd = onAdd,
                    onEdit = onEdit,
                    onDelete = onDelete,
                    initiallyExpanded = true
                )
            }
        }
    }
}
