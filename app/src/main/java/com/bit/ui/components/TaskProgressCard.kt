package com.bit.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bit.agent.run.TaskRecord

/**
 * Ported from Android Harness TaskProgressCard.
 * Displays when a task is interrupted by network drop, timeout, or process death,
 * allowing instant continuation from saved checkpoints.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TaskProgressCard(
    record: TaskRecord,
    busy: Boolean,
    onResume: () -> Unit,
    onResumeWithModel: () -> Unit,
    onDiscard: () -> Unit,
    onOpenContextLimits: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!record.resumable || record.status == "running" || busy) return

    val scheme = MaterialTheme.colorScheme
    val interrupted = record.status == "interrupted" || record.status == "waiting_network"
    var showDropdown by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        shape = RoundedCornerShape(18.dp),
        color = scheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.5f)),
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    modifier = Modifier.size(36.dp),
                    color = if (interrupted) scheme.errorContainer else scheme.secondaryContainer
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (interrupted) Icons.Default.ErrorOutline else Icons.Default.Pause,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = if (interrupted) scheme.onErrorContainer else scheme.onSecondaryContainer
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = if (interrupted) "Task interrupted" else "Task paused",
                        style = MaterialTheme.typography.titleMedium,
                        color = scheme.onSurface
                    )
                    Text(
                        text = record.reason ?: "Your progress is saved. Continue from the last completed action.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onOpenContextLimits) {
                    Text("Context & limits")
                }

                Box {
                    Row {
                        Button(
                            onClick = onResume,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = scheme.primary,
                                contentColor = scheme.onPrimary
                            )
                        ) {
                            Text("Resume task")
                        }
                        TextButton(
                            onClick = { showDropdown = !showDropdown },
                            modifier = Modifier.padding(start = 2.dp)
                        ) {
                            Icon(Icons.Default.ArrowDropDown, contentDescription = "More resume options")
                        }
                    }

                    DropdownMenu(
                        expanded = showDropdown,
                        onDismissRequest = { showDropdown = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Resume with another model") },
                            onClick = {
                                showDropdown = false
                                onResumeWithModel()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Discard / Clear task") },
                            onClick = {
                                showDropdown = false
                                onDiscard()
                            }
                        )
                    }
                }
            }
        }
    }
}
