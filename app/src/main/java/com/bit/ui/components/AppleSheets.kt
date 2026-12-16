package com.bit.ui.components

import android.os.Build
import android.view.WindowManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.rounded.ChevronRight
import com.bit.ui.icons.TnIcons
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.AppleTokens
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.LocalDarkMode
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop

@Immutable
data class ToggleItem(
    val title: String,
    val checked: Boolean,
    val onChange: (Boolean) -> Unit
)

@Immutable
data class LinkItem(
    val title: String,
    val value: String,
    val onClick: () -> Unit
)

@Immutable
data class TileItem(
    val title: String,
    val icon: ImageVector,
    val enabled: Boolean = true,
    val onClick: () -> Unit
)

fun defaultTiles(
    photos: () -> Unit,
    files: () -> Unit,
    models: (() -> Unit)? = null,
    voice: (() -> Unit)? = null,
    photosEnabled: Boolean = true,
    filesEnabled: Boolean = true
): List<TileItem> = buildList {
    add(TileItem("Photos", TnIcons.Photo, enabled = photosEnabled, onClick = photos))
    add(TileItem("Files", TnIcons.Folder, enabled = filesEnabled, onClick = files))
    if (models != null) add(TileItem("Models", TnIcons.Cpu, enabled = true, onClick = models))
    if (voice != null) add(TileItem("Voice", TnIcons.LiveWaveform, enabled = true, onClick = voice))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppleModalSheet(
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    LaunchedEffect(Unit) {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
    }

    val isDark = LocalDarkMode.current
    val sheetBg = if (isDark) Color(0xFF1C1C1E) else Color(0xFFF2F2F7)
    val contentPrimary = if (isDark) Color.White else Color.Black

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = sheetBg,
        contentColor = contentPrimary,
        scrimColor = AppleTokens.sheetScrim,
        tonalElevation = 0.dp,
        contentWindowInsets = { WindowInsets(0) },
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = {
            val view = LocalView.current
            LaunchedEffect(view) {
                val win = (view.parent as? DialogWindowProvider)?.window
                runCatching {
                    @Suppress("DEPRECATION")
                    win?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    runCatching { win?.setBackgroundBlurRadius(56) }
                }
            }
            Box(
                Modifier
                    .padding(vertical = 10.dp)
                    .size(36.dp, 5.dp)
                    .background(AppleTokens.sheetSeparator, CircleShape)
            )
        }
    ) {
        val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.85f).dp
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            content = content
        )
    }
}

@Composable
internal fun AppleSegmentedControl(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    backdrop: Backdrop? = LocalBackdrop.current
) {
    val isDark = LocalDarkMode.current
    val haptics = LocalBitHaptics.current
    val textPrimary = if (isDark) Color.White else Color.Black
    val secondary = AppleTokens.sheetSecondary

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(AppleTokens.groupedCard, RoundedCornerShape(10.dp))
            .padding(2.dp)
    ) {
        options.forEachIndexed { i, label ->
            val isSelected = i == selected
            val bg by animateColorAsState(
                targetValue = if (isSelected) AppleTokens.sheetRaised else Color.Transparent,
                label = "apple_seg_bg"
            )
            val txt by animateColorAsState(
                targetValue = if (isSelected) textPrimary else secondary,
                label = "apple_seg_txt"
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(bg)
                    .selectable(isSelected, role = Role.Tab) {
                        if (!isSelected) {
                            haptics.selection()
                            onSelect(i)
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = txt,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
internal fun AppleGroupBox(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(AppleTokens.groupedCard),
        content = content
    )
}

@Composable
internal fun AppleSeparator(startPaddingDp: Int = 16) {
    HorizontalDivider(
        modifier = Modifier.padding(start = startPaddingDp.dp),
        thickness = 0.5.dp,
        color = AppleTokens.sheetSeparator
    )
}

@Composable
internal fun AppleSwitch(checked: Boolean) {
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val track by animateColorAsState(
        targetValue = if (checked) AppleTokens.sheetSwitchOn else AppleTokens.sheetSeparator,
        label = "apple_switch_track"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 22.dp else 2.dp,
        animationSpec = if (reduceMotion) spring(1f, 2000f) else spring(0.75f, 500f),
        label = "apple_switch_thumb"
    )
    Box(
        modifier = Modifier
            .size(51.dp, 31.dp)
            .background(track, CircleShape)
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset, y = 2.dp)
                .size(27.dp)
                .background(Color.White, CircleShape)
        )
    }
}

@Composable
private fun AppleSectionLabel(text: String, color: Color) {
    Text(
        text = text,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        color = color,
        modifier = Modifier.padding(start = 6.dp, bottom = 6.dp)
    )
}

@Composable
fun AddToChatSheet(
    planMode: Boolean,
    onPlanMode: (Boolean) -> Unit,
    tiles: List<TileItem>,
    toggles: List<ToggleItem>,
    links: List<LinkItem>,
    onDismiss: () -> Unit,
    isOfflineOnly: Boolean = false
) = AppleModalSheet(onDismiss = onDismiss) {
    val isDark = LocalDarkMode.current
    val haptics = LocalBitHaptics.current
    val secondary = AppleTokens.sheetSecondary
    val primaryText = if (isDark) Color.White else Color.Black
    val sheetBg = if (isDark) Color(0xFF1C1C1E) else Color(0xFFF2F2F7)

    val useGlassSheet = resolveEffectiveGlassMode() != com.bit.ui.theme.GlassEffectMode.OFF &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    // Sheet-scoped Kyant0 backdrop for glass action tiles & LiquidToggle controls
    val sheetBackdrop = rememberLayerBackdrop {
        drawRect(sheetBg)
        drawContent()
    }

    Box(modifier = Modifier.fillMaxWidth()) {
        // Sibling background layer captured into sheetBackdrop (kept separate from GlassSurface children to avoid cycles)
        Box(
            modifier = Modifier
                .matchParentSize()
                .then(if (useGlassSheet) Modifier.layerBackdrop(sheetBackdrop) else Modifier)
                .background(sheetBg)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!isOfflineOnly) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    AppleSectionLabel("Mode", secondary)
                    AppleSegmentedControl(
                        options = listOf("Build", "Plan"),
                        selected = if (planMode) 1 else 0,
                        onSelect = { onPlanMode(it == 1) },
                        backdrop = null
                    )
                }
            } else {
                AppleGroupBox {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = TnIcons.CloudOff,
                            contentDescription = null,
                            tint = secondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Offline mode · Local conversation only",
                            fontSize = 13.sp,
                            color = secondary
                        )
                    }
                }
            }

            if (tiles.isNotEmpty()) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    AppleSectionLabel("Attach", secondary)
                    CompositionLocalProvider(LocalBackdrop provides sheetBackdrop) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            tiles.forEach { tile ->
                                val tileAlpha = if (tile.enabled) 1f else 0.42f
                                GlassSurface(
                                    shape = RoundedCornerShape(14.dp),
                                    backdrop = sheetBackdrop,
                                    interactive = true,
                                    onClick = {
                                        haptics.selection()
                                        tile.onClick()
                                    },
                                    elevation = GlassElevation.None,
                                    blurRadius = LiquidGlassTokens.SmallControlBlurRadius,
                                    refractionHeight = 12.dp,
                                    refractionAmount = 24.dp,
                                    surfaceOverlay = AppleTokens.groupedCard.copy(alpha = 0.86f),
                                    opaqueFallbackColor = AppleTokens.groupedCard,
                                    rimStrokeWidth = 0.5.dp,
                                    rimStrokeColor = AppleTokens.sheetSeparator.copy(alpha = 0.45f),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(50.dp)
                                        .alpha(tileAlpha)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(horizontal = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
                                    ) {
                                        Icon(
                                            imageVector = tile.icon,
                                            contentDescription = tile.title,
                                            tint = primaryText,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Text(
                                            text = tile.title,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = primaryText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (toggles.isNotEmpty()) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    AppleSectionLabel("Options", secondary)
                    AppleGroupBox {
                        toggles.forEachIndexed { i, t ->
                            if (i > 0) AppleSeparator()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        haptics.selection()
                                        t.onChange(!t.checked)
                                    }
                                    .heightIn(min = 50.dp)
                                    .padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = t.title,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 12.dp),
                                    fontSize = 15.5.sp,
                                    color = primaryText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                BitSwitch(
                                    checked = t.checked,
                                    onCheckedChange = { next ->
                                        t.onChange(next)
                                    }
                                )
                            }
                        }
                    }
                }
            }

            if (links.isNotEmpty()) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    AppleSectionLabel("Workspace & safety", secondary)
                    AppleGroupBox {
                        links.forEachIndexed { i, l ->
                            if (i > 0) AppleSeparator()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        haptics.selection()
                                        l.onClick()
                                    }
                                    .heightIn(min = 50.dp)
                                    .padding(start = 16.dp, end = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = l.title,
                                    modifier = Modifier.weight(1f),
                                    fontSize = 15.5.sp,
                                    color = primaryText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = l.value,
                                    fontSize = 14.sp,
                                    color = secondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Icon(
                                    imageVector = TnIcons.ChevronRight,
                                    contentDescription = null,
                                    tint = secondary,
                                    modifier = Modifier
                                        .padding(start = 4.dp)
                                        .size(17.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
