package com.bit.ui.screen.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bit.ui.theme.CustomPalette
import com.bit.ui.theme.MaterialPaletteGenerator

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomPaletteCreatorSheet(
    editingPalette: CustomPalette?,
    onDismiss: () -> Unit,
    onSave: (name: String, seedArgb: Long) -> Unit,
    onDelete: (() -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val initialColor = editingPalette?.seedColor ?: MaterialTheme.colorScheme.primary
    val initialHsv = remember(initialColor) {
        val arr = FloatArray(3)
        android.graphics.Color.colorToHSV(initialColor.toArgb(), arr)
        arr
    }

    var hue by remember { mutableFloatStateOf(initialHsv[0]) }
    var saturation by remember { mutableFloatStateOf(initialHsv[1].coerceIn(0.15f, 1f)) }
    var value by remember { mutableFloatStateOf(initialHsv[2].coerceIn(0.25f, 1f)) }
    val selectedColor = remember(hue, saturation, value) {
        MaterialPaletteGenerator.hsvToColor(hue, saturation, value)
    }

    var hexText by remember(selectedColor) {
        mutableStateOf(MaterialPaletteGenerator.colorToHex(selectedColor))
    }
    var nameText by remember(editingPalette) {
        mutableStateOf(editingPalette?.name ?: "My Palette")
    }

    val generated = remember(selectedColor) {
        MaterialPaletteGenerator.generateTonalSchemes(selectedColor)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = if (editingPalette != null) "Edit palette" else "Create palette",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Choose your colors. Material creates readable light and dark shades.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // 2D Saturation / Value Picker Canvas
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(150.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .pointerInput(hue) {
                        detectTapGestures { pos ->
                            saturation = (pos.x / size.width.toFloat()).coerceIn(0f, 1f)
                            value = (1f - (pos.y / size.height.toFloat())).coerceIn(0f, 1f)
                        }
                    }
                    .pointerInput(hue) {
                        detectDragGestures { change, _ ->
                            change.consume()
                            saturation = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                            value = (1f - (change.position.y / size.height.toFloat())).coerceIn(0f, 1f)
                        }
                    }
            ) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    val huePure = MaterialPaletteGenerator.hsvToColor(hue, 1f, 1f)
                    drawRect(
                        brush = Brush.horizontalGradient(listOf(Color.White, huePure))
                    )
                    drawRect(
                        brush = Brush.verticalGradient(listOf(Color.Transparent, Color.Black))
                    )
                    val cx = saturation * size.width
                    val cy = (1f - value) * size.height
                    drawCircle(
                        color = Color.White,
                        radius = 10.dp.toPx(),
                        center = Offset(cx, cy),
                        style = Stroke(width = 2.5.dp.toPx())
                    )
                    drawCircle(
                        color = selectedColor,
                        radius = 7.dp.toPx(),
                        center = Offset(cx, cy)
                    )
                }
            }

            // Hue strip slider
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp)
                    .clip(CircleShape)
                    .pointerInput(Unit) {
                        detectTapGestures { pos ->
                            hue = ((pos.x / size.width.toFloat()) * 360f).coerceIn(0f, 359f)
                        }
                    }
                    .pointerInput(Unit) {
                        detectDragGestures { change, _ ->
                            change.consume()
                            hue = ((change.position.x / size.width.toFloat()) * 360f).coerceIn(0f, 359f)
                        }
                    }
            ) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    val stops = List(7) { idx ->
                        MaterialPaletteGenerator.hsvToColor(idx * 60f, 1f, 1f)
                    }
                    drawRect(brush = Brush.horizontalGradient(stops))
                    val hx = (hue / 360f) * size.width
                    drawCircle(
                        color = Color.White,
                        radius = 11.dp.toPx(),
                        center = Offset(hx, size.height / 2f),
                        style = Stroke(width = 2.5.dp.toPx())
                    )
                }
            }

            // Name & Hex inputs
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(selectedColor)
                        .border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape)
                )
                OutlinedTextField(
                    value = nameText,
                    onValueChange = { nameText = it.take(24) },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.weight(1.2f)
                )
                OutlinedTextField(
                    value = hexText,
                    onValueChange = { input ->
                        hexText = input.take(9)
                        MaterialPaletteGenerator.parseHexColor(input)?.let { parsed ->
                            val arr = FloatArray(3)
                            android.graphics.Color.colorToHSV(parsed.toArgb(), arr)
                            hue = arr[0]
                            saturation = arr[1]
                            value = arr[2]
                        }
                    },
                    label = { Text("Hex") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            // Live Light + Dark preview side-by-side
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GeneratedSchemeMiniPreviewCard(
                    title = "Light",
                    scheme = generated.lightScheme,
                    modifier = Modifier.weight(1f)
                )
                GeneratedSchemeMiniPreviewCard(
                    title = "Dark",
                    scheme = generated.darkScheme,
                    modifier = Modifier.weight(1f)
                )
            }

            // Contrast verification status
            val contrastStr = String.format(java.util.Locale.US, "%.1f:1", generated.minContrastRatio)
            val contrastMsg = if (generated.contrastAdjusted) {
                "Contrast verified ($contrastStr) — tones auto-adjusted for 4.5:1 legibility."
            } else {
                "Contrast check passed ($contrastStr >= 4.5:1)."
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = contrastMsg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (onDelete != null) {
                    OutlinedButton(
                        onClick = onDelete,
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                } else {
                    FilledTonalButton(
                        onClick = onDismiss,
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text("Cancel")
                    }
                }
                Spacer(Modifier.weight(1f))
                Button(
                    onClick = {
                        onSave(nameText.trim().ifBlank { "Custom" }, selectedColor.toArgb().toLong() and 0xFFFFFFFFL)
                    },
                    modifier = Modifier.height(48.dp)
                ) {
                    Text(if (editingPalette != null) "Save" else "Create")
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun GeneratedSchemeMiniPreviewCard(
    title: String,
    scheme: ColorScheme,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = scheme.surface,
        border = BorderStroke(1.dp, scheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant,
                fontWeight = FontWeight.SemiBold
            )
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = scheme.primaryContainer
            ) {
                Text(
                    text = "Prompt bubble",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
            Text(
                text = "Assistant response",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurface
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(scheme.primary)
            )
        }
    }
}
