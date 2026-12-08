package com.bit.ui.screen.files

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bit.models.enums.ProviderType
import com.bit.ui.components.BitHeaderRow
import com.bit.ui.components.DesignTokens
import com.bit.ui.icons.TnIcons

@Composable
fun ModelPickerScreen(
    onModelPicked: (Uri, ProviderType, Uri?) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme

    var modelUri by remember { mutableStateOf<Uri?>(null) }
    var modelName by remember { mutableStateOf<String?>(null) }
    var modelSize by remember { mutableLongStateOf(0L) }

    var projectorUri by remember { mutableStateOf<Uri?>(null) }
    var projectorName by remember { mutableStateOf<String?>(null) }
    var projectorSize by remember { mutableLongStateOf(0L) }

    val modelPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {}
            modelUri = uri
            val (name, size) = queryFileInfo(context, uri)
            modelName = name
            modelSize = size
        }
    }

    val projectorPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {}
            projectorUri = uri
            val (name, size) = queryFileInfo(context, uri)
            projectorName = name
            projectorSize = size
        }
    }

    Scaffold(
        topBar = {
            BitHeaderRow(
                title = "Import Model",
                centerTitle = true,
                onBack = onClose,
                backIcon = TnIcons.ArrowLeft
            )
        },
        bottomBar = {
            Surface(
                color = scheme.background,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding()
                ) {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = scheme.outlineVariant.copy(alpha = 0.35f)
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 14.dp)
                    ) {
                        val isVlm = projectorUri != null
                        Button(
                            onClick = {
                                val uri = modelUri ?: return@Button
                                val provider = if (isVlm) ProviderType.VLM else ProviderType.GGUF
                                onModelPicked(uri, provider, projectorUri)
                            },
                            enabled = modelUri != null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = scheme.primary,
                                contentColor = scheme.onPrimary,
                                disabledContainerColor = scheme.surfaceContainerHigh,
                                disabledContentColor = scheme.onSurfaceVariant.copy(alpha = 0.55f)
                            )
                        ) {
                            Text(
                                text = if (isVlm) "Import Vision Model" else "Import GGUF Model",
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = (-0.1).sp
                                )
                            )
                        }
                    }
                }
            }
        },
        containerColor = scheme.background
    ) { inner ->
        Column(
            modifier = Modifier
                .padding(inner)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Text(
                text = "Import local weights for private, fast offline chat on your device.",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "MODEL FILES",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.6.sp
                    ),
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp)
                )

                Surface(
                    shape = DesignTokens.ShapeGroup,
                    color = scheme.surfaceContainerLow,
                    border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        AppleImportRow(
                            icon = if (modelUri != null) TnIcons.CircleCheck else TnIcons.Cpu,
                            iconSelected = modelUri != null,
                            title = modelName ?: "Base Model (.gguf)",
                            subtitle = when {
                                modelUri == null -> "Required · Weights file"
                                modelSize > 0 -> "${formatByteSize(modelSize)} · Ready to import"
                                else -> "Ready to import"
                            },
                            actionLabel = if (modelUri == null) "Select" else "Change",
                            onClick = { modelPickerLauncher.launch(arrayOf("application/octet-stream", "*/*")) }
                        )

                        HorizontalDivider(
                            modifier = Modifier.padding(start = 68.dp),
                            thickness = 0.5.dp,
                            color = scheme.outlineVariant.copy(alpha = 0.35f)
                        )

                        AppleImportRow(
                            icon = TnIcons.Eye,
                            iconSelected = projectorUri != null,
                            title = projectorName ?: "Vision Projector (mmproj)",
                            subtitle = when {
                                projectorUri == null -> "Optional · Multimodal image input"
                                projectorSize > 0 -> "${formatByteSize(projectorSize)} · Vision enabled"
                                else -> "Vision enabled"
                            },
                            actionLabel = if (projectorUri == null) "Attach" else null,
                            onClear = if (projectorUri != null) {
                                {
                                    projectorUri = null
                                    projectorName = null
                                    projectorSize = 0L
                                }
                            } else null,
                            onClick = { projectorPickerLauncher.launch(arrayOf("application/octet-stream", "*/*")) }
                        )
                    }
                }

                Text(
                    text = "Works offline with llama.cpp (TurboQuant, Qwen 3.5, LFM3, Gemma 4, Bonsai 1-bit) and multimodal mmproj files.",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant.copy(alpha = 0.8f),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun AppleImportRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconSelected: Boolean,
    title: String,
    subtitle: String,
    actionLabel: String?,
    onClear: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(DesignTokens.ShapeTile)
                .background(
                    if (iconSelected) scheme.primary.copy(alpha = 0.14f)
                    else scheme.surfaceContainerHigh
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = if (iconSelected) scheme.primary else scheme.onSurfaceVariant
            )
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = if (iconSelected) scheme.primary else scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (onClear != null) {
            IconButton(
                onClick = onClear,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = TnIcons.X,
                    contentDescription = "Remove",
                    modifier = Modifier.size(16.dp),
                    tint = scheme.onSurfaceVariant
                )
            }
        } else if (!actionLabel.isNullOrBlank()) {
            Surface(
                shape = CircleShape,
                color = scheme.surfaceContainerHighest,
                onClick = onClick
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = scheme.primary,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                )
            }
        }
    }
}

private fun queryFileInfo(context: Context, uri: Uri): Pair<String, Long> {
    var name = "Model File"
    var size = 0L
    try {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIdx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            val sizeIdx = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
            if (cursor.moveToFirst()) {
                if (nameIdx != -1) name = cursor.getString(nameIdx) ?: name
                if (sizeIdx != -1) size = cursor.getLong(sizeIdx)
            }
        }
    } catch (_: Exception) {}
    return Pair(name, size)
}

private fun formatByteSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) {
        String.format(java.util.Locale.US, "%.2f GB", mb / 1024.0)
    } else {
        String.format(java.util.Locale.US, "%.1f MB", mb)
    }
}
