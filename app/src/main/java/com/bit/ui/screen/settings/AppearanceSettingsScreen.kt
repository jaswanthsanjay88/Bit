package com.bit.ui.screen.settings

import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.FontDownload
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.bit.ui.components.M3WavyLinearProgressIndicator
import com.bit.ui.components.resolveEffectiveGlassMode
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.BitPresetThemes
import com.bit.ui.theme.BuiltinFont
import com.bit.ui.theme.ChatLayoutPrefs
import com.bit.ui.theme.ChatSpacingPreset
import com.bit.ui.theme.ColorMode
import com.bit.ui.theme.CustomPalette
import com.bit.ui.theme.GlassEffectMode
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.LocalDarkMode
import com.bit.ui.theme.MaterialPaletteGenerator
import com.bit.ui.theme.PresetTheme
import com.bit.ui.theme.ProgressBarStyle
import com.bit.ui.theme.WorkspaceLayout
import com.bit.ui.theme.findBitPresetTheme
import com.bit.ui.theme.toPresetTheme
import com.bit.viewmodel.SettingsViewModel
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private val APPEARANCE_SECTION_ORDER = listOf(
    "appearance_header",
    "appearance_agent",
    "appearance_workspace_layout",
    "appearance_motion_blur",
    "appearance_theme",
    "appearance_wallpaper_colors",
    "appearance_color_palette",
    "appearance_your_palettes",
    "appearance_progress_style",
    "appearance_chat_layout",
    "appearance_canvas",
    "appearance_glass_mode",
    "appearance_typography",
    "appearance_font_scale",
    "appearance_show_site_icons",
    "appearance_reset"
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun AppearanceSettingsScreen(
    viewModel: SettingsViewModel,
    snackbarHostState: SnackbarHostState,
    highlightedSettingId: String? = null,
    onHighlightConsumed: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalBitHaptics.current
    val isDark = LocalDarkMode.current
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val scheme = MaterialTheme.colorScheme
    val configuration = LocalConfiguration.current
    val isWideWindow = configuration.screenWidthDp >= 840

    val prefs by viewModel.appearancePrefs.collectAsStateWithLifecycle()
    val customFonts by viewModel.customFontsList.collectAsStateWithLifecycle()
    val showSiteIcons by viewModel.showSiteIcons.collectAsStateWithLifecycle()

    val listState = rememberLazyListState()

    LaunchedEffect(highlightedSettingId) {
        if (!highlightedSettingId.isNullOrBlank()) {
            val targetIdx = APPEARANCE_SECTION_ORDER.indexOf(highlightedSettingId)
            if (targetIdx >= 0) {
                listState.animateScrollToItem(targetIdx)
            }
            kotlinx.coroutines.delay(1400)
            onHighlightConsumed()
        }
    }

    // Launchers
    val fontPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            val resolvedName = com.bit.utils.FontFileManager(context).resolveDisplayName(uri)
            viewModel.importCustomFont(uri, resolvedName) { success ->
                Toast.makeText(
                    context,
                    if (success) "Font imported successfully" else "Invalid or unsupported font file",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    val canvasPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.setCanvasImageUri(uri) { ok ->
                if (!ok) Toast.makeText(context, "Couldn't load selected image", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // Palette Creator / Rename state
    var showPaletteSheet by remember { mutableStateOf(false) }
    var editingPalette by remember { mutableStateOf<CustomPalette?>(null) }
    var renamingPalette by remember { mutableStateOf<CustomPalette?>(null) }

    if (showPaletteSheet) {
        CustomPaletteCreatorSheet(
            editingPalette = editingPalette,
            onDismiss = { showPaletteSheet = false },
            onSave = { name, seed ->
                viewModel.upsertCustomPalette(editingPalette?.id, name, seed)
                showPaletteSheet = false
            },
            onDelete = editingPalette?.let { target ->
                {
                    viewModel.deleteCustomPalette(target.id)
                    showPaletteSheet = false
                }
            }
        )
    }

    renamingPalette?.let { target ->
        var newName by remember(target) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renamingPalette = null },
            title = { Text("Rename palette") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it.take(24) },
                    singleLine = true,
                    label = { Text("Palette name") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.renameCustomPalette(target.id, newName)
                    renamingPalette = null
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { renamingPalette = null }) { Text("Cancel") }
            }
        )
    }

    // Slider draft state for silky 60fps preview updates without waiting on DataStore roundtrips
    var draftLineSpacing by remember(prefs.chatLayout.lineSpacingMultiplier) {
        mutableStateOf(prefs.chatLayout.lineSpacingMultiplier)
    }
    var draftSideMarginDp by remember(prefs.chatLayout.sideMarginDp) {
        mutableStateOf(prefs.chatLayout.sideMarginDp)
    }
    val liveChatLayout = ChatLayoutPrefs(draftLineSpacing, draftSideMarginDp)

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize()
                .imePadding(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 12.dp,
                bottom = com.bit.ui.components.DesignTokens.bottomContentPadding()
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 0. Header summary tile
            item(key = "appearance_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Surface(
                        modifier = Modifier.size(48.dp),
                        shape = RoundedCornerShape(16.dp),
                        color = scheme.primaryContainer
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.Palette,
                                contentDescription = null,
                                tint = scheme.onPrimaryContainer,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                    Text(
                        text = "Workspace layout, theme and colors",
                        style = MaterialTheme.typography.titleMedium,
                        color = scheme.onSurface,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // 1. Agent avatar customization (sticky preview + 4 shapes + 5x2 palette + grouped behavior + reset)
            agentCustomizationItems(
                avatarPrefs = prefs.avatar,
                highlightedSettingId = highlightedSettingId,
                snackbarHostState = snackbarHostState,
                onSelectShape = { viewModel.setAvatarShape(it) },
                onSelectColorId = { viewModel.setAvatarColorId(it) },
                onSelectCustomColorArgb = { viewModel.setAvatarCustomColorArgb(it) },
                onToggleShowWhileWorking = { viewModel.setAvatarShowWhileWorking(it) },
                onTogglePlayfulStatus = { viewModel.setAvatarPlayfulStatus(it) },
                onToggleMoodTint = { viewModel.setAvatarMoodTint(it) },
                onSelectRendererMode = { viewModel.setAvatarRendererMode(it) },
                onResetAvatar = {
                    val snapshot = prefs.avatar
                    viewModel.resetAvatarPrefs()
                    snapshot
                },
                onRestoreAvatar = { viewModel.restoreAvatarPrefs(it) }
            )

            // 2. Workspace layout (sticky section header unpins the Agent preview cleanly when scrolling past)
            stickyHeader(key = "appearance_workspace_header") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(scheme.background)
                        .padding(top = 4.dp)
                ) {
                    AppleSectionHeader("Workspace layout")
                }
            }
            item(key = "appearance_workspace_layout") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppleSettingsCard(
                        modifier = Modifier.settingsHighlightPulse("appearance_workspace_layout", highlightedSettingId)
                    ) {
                        WorkspaceLayout.entries.forEachIndexed { idx, layout ->
                            val isDesktopUnavailable = layout == WorkspaceLayout.DESKTOP && !isWideWindow
                            val isSelected = prefs.workspaceLayout == layout
                            val desc = if (isDesktopUnavailable) {
                                "Needs a wider screen — two-pane workspace requires tablet or desktop width."
                            } else {
                                layout.description
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 60.dp)
                                    .selectable(
                                        selected = isSelected,
                                        enabled = !isDesktopUnavailable,
                                        role = Role.RadioButton,
                                        onClick = {
                                            haptics.selection()
                                            viewModel.setWorkspaceLayout(layout)
                                        }
                                    )
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                RadioButton(
                                    selected = isSelected,
                                    onClick = null,
                                    enabled = !isDesktopUnavailable
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = layout.title,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = if (isDesktopUnavailable) scheme.onSurface.copy(alpha = 0.45f) else scheme.onSurface,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                                    )
                                    Text(
                                        text = desc,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (isDesktopUnavailable) scheme.onSurfaceVariant.copy(alpha = 0.65f) else scheme.onSurfaceVariant,
                                        maxLines = 2
                                    )
                                }
                            }
                            if (idx < WorkspaceLayout.entries.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(start = 52.dp, end = 16.dp),
                                    color = scheme.outlineVariant.copy(alpha = 0.55f)
                                )
                            }
                        }
                    }
                    Text(
                        text = "Narrow windows keep one full-width panel.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                }
            }

            // 2. Motion blur while scrolling
            item(key = "appearance_motion_blur") {
                val blurSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                AppleSettingsCard(
                    modifier = Modifier.settingsHighlightPulse("appearance_motion_blur", highlightedSettingId)
                ) {
                    AppleSettingsSwitchRow(
                        title = "Motion blur while scrolling",
                        description = if (blurSupported) {
                            "Fast flicks blur the moving content. Slow reading stays sharp."
                        } else {
                            "Needs Android 12 or newer for hardware RenderEffect blur."
                        },
                        icon = Icons.Outlined.BlurOn,
                        checked = prefs.motionBlurEnabled && blurSupported,
                        enabled = blurSupported,
                        onCheckedChange = { viewModel.setMotionBlurEnabled(it) }
                    )
                }
            }

            // 3. Theme (2x2 preview card grid)
            item(key = "appearance_theme") {
                val activePreset = remember(prefs.paletteId, prefs.customPalettes) {
                    findBitPresetTheme(prefs.paletteId, prefs.customPalettes)
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppleSectionHeader("Theme")
                    AppleSettingsCard(
                        modifier = Modifier.settingsHighlightPulse("appearance_theme", highlightedSettingId)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            val rows = listOf(
                                listOf(ColorMode.SYSTEM to "System", ColorMode.LIGHT to "Light"),
                                listOf(ColorMode.DARK to "Dark", ColorMode.AMOLED to "AMOLED")
                            )
                            rows.forEach { pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    pair.forEach { (mode, label) ->
                                        val selected = prefs.colorMode == mode
                                        val previewScheme = resolveThemeCardScheme(
                                            mode = mode,
                                            wallpaperColors = prefs.wallpaperColorsEnabled,
                                            preset = activePreset
                                        )
                                        ThemePreviewCard(
                                            label = label,
                                            isSelected = selected,
                                            previewScheme = previewScheme,
                                            reduceMotion = reduceMotion,
                                            onClick = {
                                                haptics.selection()
                                                viewModel.setColorMode(mode)
                                            },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 4. Wallpaper colors
            item(key = "appearance_wallpaper_colors") {
                val dynamicSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                AppleSettingsCard(
                    modifier = Modifier.settingsHighlightPulse("appearance_wallpaper_colors", highlightedSettingId)
                ) {
                    AppleSettingsSwitchRow(
                        title = "Wallpaper colors",
                        description = if (dynamicSupported) {
                            "Follow your phone's Material You colors."
                        } else {
                            "Needs Android 12 or newer; palette colors stay active."
                        },
                        icon = Icons.Outlined.Wallpaper,
                        checked = prefs.wallpaperColorsEnabled && dynamicSupported,
                        enabled = dynamicSupported,
                        onCheckedChange = { viewModel.setDynamicColorEnabled(it) }
                    )
                }
            }

            // 5. Color palette (3-column 4-quadrant swatch discs + Your palettes)
            item(key = "appearance_color_palette") {
                val paletteDimmed = prefs.wallpaperColorsEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                val customPresets = remember(prefs.customPalettes) {
                    prefs.customPalettes.map { it.toPresetTheme() }
                }
                val allPalettes = remember(customPresets) { BitPresetThemes + customPresets }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppleSectionHeader("Color palette")
                    AppleSettingsCard(
                        modifier = Modifier.settingsHighlightPulse("appearance_color_palette", highlightedSettingId)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .alpha(if (paletteDimmed) 0.5f else 1f),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                allPalettes.chunked(3).forEach { rowItems ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        rowItems.forEach { preset ->
                                            val isSelected = !paletteDimmed &&
                                                findBitPresetTheme(prefs.paletteId, prefs.customPalettes).id == preset.id
                                            val matchingCustom = if (preset.isCustom) {
                                                prefs.customPalettes.firstOrNull { it.id == preset.id }
                                            } else null
                                            PaletteSwatchCell(
                                                preset = preset,
                                                isDark = isDark,
                                                isSelected = isSelected,
                                                enabled = !paletteDimmed,
                                                reduceMotion = reduceMotion,
                                                onClick = {
                                                    haptics.selection()
                                                    viewModel.setThemePresetId(preset.id)
                                                },
                                                onEditCustom = matchingCustom?.let { cp ->
                                                    {
                                                        editingPalette = cp
                                                        showPaletteSheet = true
                                                    }
                                                },
                                                onRenameCustom = matchingCustom?.let { cp ->
                                                    { renamingPalette = cp }
                                                },
                                                onDeleteCustom = matchingCustom?.let { cp ->
                                                    { viewModel.deleteCustomPalette(cp.id) }
                                                },
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        repeat(3 - rowItems.size) {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                            if (paletteDimmed) {
                                Text(
                                    text = "Turn off wallpaper colors to pick a palette.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // 6. Your palettes
            item(key = "appearance_your_palettes") {
                val atMax = prefs.customPalettes.size >= CustomPalette.MAX_CUSTOM_PALETTES
                AppleSettingsCard(
                    modifier = Modifier.settingsHighlightPulse("appearance_your_palettes", highlightedSettingId)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Your palettes",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                    color = scheme.onSurface
                                )
                                Text(
                                    text = "Choose your colors. Material creates readable light and dark shades.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            FilledTonalButton(
                                onClick = {
                                    haptics.selection()
                                    editingPalette = null
                                    showPaletteSheet = true
                                },
                                enabled = !atMax,
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Create palette")
                            }
                        }
                        if (atMax) {
                            Text(
                                text = "Maximum ${CustomPalette.MAX_CUSTOM_PALETTES} custom palettes reached. Long-press one above to edit or delete.",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // 7. Progress bar style
            item(key = "appearance_progress_style") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppleSectionHeader("Progress bar style")
                    AppleSettingsCard(
                        modifier = Modifier.settingsHighlightPulse("appearance_progress_style", highlightedSettingId)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "Choose how progress bars look. Applies immediately.",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                ProgressStylePreviewCard(
                                    title = "Flat",
                                    selected = prefs.progressStyle == ProgressBarStyle.FLAT,
                                    isSquiggly = false,
                                    reduceMotion = reduceMotion,
                                    onClick = {
                                        haptics.selection()
                                        viewModel.setProgressBarStyle(ProgressBarStyle.FLAT)
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                ProgressStylePreviewCard(
                                    title = "Squiggly",
                                    selected = prefs.progressStyle == ProgressBarStyle.SQUIGGLY,
                                    isSquiggly = true,
                                    reduceMotion = reduceMotion,
                                    onClick = {
                                        haptics.selection()
                                        viewModel.setProgressBarStyle(ProgressBarStyle.SQUIGGLY)
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            // 8. Chat layout (with Reset, live preview card, segmented presets, 2 discrete sliders)
            item(key = "appearance_chat_layout") {
                val activePreset = liveChatLayout.preset
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppleSectionHeader("Chat layout")
                    AppleSettingsCard(
                        modifier = Modifier.settingsHighlightPulse("appearance_chat_layout", highlightedSettingId)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Chat layout",
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                        color = scheme.onSurface
                                    )
                                    Text(
                                        text = "Tune spacing and text in conversations. The preview updates as you adjust.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = scheme.onSurfaceVariant
                                    )
                                }
                                TextButton(
                                    onClick = {
                                        haptics.selection()
                                        val def = ChatLayoutPrefs()
                                        draftLineSpacing = def.lineSpacingMultiplier
                                        draftSideMarginDp = def.sideMarginDp
                                        viewModel.resetChatLayout()
                                    }
                                ) {
                                    Text("Reset")
                                }
                            }

                            // Live preview card (surfaceContainerLowest, extraLarge 24dp)
                            ChatLayoutLivePreviewCard(layout = liveChatLayout)

                            // Segmented preset control
                            val presetOptions = listOf(
                                ChatSpacingPreset.COMPACT,
                                ChatSpacingPreset.DEFAULT,
                                ChatSpacingPreset.COMFORTABLE
                            )
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                presetOptions.forEachIndexed { idx, preset ->
                                    SegmentedButton(
                                        selected = activePreset == preset,
                                        onClick = {
                                            haptics.selection()
                                            draftLineSpacing = preset.lineSpacingMultiplier
                                            draftSideMarginDp = preset.sideMarginDp
                                            viewModel.setChatSpacingPreset(preset)
                                        },
                                        shape = SegmentedButtonDefaults.itemShape(
                                            index = idx,
                                            count = presetOptions.size
                                        )
                                    ) {
                                        Text(preset.title, maxLines = 1)
                                    }
                                }
                            }

                            AppleDiscreteSliderRow(
                                title = "Line spacing",
                                value = draftLineSpacing,
                                valueRange = ChatLayoutPrefs.MIN_LINE_SPACING..ChatLayoutPrefs.MAX_LINE_SPACING,
                                stepSize = 0.1f,
                                valueLabel = String.format(java.util.Locale.US, "%.1fx", draftLineSpacing),
                                spokenUnit = "${String.format(java.util.Locale.US, "%.1f", draftLineSpacing)} times",
                                onValueChange = { v ->
                                    val snapped = ((v * 10f).roundToInt() / 10f)
                                        .coerceIn(ChatLayoutPrefs.MIN_LINE_SPACING, ChatLayoutPrefs.MAX_LINE_SPACING)
                                    draftLineSpacing = snapped
                                    viewModel.setChatLayout(snapped, draftSideMarginDp)
                                },
                                formatNumericInput = { String.format(java.util.Locale.US, "%.1f", it) }
                            )

                            AppleDiscreteSliderRow(
                                title = "Side margins",
                                value = draftSideMarginDp.toFloat(),
                                valueRange = ChatLayoutPrefs.MIN_SIDE_MARGIN_DP.toFloat()..ChatLayoutPrefs.MAX_SIDE_MARGIN_DP.toFloat(),
                                stepSize = 2f,
                                valueLabel = "${draftSideMarginDp} dp",
                                spokenUnit = "$draftSideMarginDp dp",
                                onValueChange = { v ->
                                    val snapped = (v / 2f).roundToInt() * 2
                                    val bounded = snapped.coerceIn(
                                        ChatLayoutPrefs.MIN_SIDE_MARGIN_DP,
                                        ChatLayoutPrefs.MAX_SIDE_MARGIN_DP
                                    )
                                    draftSideMarginDp = bounded
                                    viewModel.setChatLayout(draftLineSpacing, bounded)
                                },
                                formatNumericInput = { "${it.roundToInt()}" },
                                parseNumericInput = { it.trim().toIntOrNull()?.toFloat() }
                            )
                        }
                    }
                }
            }

            // 9. BIT Canvas (custom backdrop image in app-private storage)
            item(key = "appearance_canvas") {
                val hasCanvas = !prefs.canvasPath.isNullOrBlank() && File(prefs.canvasPath!!).exists()
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppleSectionHeader("Canvas")
                    AppleSettingsCard(
                        modifier = Modifier.settingsHighlightPulse("appearance_canvas", highlightedSettingId)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                AppleSettingsIconTile(icon = Icons.Outlined.Image)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "BIT Canvas",
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                        color = scheme.onSurface
                                    )
                                    Text(
                                        text = "Your own backdrop for Chat and Code. Add a photo or artwork to make this space yours.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = scheme.onSurfaceVariant
                                    )
                                }
                            }

                            if (hasCanvas) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(100.dp)
                                        .clip(AppleSettingsInnerShape)
                                ) {
                                    AsyncImage(
                                        model = File(prefs.canvasPath!!),
                                        contentDescription = "Canvas backdrop preview",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(scheme.surface.copy(alpha = prefs.canvasDim))
                                    )
                                }

                                AppleDiscreteSliderRow(
                                    title = "Dim",
                                    value = prefs.canvasDim,
                                    valueRange = 0f..0.80f,
                                    stepSize = 0.05f,
                                    valueLabel = "${(prefs.canvasDim * 100).roundToInt()}%",
                                    spokenUnit = "${(prefs.canvasDim * 100).roundToInt()} percent",
                                    onValueChange = { viewModel.setCanvasDim(it) },
                                    formatNumericInput = { "${(it * 100).roundToInt()}" },
                                    parseNumericInput = { s -> s.trim().toFloatOrNull()?.div(100f) }
                                )

                                AppleDiscreteSliderRow(
                                    title = "Blur",
                                    value = prefs.canvasBlurDp,
                                    valueRange = 0f..24f,
                                    stepSize = 2f,
                                    valueLabel = "${prefs.canvasBlurDp.roundToInt()} dp",
                                    spokenUnit = "${prefs.canvasBlurDp.roundToInt()} dp",
                                    onValueChange = { viewModel.setCanvasBlurDp(it) },
                                    formatNumericInput = { "${it.roundToInt()}" }
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                FilledTonalButton(
                                    onClick = {
                                        haptics.selection()
                                        canvasPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text(if (hasCanvas) "Change image" else "Add image")
                                }
                                if (hasCanvas) {
                                    OutlinedButton(
                                        onClick = {
                                            haptics.selection()
                                            viewModel.removeCanvasImage()
                                        },
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    ) {
                                        Text("Remove")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 10. Interface style & Motion (includes direct Liquid glass switch)
            item(key = "appearance_glass_mode") {
                val liquidGlassOn = prefs.designStyle == com.bit.ui.theme.DesignStyle.LIQUID_GLASS
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppleSectionHeader("Interface style")
                    com.bit.ui.components.InterfaceStylePreviewCard()
                    AppleSettingsCard(
                        modifier = Modifier.settingsHighlightPulse("appearance_glass_mode", highlightedSettingId)
                    ) {
                        AppleSettingsSwitchRow(
                            title = "Liquid glass",
                            description = "Translucent blur, rim light, and pill switches. Turn off for crisp Material surfaces.",
                            icon = Icons.Outlined.BlurOn,
                            checked = liquidGlassOn,
                            onCheckedChange = { enabled ->
                                haptics.selection()
                                if (enabled) {
                                    val targetMode = if (prefs.motionLevel == com.bit.ui.theme.MotionLevel.REDUCED) {
                                        GlassEffectMode.REDUCED
                                    } else {
                                        GlassEffectMode.ON
                                    }
                                    viewModel.setGlassEffectMode(targetMode)
                                } else {
                                    viewModel.setGlassEffectMode(GlassEffectMode.OFF)
                                }
                            }
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 52.dp, end = 16.dp),
                            color = scheme.outlineVariant.copy(alpha = 0.55f)
                        )
                        com.bit.ui.components.BitSingleSelectList(
                            items = com.bit.ui.theme.DesignStyle.entries,
                            selected = prefs.designStyle,
                            onSelect = { viewModel.setDesignStyle(it) },
                            titleProvider = { it.title },
                            subtitleProvider = { it.description }
                        )
                    }

                    AppleSectionHeader("Motion")
                    AppleSettingsCard {
                        com.bit.ui.components.BitSingleSelectList(
                            items = com.bit.ui.theme.MotionLevel.entries,
                            selected = prefs.motionLevel,
                            onSelect = { viewModel.setMotionLevel(it) },
                            titleProvider = { it.title },
                            subtitleProvider = { it.description }
                        )
                    }
                }
            }

            // 11. Typography (preserved BIT built-in + custom font importer; NO Live Typography Preview box)
            item(key = "appearance_typography") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppleSectionHeader("App Typography")
                    AppleSettingsCard(
                        modifier = Modifier.settingsHighlightPulse("appearance_typography", highlightedSettingId)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val fontOptions = listOf(
                                BuiltinFont.MANROPE,
                                BuiltinFont.GOOGLE_SANS,
                                BuiltinFont.SYSTEM,
                                BuiltinFont.MAPLE_MONO,
                                BuiltinFont.GOOGLE_SANS_CODE
                            )
                            fontOptions.forEach { font ->
                                val selected = prefs.fontFamily == font
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .clip(AppleSettingsInnerShape)
                                        .clickable {
                                            haptics.selection()
                                            viewModel.setFontFamily(font)
                                        },
                                    shape = AppleSettingsInnerShape,
                                    color = if (selected) scheme.primaryContainer else scheme.surfaceContainerHigh
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = font.displayName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (selected) scheme.onPrimaryContainer else scheme.onSurface
                                        )
                                        if (selected) {
                                            Icon(
                                                imageVector = Icons.Rounded.Check,
                                                contentDescription = "Selected",
                                                tint = scheme.onPrimaryContainer,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            FilledTonalButton(
                                onClick = { fontPickerLauncher.launch("*/*") },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                            ) {
                                Icon(Icons.Rounded.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Import Custom Font (.ttf / .otf)")
                            }

                            if (customFonts.isNotEmpty()) {
                                Text(
                                    text = "Imported Fonts",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = scheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                                customFonts.forEach { item ->
                                    val selected = prefs.fontFamily == BuiltinFont.CUSTOM && prefs.customFontPath == item.path
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(AppleSettingsInnerShape)
                                            .clickable {
                                                viewModel.setCustomFontPath(item.path)
                                                viewModel.setFontFamily(BuiltinFont.CUSTOM)
                                            },
                                        shape = AppleSettingsInnerShape,
                                        color = if (selected) scheme.primaryContainer else scheme.surfaceContainerHigh
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = item.name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = if (selected) scheme.onPrimaryContainer else scheme.onSurface,
                                                modifier = Modifier.weight(1f)
                                            )
                                            if (selected) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Check,
                                                    contentDescription = "Selected",
                                                    tint = scheme.onPrimaryContainer,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                            IconButton(onClick = { viewModel.deleteCustomFont(item.path) }) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Delete,
                                                    contentDescription = "Delete custom font ${item.name}",
                                                    tint = scheme.error
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 12. Font Scale
            item(key = "appearance_font_scale") {
                AppleSettingsCard(
                    modifier = Modifier.settingsHighlightPulse("appearance_font_scale", highlightedSettingId)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        AppleDiscreteSliderRow(
                            title = "Font Scale",
                            value = prefs.fontScale,
                            valueRange = 0.85f..2.00f,
                            stepSize = 0.05f,
                            valueLabel = String.format(java.util.Locale.US, "%.2fx", prefs.fontScale),
                            spokenUnit = "${String.format(java.util.Locale.US, "%.2f", prefs.fontScale)} times",
                            onValueChange = { viewModel.setFontScale(it) }
                        )
                    }
                }
            }

            // 13. Web sources (Show site icons — ON by default)
            item(key = "appearance_show_site_icons") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    AppleSectionHeader("Web sources")
                    AppleSettingsCard(
                        modifier = Modifier.settingsHighlightPulse("appearance_show_site_icons", highlightedSettingId)
                    ) {
                        AppleSettingsSwitchRow(
                            title = "Show site icons",
                            description = "On by default. Fetches website favicons when displaying web search sources.",
                            icon = Icons.Outlined.TravelExplore,
                            checked = showSiteIcons,
                            onCheckedChange = viewModel::setShowSiteIcons
                        )
                    }
                }
            }

            // 14. Reset all appearance
            item(key = "appearance_reset") {
                AppleSettingsCard(
                    modifier = Modifier.settingsHighlightPulse("appearance_reset", highlightedSettingId)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 56.dp)
                            .clickable {
                                haptics.selection()
                                val snapshot = viewModel.resetAllAppearance()
                                scope.launch {
                                    val result = snackbarHostState.showSnackbar(
                                        message = "Appearance reset to defaults",
                                        actionLabel = "Undo",
                                        duration = SnackbarDuration.Short
                                    )
                                    if (result == SnackbarResult.ActionPerformed) {
                                        viewModel.restoreAppearance(snapshot)
                                    }
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.RestartAlt,
                            contentDescription = null,
                            tint = scheme.error
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Reset all appearance",
                                style = MaterialTheme.typography.bodyLarge,
                                color = scheme.error,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Restore default theme, Coral palette, chat layout, and glass settings",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun resolveThemeCardScheme(
    mode: ColorMode,
    wallpaperColors: Boolean,
    preset: PresetTheme
): ColorScheme {
    val context = LocalContext.current
    val systemDark = LocalDarkMode.current
    val isAmoled = mode == ColorMode.AMOLED
    val dark = when (mode) {
        ColorMode.SYSTEM -> systemDark
        ColorMode.LIGHT -> false
        ColorMode.DARK, ColorMode.AMOLED -> true
    }
    return when {
        wallpaperColors && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val base = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            if (isAmoled) MaterialPaletteGenerator.toAmoledColorScheme(base) else base
        }
        isAmoled -> preset.amoledScheme
        dark -> preset.darkScheme
        else -> preset.lightScheme
    }
}

@Composable
private fun ThemePreviewCard(
    label: String,
    isSelected: Boolean,
    previewScheme: ColorScheme,
    reduceMotion: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val borderWidth by animateDpAsState(
        targetValue = if (isSelected) 2.dp else 1.dp,
        animationSpec = if (reduceMotion) tween(100) else spring(dampingRatio = 0.8f, stiffness = 500f),
        label = "themeBorder"
    )
    val badgeScale by animateFloatAsState(
        targetValue = if (isSelected) 1f else 0.6f,
        animationSpec = if (reduceMotion) tween(100) else spring(dampingRatio = 0.8f, stiffness = 520f),
        label = "themeCheckScale"
    )

    val a11yLabel = if (isSelected) "$label theme, selected" else "$label theme"

    Surface(
        modifier = modifier
            .clip(AppleSettingsInnerShape)
            .clickable(onClick = onClick)
            .semantics {
                contentDescription = a11yLabel
                role = Role.RadioButton
            },
        shape = AppleSettingsInnerShape,
        color = previewScheme.surface,
        border = BorderStroke(
            width = borderWidth,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Box(modifier = Modifier.padding(10.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Miniature chat canvas
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(previewScheme.background)
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.End)
                            .width(48.dp)
                            .height(14.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(previewScheme.primaryContainer)
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.86f)
                            .height(8.dp)
                            .clip(CircleShape)
                            .background(previewScheme.onSurface.copy(alpha = 0.72f))
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.58f)
                            .height(8.dp)
                            .clip(CircleShape)
                            .background(previewScheme.onSurfaceVariant.copy(alpha = 0.55f))
                    )
                }

                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = previewScheme.onSurface,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                )
            }

            if (isSelected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .scale(badgeScale)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PaletteSwatchCell(
    preset: PresetTheme,
    isDark: Boolean,
    isSelected: Boolean,
    enabled: Boolean,
    reduceMotion: Boolean,
    onClick: () -> Unit,
    onEditCustom: (() -> Unit)?,
    onRenameCustom: (() -> Unit)?,
    onDeleteCustom: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    var showMenu by remember { mutableStateOf(false) }
    val discScale by animateFloatAsState(
        targetValue = if (isSelected) 1f else 0.92f,
        animationSpec = if (reduceMotion) tween(100) else spring(dampingRatio = 0.78f, stiffness = 460f),
        label = "swatchScale"
    )
    val ringWidth by animateDpAsState(
        targetValue = if (isSelected) 2.5.dp else 0.dp,
        animationSpec = if (reduceMotion) tween(100) else spring(dampingRatio = 0.8f, stiffness = 480f),
        label = "swatchRing"
    )

    val quadrants = if (isDark) preset.darkQuadrants else preset.lightQuadrants
    val scheme = MaterialTheme.colorScheme

    Column(
        modifier = modifier
            .clip(AppleSettingsInnerShape)
            .combinedClickable(
                enabled = enabled,
                onClick = onClick,
                onLongClick = { if (preset.isCustom) showMenu = true }
            )
            .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .scale(discScale)
                    .size(56.dp)
                    .then(
                        if (ringWidth > 0.dp) Modifier.border(ringWidth, scheme.primary, CircleShape)
                        else Modifier.border(1.dp, scheme.outlineVariant.copy(alpha = 0.5f), CircleShape)
                    )
                    .padding(if (isSelected) 4.dp else 1.dp)
                    .clip(CircleShape)
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val halfW = size.width / 2f
                    val halfH = size.height / 2f
                    val tl = quadrants.getOrElse(0) { preset.primaryColor }
                    val tr = quadrants.getOrElse(1) { preset.primaryColor }
                    val bl = quadrants.getOrElse(2) { preset.primaryColor }
                    val br = quadrants.getOrElse(3) { preset.primaryColor }
                    drawRect(tl, Offset(0f, 0f), Size(halfW, halfH))
                    drawRect(tr, Offset(halfW, 0f), Size(halfW, halfH))
                    drawRect(bl, Offset(0f, halfH), Size(halfW, halfH))
                    drawRect(br, Offset(halfW, halfH), Size(halfW, halfH))
                }
            }
            if (isSelected) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(scheme.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "Selected",
                        tint = scheme.onPrimary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
            if (preset.isCustom) {
                DropdownMenu(
                    expanded = showMenu,
                    onDismissRequest = { showMenu = false }
                ) {
                    onRenameCustom?.let { fn ->
                        DropdownMenuItem(
                            text = { Text("Rename") },
                            leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                            onClick = { showMenu = false; fn() }
                        )
                    }
                    onEditCustom?.let { fn ->
                        DropdownMenuItem(
                            text = { Text("Edit colors") },
                            leadingIcon = { Icon(Icons.Outlined.Palette, null) },
                            onClick = { showMenu = false; fn() }
                        )
                    }
                    onDeleteCustom?.let { fn ->
                        DropdownMenuItem(
                            text = { Text("Delete", color = scheme.error) },
                            leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = scheme.error) },
                            onClick = { showMenu = false; fn() }
                        )
                    }
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = preset.name,
                style = MaterialTheme.typography.labelMedium,
                color = if (isSelected) scheme.primary else scheme.onSurface,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
            if (preset.isCustom && enabled) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "Palette options for ${preset.name}",
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(14.dp)
                        .clickable { showMenu = true }
                )
            }
        }
    }
}

@Composable
private fun ProgressStylePreviewCard(
    title: String,
    selected: Boolean,
    isSquiggly: Boolean,
    reduceMotion: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier
            .clip(AppleSettingsInnerShape)
            .clickable(onClick = onClick)
            .semantics {
                contentDescription = if (selected) "$title progress bar, selected" else "$title progress bar"
                role = Role.RadioButton
            },
        shape = AppleSettingsInnerShape,
        color = scheme.surfaceContainerHigh,
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) scheme.primary else scheme.outlineVariant.copy(alpha = 0.6f)
        )
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = scheme.onSurface,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                )
                RadioButton(selected = selected, onClick = null)
            }
            if (isSquiggly) {
                M3WavyLinearProgressIndicator(
                    progress = 0.72f,
                    isIndeterminate = !reduceMotion,
                    waveLength = 20.dp,
                    waveAmplitude = 3.dp,
                    animateWave = !reduceMotion,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(14.dp)
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape)
                )
            }
        }
    }
}

@Composable
private fun ChatLayoutLivePreviewCard(layout: ChatLayoutPrefs) {
    val scheme = MaterialTheme.colorScheme
    val bodyStyle = MaterialTheme.typography.bodyLarge
    val computedLineHeight = (bodyStyle.fontSize.value * layout.lineSpacingMultiplier).sp
    val marginDp = layout.sideMarginDp.dp

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = scheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.4f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = marginDp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                modifier = Modifier.align(Alignment.End),
                shape = RoundedCornerShape(16.dp),
                color = scheme.surfaceContainerHigh
            ) {
                Text(
                    text = "Summarize the key changes",
                    style = bodyStyle.copy(lineHeight = computedLineHeight),
                    color = scheme.onSurface,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
            Text(
                text = "Added dynamic tonal palettes, AMOLED dark mode, and adjustable conversation spacing with live preview updates.",
                style = bodyStyle.copy(lineHeight = computedLineHeight),
                color = scheme.onSurface
            )
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = CircleShape,
                color = scheme.surfaceContainerHigh
            ) {
                Text(
                    text = "Plan, ask, build...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }
    }
}
