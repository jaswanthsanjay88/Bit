package com.bit.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bit.agent.approval.ApprovalMode
import com.bit.ui.theme.LocalBitHaptics

/**
 * Small indicator chip showing the active harness permission mode near the composer.
 */
@Composable
fun ApprovalModeChip(
    mode: ApprovalMode,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isTurbo = mode == ApprovalMode.TURBO
    val haptics = LocalBitHaptics.current

    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable {
                haptics.selection()
                onClick()
            },
        color = if (isTurbo) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f)
        else MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(
            1.dp,
            if (isTurbo) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        ),
        shape = RoundedCornerShape(8.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = if (isTurbo) Icons.Outlined.WarningAmber else Icons.Outlined.Shield,
                contentDescription = null,
                tint = if (isTurbo) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = mode.shortLabel,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                fontWeight = FontWeight.SemiBold,
                color = if (isTurbo) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

/**
 * Dialog letting the user pick between the 4 approval modes with 1-line descriptions.
 */
@Composable
fun ApprovalModePickerDialog(
    currentMode: ApprovalMode,
    onSelectMode: (ApprovalMode) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var pendingTurbo by remember { mutableStateOf(false) }

    if (pendingTurbo) {
        TurboWarningDialog(
            onConfirm = {
                pendingTurbo = false
                TurboBiometricAuth.requireTurboApproval(
                    context = context,
                    onApproved = {
                        onSelectMode(ApprovalMode.TURBO)
                        onDismiss()
                    }
                )
            },
            onDismiss = {
                pendingTurbo = false
            }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text("Harness Permission Mode")
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ApprovalMode.entries.forEach { mode ->
                    val isSelected = mode == currentMode
                    val isTurbo = mode == ApprovalMode.TURBO

                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                if (isTurbo && currentMode != ApprovalMode.TURBO) {
                                    pendingTurbo = true
                                } else {
                                    onSelectMode(mode)
                                    onDismiss()
                                }
                            },
                        shape = RoundedCornerShape(10.dp),
                        color = when {
                            isSelected && isTurbo -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                            isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                            else -> MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        border = BorderStroke(
                            1.dp,
                            when {
                                isSelected && isTurbo -> MaterialTheme.colorScheme.error
                                isSelected -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                            }
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = {
                                    if (isTurbo && currentMode != ApprovalMode.TURBO) {
                                        pendingTurbo = true
                                    } else {
                                        onSelectMode(mode)
                                        onDismiss()
                                    }
                                },
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = if (isTurbo) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                                )
                            )
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = mode.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isTurbo) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = mode.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

/**
 * Safety confirmation dialog displayed before enabling TURBO mode.
 */
@Composable
fun TurboWarningDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(32.dp)
            )
        },
        title = {
            Text(
                "Enable Turbo Mode?",
                color = MaterialTheme.colorScheme.error,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Text(
                "Turbo mode disables all approval prompts and safety sandbox restrictions. " +
                "Tools, file writes, package managers, and shell commands will execute automatically without confirmation.\n\n" +
                "Verify with your fingerprint or screen lock to keep Turbo mode active."
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                )
            ) {
                Text("Enable Turbo", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
