package com.bit.ui.screen.model_store

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bit.models.data.ModelType
import com.bit.ui.components.ContextualSheet
import com.bit.ui.components.DesignTokens
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.LocalBitHaptics
import com.bit.utils.SizeCategory
import com.bit.viewmodel.ModelStoreViewModel
import com.bit.viewmodel.SortOption

enum class StoreCategoryChip(val label: String) {
    ALL("All"),
    LLM("LLM"),
    IMAGE("Image"),
    SPEECH("Speech")
}

@Composable
internal fun StoreChip(
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalBitHaptics.current
    FilterChip(
        selected = selected,
        onClick = {
            haptics.selection()
            onClick()
        },
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                ),
                maxLines = 1
            )
        },
        shape = DesignTokens.CapsuleShape,
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = scheme.outlineVariant.copy(alpha = 0.5f),
            selectedBorderColor = scheme.primary.copy(alpha = 0.35f),
            borderWidth = 1.dp,
            selectedBorderWidth = 1.dp
        ),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = scheme.surfaceContainerHigh.copy(alpha = 0.72f),
            labelColor = scheme.onSurfaceVariant,
            selectedContainerColor = scheme.secondaryContainer,
            selectedLabelColor = scheme.onSecondaryContainer
        ),
        modifier = modifier
    )
}

/**
 * Single horizontal type filter strip (`All`, `LLM`, `Image`, `Speech`) + trailing `Filters` circle button.
 */
@Composable
fun StoreFilterStrip(
    selectedChip: StoreCategoryChip,
    onSelectChip: (StoreCategoryChip) -> Unit,
    activeAdvancedFilterCount: Int,
    onOpenFiltersSheet: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalBitHaptics.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = DesignTokens.Space4),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(DesignTokens.Space8),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StoreCategoryChip.entries.forEach { chip ->
                StoreChip(
                    selected = selectedChip == chip,
                    label = chip.label,
                    onClick = { onSelectChip(chip) }
                )
            }
        }

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .padding(start = DesignTokens.Space4)
                .size(DesignTokens.MinTouchTarget)
                .semantics {
                    role = Role.Button
                    contentDescription = "Filters"
                }
        ) {
            Surface(
                shape = CircleShape,
                color = if (activeAdvancedFilterCount > 0) scheme.secondaryContainer else scheme.surfaceContainerHigh,
                modifier = Modifier
                    .size(DesignTokens.ChromeButtonSize)
                    .clip(CircleShape)
                    .clickable {
                        haptics.selection()
                        onOpenFiltersSheet()
                    }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = TnIcons.Filter,
                        contentDescription = null,
                        tint = if (activeAdvancedFilterCount > 0) scheme.primary else scheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            if (activeAdvancedFilterCount > 0) {
                Surface(
                    shape = CircleShape,
                    color = scheme.primary,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 3.dp, end = 3.dp)
                        .size(16.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = if (activeAdvancedFilterCount > 9) "9+" else activeAdvancedFilterCount.toString(),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = scheme.onPrimary
                        )
                    }
                }
            }
        }
    }
}

/**
 * Bottom sheet hosting Size, Sort, exact Type overrides (Vision, STT, Embedding), and NSFW toggles.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StoreFiltersSheet(
    viewModel: ModelStoreViewModel,
    selectedCategoryChip: StoreCategoryChip,
    onSelectCategoryChip: (StoreCategoryChip) -> Unit,
    onDismiss: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalBitHaptics.current
    val selectedModelType by viewModel.selectedModelType.collectAsStateWithLifecycle()
    val selectedSizeCategory by viewModel.selectedSizeCategory.collectAsStateWithLifecycle()
    val sortBy by viewModel.sortBy.collectAsStateWithLifecycle()
    val showNsfw by viewModel.showNsfw.collectAsStateWithLifecycle()

    ContextualSheet(
        title = "Filters & Sort",
        onDismiss = onDismiss
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Model type",
                style = MaterialTheme.typography.labelLarge,
                color = scheme.onSurfaceVariant
            )
            TextButton(
                onClick = {
                    haptics.selection()
                    onSelectCategoryChip(StoreCategoryChip.ALL)
                    viewModel.clearAllFilters()
                }
            ) {
                Text("Reset all")
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(DesignTokens.Space8),
            verticalArrangement = Arrangement.spacedBy(DesignTokens.Space6)
        ) {
            StoreChip(
                selected = selectedModelType == null && selectedCategoryChip == StoreCategoryChip.ALL,
                label = "All",
                onClick = {
                    onSelectCategoryChip(StoreCategoryChip.ALL)
                    viewModel.filterByModelType(null)
                }
            )
            StoreChip(
                selected = selectedModelType == ModelType.GGUF,
                label = "LLM (GGUF)",
                onClick = {
                    onSelectCategoryChip(StoreCategoryChip.LLM)
                    viewModel.filterByModelType(ModelType.GGUF)
                }
            )
            StoreChip(
                selected = selectedModelType == ModelType.VLM,
                label = "Vision",
                onClick = {
                    onSelectCategoryChip(StoreCategoryChip.ALL)
                    viewModel.filterByModelType(ModelType.VLM)
                }
            )
            StoreChip(
                selected = selectedModelType == ModelType.SD,
                label = "Image",
                onClick = {
                    onSelectCategoryChip(StoreCategoryChip.IMAGE)
                    viewModel.filterByModelType(ModelType.SD)
                }
            )
            StoreChip(
                selected = selectedModelType == ModelType.TTS,
                label = "Speech (TTS)",
                onClick = {
                    onSelectCategoryChip(StoreCategoryChip.SPEECH)
                    viewModel.filterByModelType(ModelType.TTS)
                }
            )
            StoreChip(
                selected = selectedModelType == ModelType.STT,
                label = "Speech (STT)",
                onClick = {
                    onSelectCategoryChip(StoreCategoryChip.SPEECH)
                    viewModel.filterByModelType(ModelType.STT)
                }
            )
            StoreChip(
                selected = selectedModelType == ModelType.EMBEDDING,
                label = "Embedding",
                onClick = {
                    onSelectCategoryChip(StoreCategoryChip.ALL)
                    viewModel.filterByModelType(ModelType.EMBEDDING)
                }
            )
        }

        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.45f))

        Text(
            text = "Size",
            style = MaterialTheme.typography.labelLarge,
            color = scheme.onSurfaceVariant
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(DesignTokens.Space8),
            verticalArrangement = Arrangement.spacedBy(DesignTokens.Space6)
        ) {
            StoreChip(
                selected = selectedSizeCategory == null,
                label = "All sizes",
                onClick = { viewModel.filterBySizeCategory(null) }
            )
            SizeCategory.entries.forEach { size ->
                StoreChip(
                    selected = selectedSizeCategory == size,
                    label = size.displayName,
                    onClick = {
                        viewModel.filterBySizeCategory(if (selectedSizeCategory == size) null else size)
                    }
                )
            }
        }

        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.45f))

        Text(
            text = "Sort by",
            style = MaterialTheme.typography.labelLarge,
            color = scheme.onSurfaceVariant
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(DesignTokens.Space8),
            verticalArrangement = Arrangement.spacedBy(DesignTokens.Space6)
        ) {
            listOf(
                SortOption.NAME to "Name",
                SortOption.SIZE to "Size",
                SortOption.RECENTLY_ADDED to "Recently Added"
            ).forEach { (option, title) ->
                StoreChip(
                    selected = sortBy == option,
                    label = title,
                    onClick = { viewModel.setSortOption(option) }
                )
            }
        }

        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.45f))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Include unrestricted models",
                    style = MaterialTheme.typography.bodyLarge,
                    color = scheme.onSurface
                )
                Text(
                    text = "Show models tagged unrestricted in catalog results",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            }
            Switch(
                checked = showNsfw,
                onCheckedChange = {
                    haptics.selection()
                    viewModel.setShowNsfw(it)
                }
            )
        }
        Spacer(Modifier.height(DesignTokens.Space4))
    }
}
