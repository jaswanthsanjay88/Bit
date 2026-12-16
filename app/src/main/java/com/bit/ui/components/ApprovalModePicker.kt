package com.bit.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bit.agent.approval.ApprovalMode
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.AppleTokens
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.LocalDarkMode

fun approvalModeIcon(mode: ApprovalMode): ImageVector = when (mode) {
    ApprovalMode.REQUEST_REVIEW -> TnIcons.Lock
    ApprovalMode.DEFAULT -> TnIcons.ShieldLock
    ApprovalMode.AUTO -> TnIcons.Shield
    ApprovalMode.TURBO -> TnIcons.ShieldExclamation
}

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
                imageVector = approvalModeIcon(mode),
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
 * Shared local permission option row modeled cleanly after the Local Permissions sheet:
 * leading action glyph (Lock / ShieldLock / Shield / ShieldExclamation), crisp title + optional
 * "From settings" pill, humanized 1-line/2-line description, and trailing checkmark.
 */
@Composable
fun PermissionOptionRow(
    mode: ApprovalMode,
    isSelected: Boolean,
    showFromSettingsBadge: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = LocalDarkMode.current
    val scheme = MaterialTheme.colorScheme
    val isTurbo = mode == ApprovalMode.TURBO
    val primaryText = if (isDark) Color.White else Color.Black
    val secondary = AppleTokens.sheetSecondary
    val titleColor = if (isTurbo && isSelected) scheme.error else primaryText
    val iconColor = when {
        isTurbo -> scheme.error
        isSelected -> scheme.primary
        else -> secondary
    }
    val pillBg = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .selectable(
                selected = isSelected,
                role = Role.RadioButton,
                onClick = onClick
            )
            .background(
                when {
                    isSelected && isTurbo -> scheme.error.copy(alpha = if (isDark) 0.10f else 0.07f)
                    isSelected -> scheme.primary.copy(alpha = if (isDark) 0.09f else 0.06f)
                    else -> Color.Transparent
                }
            )
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Icon(
            imageVector = approvalModeIcon(mode),
            contentDescription = null,
            tint = iconColor,
            modifier = Modifier.size(21.dp)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = mode.title,
                    fontSize = 15.5.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    color = titleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (showFromSettingsBadge) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(pillBg)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "From settings",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = secondary,
                            maxLines = 1
                        )
                        Icon(
                            imageVector = TnIcons.InfoCircle,
                            contentDescription = null,
                            tint = secondary,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
            }
            Text(
                text = mode.description,
                fontSize = 13.sp,
                lineHeight = 17.sp,
                color = secondary
            )
        }
        if (isSelected) {
            Icon(
                imageVector = TnIcons.Check,
                contentDescription = "Selected",
                tint = if (isTurbo) scheme.error else scheme.primary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/**
 * Apple-inspired bottom sheet letting the user pick between permission modes
 * ("Local Permissions") with contextual icons and humanized descriptions.
 */
@Composable
fun ApprovalModePickerDialog(
    currentMode: ApprovalMode,
    onSelectMode: (ApprovalMode) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val haptics = LocalBitHaptics.current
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

    AppleModalSheet(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Local Permissions",
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = AppleTokens.sheetSecondary,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            AppleGroupBox {
                ApprovalMode.entries.forEachIndexed { idx, mode ->
                    if (idx > 0) AppleSeparator(startPaddingDp = 50)
                    val isSelected = mode == currentMode
                    val isTurbo = mode == ApprovalMode.TURBO
                    PermissionOptionRow(
                        mode = mode,
                        isSelected = isSelected,
                        showFromSettingsBadge = isSelected,
                        onClick = {
                            haptics.selection()
                            if (isTurbo && currentMode != ApprovalMode.TURBO) {
                                pendingTurbo = true
                            } else {
                                onSelectMode(mode)
                                onDismiss()
                            }
                        }
                    )
                }
            }
        }
    }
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
                TnIcons.AlertTriangle,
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
