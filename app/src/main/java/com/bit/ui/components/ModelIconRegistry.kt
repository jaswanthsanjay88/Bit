package com.bit.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.bit.R
import com.bit.models.data.ModelType
import com.bit.models.enums.ProviderType
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.extendedColors
import kotlin.math.abs

/**
 * Bundled Material-style vector icons (outlined unselected / filled selected) for
 * navigation dock & chrome, plus deterministic model family monograms & type badges.
 * Zero runtime network fetches or external image URLs.
 */
object DockSymbols {
    // Storefront: outline / filled
    val StorefrontOutlined by lazy {
        vectorStroke(
            "M4 7l1.5 -3h13l1.5 3",
            "M4 7h16v3a2 2 0 0 1 -4 0a2 2 0 0 1 -4 0a2 2 0 0 1 -4 0a2 2 0 0 1 -4 0z",
            "M5 12v8h14v-8",
            "M10 20v-5h4v5"
        )
    }
    val StorefrontFilled by lazy {
        vectorFilled(
            "M4.6 3.5a1 1 0 0 1 .9 -.5h13a1 1 0 0 1 .9 .5l1.4 3.2c.1 .2 .2 .5 .2 .8v1.8a3.2 3.2 0 0 1 -5.2 2.5a3.2 3.2 0 0 1 -3.8 0a3.2 3.2 0 0 1 -3.8 0a3.2 3.2 0 0 1 -5.2 -2.5v-1.8c0 -.3 .1 -.6 .2 -.8l1.4 -3.2z",
            "M5 13.4c.5 .3 1.2 .5 1.8 .5c1.1 0 2.1 -.5 2.7 -1.3c1 .9 2.5 1.3 3.9 .5c.3 -.2 .6 -.4 .8 -.6c.6 .8 1.6 1.4 2.7 1.4c.6 0 1.3 -.2 1.8 -.5v6.6a1 1 0 0 1 -1 1h-12a1 1 0 0 1 -1 -1v-6.6zm5 2.6v4h4v-4h-4z"
        )
    }

    // CheckCircle / Downloaded: outline / filled
    val CheckCircleOutlined by lazy {
        vectorStroke(
            "M3 12a9 9 0 1 0 18 0a9 9 0 0 0 -18 0",
            "M8.5 12.5l2.5 2.5l5 -5"
        )
    }
    val CheckCircleFilled by lazy {
        vectorFilled(
            "M12 2a10 10 0 1 0 0 20a10 10 0 0 0 0 -20zm-1.1 13.7l-3.4 -3.4l1.4 -1.4l2 2l4.4 -4.4l1.4 1.4l-5.8 5.8z"
        )
    }

    // Cloud: outline / filled
    val CloudOutlined by lazy {
        vectorStroke(
            "M6.5 19h10.5a4 4 0 0 0 .8 -7.9a5.5 5.5 0 0 0 -10.6 -1.5a3.5 3.5 0 0 0 -.7 6.9"
        )
    }
    val CloudFilled by lazy {
        vectorFilled(
            "M6.5 20a4.5 4.5 0 0 1 -.6 -8.96a6.5 6.5 0 0 1 12.4 -1.2a5 5 0 0 1 -1.3 9.86h-10.5z"
        )
    }

    // Tune / Advanced: outline / filled
    val TuneOutlined by lazy {
        vectorStroke(
            "M4 7h6", "M14 7h6", "M12 5v4",
            "M4 12h10", "M18 12h2", "M16 10v4",
            "M4 17h4", "M12 17h8", "M10 15v4"
        )
    }
    val TuneFilled by lazy {
        vectorFilled(
            "M3 6h5v2h-5zM13 6h8v2h-8zM9 4h3v6h-3z",
            "M3 11h10v2h-10zM17 11h4v2h-4zM13.5 9h3v6h-3z",
            "M3 16h4v2h-4zM11 16h10v2h-10zM7.5 14h3v6h-3z"
        )
    }
}

enum class ModelFamily(val monogram: String, val displayLabel: String) {
    QWEN("Q", "Qwen"),
    LLAMA("L", "Llama"),
    GEMMA("G", "Gemma"),
    DEEPSEEK("D", "DeepSeek"),
    MISTRAL("M", "Mistral"),
    PHI("Φ", "Phi"),
    SMOLVLM("SV", "SmolVLM"),
    SMOLLM("S", "SmolLM"),
    LIQUID("Lq", "Liquid"),
    CACTUS("Cw", "Cactus"),
    WHISPER("W", "Whisper"),
    DIFFUSION("SD", "Diffusion"),
    EMBEDDING("E", "Embed"),
    KOKORO("K", "Kokoro"),
    PIPER("P", "Piper"),
    CLAUDE("A", "Anthropic"),
    OPENAI("O", "OpenAI"),
    GEMINI("Gm", "Gemini"),
    OPENROUTER("OR", "OpenRouter"),
    OLLAMA("Ol", "Ollama"),
    NVIDIA("Nv", "NVIDIA"),
    GENERIC("B", "Model")
}

private object ModelBrandVectors {
    val MetaInfinity by lazy {
        vectorStroke(
            "M6.5 8.5c-2.2 0 -3.5 1.8 -3.5 3.6c0 2 1.3 3.4 3.2 3.4c1.9 0 3.2 -1.6 5.8 -5.4c2.6 -3.8 3.9 -5.4 5.8 -5.4c2 0 3.2 1.5 3.2 3.5c0 1.9 -1.3 3.4 -3.4 3.4c-1.8 0 -3.2 -1.3 -5.6 -4.6"
        )
    }
    val MistralGrid by lazy {
        vectorFilled(
            "M4 5h3v3H4zM17 5h3v3h-3z",
            "M4 8.5h6v3H4zM14 8.5h6v3h-6z",
            "M4 12h16v3H4z",
            "M4 15.5h3v3.5H4zM10.5 15.5h3v3.5h-3zM17 15.5h3v3.5h-3z"
        )
    }
    val MicrosoftFourPane by lazy {
        vectorFilled(
            "M3.5 3.5h7.8v7.8h-7.8z",
            "M12.7 3.5h7.8v7.8h-7.8z",
            "M3.5 12.7h7.8v7.8h-7.8z",
            "M12.7 12.7h7.8v7.8h-7.8z"
        )
    }
    val LiquidWave by lazy {
        vectorStroke(
            "M12 3.2c3.5 4.3 6 7.5 6 10.8a6 6 0 1 1 -12 0c0 -3.3 2.5 -6.5 6 -10.8z",
            "M8.8 14.2c1.2 1 2.2 1.3 3.2 0.7c1 -0.6 2 -0.4 3.2 0.5"
        )
    }
    val StabilityPrism by lazy {
        vectorStroke(
            "M12 3l8 4.6v8.8L12 21l-8 -4.6V7.6z",
            "M12 3v9l8 4.4",
            "M12 12l-8 4.4"
        )
    }
    val SpeechWave by lazy {
        vectorStroke(
            "M5 10v4",
            "M8.5 7v10",
            "M12 4.5v15",
            "M15.5 7v10",
            "M19 10v4"
        )
    }
    val EmbedNodes by lazy {
        vectorStroke(
            "M6 7a2 2 0 1 0 0 .01z",
            "M18 7a2 2 0 1 0 0 .01z",
            "M12 17a2 2 0 1 0 0 .01z",
            "M7.8 8.2l3.1 6.8",
            "M16.2 8.2l-3.1 6.8",
            "M8 7h8"
        )
    }
}

@Immutable
data class ModelVisualIdentity(
    val family: ModelFamily,
    val monogram: String,
    val toneBucket: Int
)

/**
 * Deterministic model & provider identity resolver.
 */
object ModelIconRegistry {
    fun resolve(name: String, id: String = "", icon: String? = null): ModelVisualIdentity {
        val hay = "${icon.orEmpty()} $name $id".lowercase()
        val family = when {
            "qwen" in hay -> ModelFamily.QWEN
            "llama" in hay || "meta" in hay -> ModelFamily.LLAMA
            "gemma" in hay -> ModelFamily.GEMMA
            "deepseek" in hay -> ModelFamily.DEEPSEEK
            "mistral" in hay || "mixtral" in hay || "ministral" in hay -> ModelFamily.MISTRAL
            "phi" in hay -> ModelFamily.PHI
            "smolvlm" in hay -> ModelFamily.SMOLVLM
            "smol" in hay || "huggingface" in hay -> ModelFamily.SMOLLM
            "liquid" in hay || "lfm" in hay -> ModelFamily.LIQUID
            "cactus" in hay || "whistle" in hay -> ModelFamily.CACTUS
            "whisper" in hay -> ModelFamily.WHISPER
            "diffusion" in hay || "stability" in hay || "sd-" in hay || "flux" in hay || "sdxl" in hay || "z-image" in hay -> ModelFamily.DIFFUSION
            "embed" in hay || "bge" in hay || "nomic" in hay || "minilm" in hay -> ModelFamily.EMBEDDING
            "kokoro" in hay -> ModelFamily.KOKORO
            "piper" in hay -> ModelFamily.PIPER
            "claude" in hay || "anthropic" in hay -> ModelFamily.CLAUDE
            "openai" in hay || "gpt" in hay -> ModelFamily.OPENAI
            "gemini" in hay || "google" in hay -> ModelFamily.GEMINI
            "openrouter" in hay -> ModelFamily.OPENROUTER
            "ollama" in hay -> ModelFamily.OLLAMA
            "nvidia" in hay -> ModelFamily.NVIDIA
            else -> ModelFamily.GENERIC
        }
        val cleanChar = name.trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "M"
        val mono = if (family == ModelFamily.GENERIC) cleanChar else family.monogram
        val bucket = abs((if (family == ModelFamily.GENERIC) name else family.name).hashCode()) % 4
        return ModelVisualIdentity(family = family, monogram = mono, toneBucket = bucket)
    }

    fun bundledDrawableRes(family: ModelFamily): Int = when (family) {
        ModelFamily.QWEN -> R.drawable.provider_qwen
        ModelFamily.GEMMA, ModelFamily.GEMINI -> R.drawable.provider_google
        ModelFamily.DEEPSEEK -> R.drawable.provider_deepseek
        ModelFamily.OPENAI, ModelFamily.WHISPER -> R.drawable.provider_openai
        ModelFamily.CLAUDE -> R.drawable.provider_anthropic
        ModelFamily.OPENROUTER -> R.drawable.provider_openrouter
        ModelFamily.OLLAMA -> R.drawable.provider_ollama
        ModelFamily.SMOLVLM -> R.drawable.model_smolvlm
        ModelFamily.SMOLLM -> R.drawable.provider_huggingface
        ModelFamily.CACTUS -> R.drawable.model_cactus
        ModelFamily.NVIDIA -> R.drawable.provider_nvidia
        else -> 0
    }

    fun bundledVectorLogo(family: ModelFamily): ImageVector? = when (family) {
        ModelFamily.LLAMA -> ModelBrandVectors.MetaInfinity
        ModelFamily.MISTRAL -> ModelBrandVectors.MistralGrid
        ModelFamily.PHI -> ModelBrandVectors.MicrosoftFourPane
        ModelFamily.LIQUID -> ModelBrandVectors.LiquidWave
        ModelFamily.DIFFUSION -> ModelBrandVectors.StabilityPrism
        ModelFamily.KOKORO, ModelFamily.PIPER -> ModelBrandVectors.SpeechWave
        ModelFamily.EMBEDDING -> ModelBrandVectors.EmbedNodes
        else -> null
    }

    fun typeBadgeLabel(modelType: ModelType): String = when (modelType) {
        ModelType.GGUF -> "LLM"
        ModelType.VLM -> "Vision"
        ModelType.SD -> "Image"
        ModelType.TTS, ModelType.STT -> "Speech"
        ModelType.EMBEDDING -> "Embed"
    }

    fun providerTypeBadgeLabel(providerType: ProviderType): String = when (providerType) {
        ProviderType.GGUF -> "LLM"
        ProviderType.VLM -> "Vision"
        ProviderType.DIFFUSION -> "Image"
        ProviderType.TTS, ProviderType.STT -> "Speech"
        ProviderType.API -> "Cloud"
    }
}

/**
 * 44 dp continuous-rounded model avatar tile with deterministic Material 3 container tone,
 * bundled monogram, and crisp 16 dp corner type glyph badge.
 */
@Composable
fun ModelAvatarTile(
    name: String,
    id: String = "",
    modelType: ModelType? = null,
    providerType: ProviderType? = null,
    isActive: Boolean = false,
    size: Dp = DesignTokens.IconTileSize,
    modifier: Modifier = Modifier,
    icon: String? = null,
    iconUrl: String? = null
) {
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val identity = remember(name, id, icon) { ModelIconRegistry.resolve(name, id, icon) }
    val bundledRes = remember(identity.family) { ModelIconRegistry.bundledDrawableRes(identity.family) }
    val bundledVector = remember(identity.family) { ModelIconRegistry.bundledVectorLogo(identity.family) }

    val (containerColor, contentColor) = when {
        isActive -> scheme.primaryContainer to scheme.onPrimaryContainer
        else -> when (identity.toneBucket) {
            0 -> scheme.primaryContainer.copy(alpha = 0.72f) to scheme.onPrimaryContainer
            1 -> scheme.secondaryContainer to scheme.onSecondaryContainer
            2 -> scheme.tertiaryContainer to scheme.onTertiaryContainer
            else -> scheme.surfaceContainerHigh to scheme.onSurface
        }
    }

    val glyphIcon: ImageVector? = when {
        modelType == ModelType.SD || providerType == ProviderType.DIFFUSION -> TnIcons.Photo
        modelType == ModelType.TTS || providerType == ProviderType.TTS -> TnIcons.Volume
        modelType == ModelType.STT || providerType == ProviderType.STT -> TnIcons.Microphone
        modelType == ModelType.VLM || providerType == ProviderType.VLM -> TnIcons.Eye
        modelType == ModelType.EMBEDDING -> TnIcons.FileText
        providerType == ProviderType.API -> DockSymbols.CloudOutlined
        modelType == ModelType.GGUF || providerType == ProviderType.GGUF -> TnIcons.Cpu
        else -> null
    }

    val validExternalUrl = iconUrl
        ?.trim()
        ?.takeIf { it.startsWith("http", ignoreCase = true) && !it.contains("@lobehub/icons-static-png", ignoreCase = true) }
    var externalLoaded by remember(validExternalUrl) { mutableStateOf(false) }

    Box(modifier = modifier.size(size)) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .clip(DesignTokens.ShapeTile)
                .background(if (externalLoaded) Color.White else containerColor)
        ) {
            val iconInnerSize = size * 0.54f
            when {
                externalLoaded && validExternalUrl != null -> Unit
                bundledRes != 0 -> {
                    Icon(
                        painter = painterResource(id = bundledRes),
                        contentDescription = identity.family.displayLabel,
                        tint = if (identity.family == ModelFamily.NVIDIA) Color.Unspecified else contentColor,
                        modifier = Modifier.size(iconInnerSize)
                    )
                }
                bundledVector != null -> {
                    Icon(
                        imageVector = bundledVector,
                        contentDescription = identity.family.displayLabel,
                        tint = contentColor,
                        modifier = Modifier.size(iconInnerSize)
                    )
                }
                else -> {
                    Text(
                        text = identity.monogram,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = if (identity.monogram.length > 1) 14.sp else 17.sp
                        ),
                        color = contentColor,
                        maxLines = 1
                    )
                }
            }

            if (validExternalUrl != null && bundledRes == 0) {
                val context = LocalContext.current
                val px = with(LocalDensity.current) { size.roundToPx() }
                val request = remember(validExternalUrl, px) {
                    ImageRequest.Builder(context)
                        .data(validExternalUrl)
                        .size(px)
                        .crossfade(true)
                        .build()
                }
                AsyncImage(
                    model = request,
                    contentDescription = name,
                    contentScale = ContentScale.Crop,
                    onSuccess = { externalLoaded = true },
                    onError = { externalLoaded = false },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        if (isActive) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 2.dp, y = (-2).dp)
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(ext.positive)
                    .border(1.5.dp, scheme.surface, CircleShape)
            )
        } else if (glyphIcon != null) {
            Surface(
                shape = CircleShape,
                color = scheme.surfaceContainerHighest,
                tonalElevation = 1.dp,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 3.dp, y = 3.dp)
                    .size(DesignTokens.SmallBadgeSize)
                    .border(1.dp, scheme.surface, CircleShape)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = glyphIcon,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(10.dp)
                    )
                }
            }
        }
    }
}

private fun vectorStroke(vararg paths: String): ImageVector {
    return ImageVector.Builder(
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        paths.forEach { d ->
            addPath(
                pathData = PathParser().parsePathString(d).toNodes(),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }
    }.build()
}

private fun vectorFilled(vararg paths: String): ImageVector {
    return ImageVector.Builder(
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        paths.forEach { d ->
            addPath(
                pathData = PathParser().parsePathString(d).toNodes(),
                fill = SolidColor(Color.Black)
            )
        }
    }.build()
}
