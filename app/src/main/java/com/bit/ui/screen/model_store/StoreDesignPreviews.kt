package com.bit.ui.screen.model_store

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.bit.api.free.RateLimitInfo
import com.bit.models.data.HuggingFaceModel
import com.bit.models.data.ModelType
import com.bit.ui.components.DesignTokens
import com.bit.ui.components.DockSymbols
import com.bit.ui.components.GetButton
import com.bit.ui.components.GetButtonState
import com.bit.ui.components.LargePageTitle
import com.bit.ui.components.LensNavBar
import com.bit.ui.components.ListRow
import com.bit.ui.components.MemoryGauge
import com.bit.ui.components.ModelAvatarTile
import com.bit.ui.components.NavItem
import com.bit.ui.theme.AppearancePrefs
import com.bit.ui.theme.BitTheme
import com.bit.ui.theme.ColorMode
import com.bit.ui.theme.GlassEffectMode
import com.bit.ui.theme.findBitPresetTheme

@Composable
private fun PreviewShowcaseContent() {
    val sampleModel = HuggingFaceModel(
        id = "qwen/qwen2.5-3b-instruct",
        name = "Qwen 2.5 3B Instruct",
        description = "Fast on-device coding and reasoning model",
        fileUri = "",
        approximateSize = "1.9 GB",
        modelType = ModelType.GGUF,
        isZip = false,
        tags = listOf("Tool calling", "GGUF"),
        minRamGb = 4
    )
    val navItems = listOf(
        NavItem("models", "Store", DockSymbols.StorefrontOutlined, DockSymbols.StorefrontFilled, badge = 1),
        NavItem("installed", "Installed", DockSymbols.CheckCircleOutlined, DockSymbols.CheckCircleFilled),
        NavItem("providers", "Providers", DockSymbols.CloudOutlined, DockSymbols.CloudFilled),
        NavItem("advanced", "Advanced", DockSymbols.TuneOutlined, DockSymbols.TuneFilled)
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .padding(DesignTokens.Space16),
        verticalArrangement = Arrangement.spacedBy(DesignTokens.Space16)
    ) {
        LargePageTitle(title = "Model Store", collapseProgress = 0f)

        Surface(
            shape = DesignTokens.ShapeGroup,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                ListRow(
                    title = sampleModel.name,
                    subtitle = "Qwen · 1.9 GB",
                    leading = {
                        ModelAvatarTile(
                            name = sampleModel.name,
                            id = sampleModel.id,
                            modelType = sampleModel.modelType
                        )
                    },
                    trailing = {
                        GetButton(
                            state = GetButtonState.Available,
                            modelName = sampleModel.name,
                            onGet = {},
                            onCancel = {}
                        )
                    },
                    showDivider = true
                )
                ListRow(
                    title = "DeepSeek R1 Distill 1.5B",
                    subtitle = "DeepSeek · 1.1 GB",
                    leading = {
                        ModelAvatarTile(
                            name = "DeepSeek R1 Distill 1.5B",
                            id = "deepseek-r1",
                            modelType = ModelType.GGUF,
                            isActive = true
                        )
                    },
                    trailing = {
                        GetButton(
                            state = GetButtonState.Downloading(0.64f),
                            modelName = "DeepSeek R1",
                            onGet = {},
                            onCancel = {}
                        )
                    },
                    showDivider = true
                )
                ListRow(
                    title = "Cactus Whistle",
                    subtitle = "Cactus · 16.9 MB",
                    leading = {
                        ModelAvatarTile(
                            name = "Cactus Whistle",
                            id = "cactus-whistle",
                            modelType = ModelType.STT
                        )
                    },
                    trailing = {
                        GetButton(
                            state = GetButtonState.Installed,
                            modelName = "Cactus Whistle",
                            onGet = {},
                            onCancel = {}
                        )
                    },
                    showDivider = false
                )
            }
        }

        Surface(
            shape = DesignTokens.ShapeCard,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(DesignTokens.Space16),
                verticalArrangement = Arrangement.spacedBy(DesignTokens.Space12)
            ) {
                MemoryGauge(usedRatio = 0.62f)
                UsageMeter(
                    rateLimit = RateLimitInfo(
                        usedRequests = 165,
                        maxRequests = 200,
                        resetMinutes = 14,
                        isHeaderBased = true,
                        isRateLimited = false
                    )
                )
            }
        }

        Box(modifier = Modifier.fillMaxWidth()) {
            LensNavBar(
                items = navItems,
                selectedIndex = 0,
                onSelect = {},
                backdrop = null
            )
        }
    }
}

@Preview(name = "Light Glass ON", showBackground = true, widthDp = 390)
@Composable
private fun PreviewLightGlassOn() {
    BitTheme(
        darkTheme = false,
        dynamicColor = false,
        appearanceOverride = AppearancePrefs(
            colorMode = ColorMode.LIGHT,
            glassMode = GlassEffectMode.ON
        )
    ) {
        PreviewShowcaseContent()
    }
}

@Preview(name = "Dark Glass REDUCED", showBackground = true, widthDp = 390, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewDarkReduced() {
    BitTheme(
        darkTheme = true,
        dynamicColor = false,
        appearanceOverride = AppearancePrefs(
            colorMode = ColorMode.DARK,
            glassMode = GlassEffectMode.REDUCED
        )
    ) {
        PreviewShowcaseContent()
    }
}

@Preview(name = "AMOLED Glass OFF", showBackground = true, widthDp = 390)
@Composable
private fun PreviewAmoledOff() {
    BitTheme(
        darkTheme = true,
        amoled = true,
        dynamicColor = false,
        appearanceOverride = AppearancePrefs(
            colorMode = ColorMode.AMOLED,
            glassMode = GlassEffectMode.OFF
        )
    ) {
        PreviewShowcaseContent()
    }
}

@Preview(name = "Custom Palette Coral", showBackground = true, widthDp = 390)
@Composable
private fun PreviewCoralPalette() {
    val preset = findBitPresetTheme("bit_default")
    BitTheme(
        darkTheme = false,
        dynamicColor = false,
        colorSchemeOverride = preset.lightScheme
    ) {
        PreviewShowcaseContent()
    }
}

@Preview(name = "Custom Palette Teal", showBackground = true, widthDp = 390)
@Composable
private fun PreviewTealPalette() {
    val preset = findBitPresetTheme("teal")
    BitTheme(
        darkTheme = true,
        dynamicColor = false,
        colorSchemeOverride = preset.darkScheme
    ) {
        PreviewShowcaseContent()
    }
}

@Preview(name = "Accessibility 200% Font", showBackground = true, widthDp = 390, fontScale = 2.0f)
@Composable
private fun PreviewFontScale200() {
    BitTheme(
        darkTheme = false,
        dynamicColor = false,
        fontScaleOverride = 2.0f
    ) {
        PreviewShowcaseContent()
    }
}

@Preview(name = "Tablet 840dp Dock Clamp", showBackground = true, widthDp = 840)
@Composable
private fun PreviewTabletExpanded() {
    BitTheme(
        darkTheme = false,
        dynamicColor = false
    ) {
        PreviewShowcaseContent()
    }
}
