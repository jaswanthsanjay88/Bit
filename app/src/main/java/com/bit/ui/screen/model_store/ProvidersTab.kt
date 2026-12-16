package com.bit.ui.screen.model_store

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bit.api.free.FreeModelCatalog
import com.bit.api.free.FreeModelDefinition
import com.bit.api.free.KiloRateLimitTracker
import com.bit.data.ProviderKeyStore
import com.bit.models.enums.PathType
import com.bit.models.enums.ProviderType
import com.bit.models.table_schema.Model
import com.bit.models.table_schema.ModelConfig
import com.bit.ui.components.GlassElevation
import com.bit.ui.components.GlassSurface
import com.bit.ui.components.LocalBackdrop
import com.bit.ui.components.TabSkeletonColumn
import com.bit.ui.components.providerIcon
import com.bit.ui.icons.TnIcons
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bit.ui.components.DesignTokens
import com.bit.ui.components.LargePageTitle
import com.bit.ui.components.ListRow
import com.bit.ui.components.ModelAvatarTile
import com.bit.ui.components.StoreSectionHeader
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.extendedColors
import com.bit.viewmodel.ModelStoreViewModel
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

private val ProviderCardShape = DesignTokens.ShapeCard
private val ProviderTileShape = DesignTokens.ShapeItem
private val ProviderAvatarShape = DesignTokens.ShapeTile

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProvidersTab(
    viewModel: ModelStoreViewModel,
    llmModelViewModel: com.bit.viewmodel.LLMModelViewModel,
    listState: androidx.compose.foundation.lazy.LazyListState = rememberLazyListState(),
    topContentPadding: Dp = DesignTokens.Space16,
    collapseProgress: Float = 0f,
    addTriggerTick: Int = 0,
    onDetailActiveChanged: (Boolean) -> Unit = {}
) {
    var selectedProvider by remember { mutableStateOf<String?>(null) }
    var showAddEditSheet by remember { mutableStateOf(false) }
    var sheetPreset by remember { mutableStateOf<String?>("OpenAI") }
    var showPrivacyNoticeSheet by remember { mutableStateOf(false) }
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion

    LaunchedEffect(selectedProvider) {
        onDetailActiveChanged(selectedProvider != null)
    }

    LaunchedEffect(addTriggerTick) {
        if (addTriggerTick > 0) {
            sheetPreset = "Custom API"
            showAddEditSheet = true
        }
    }

    AnimatedContent(
        targetState = selectedProvider,
        transitionSpec = {
            if (reduceMotion) {
                fadeIn(tween(100)) togetherWith fadeOut(tween(80))
            } else if (targetState != null) {
                (slideInHorizontally(tween(DesignTokens.DetailTransitionMs)) { it } + fadeIn(tween(200))) togetherWith
                    (slideOutHorizontally(tween(200)) { -it / 3 } + fadeOut(tween(160)))
            } else {
                (slideInHorizontally(tween(DesignTokens.DetailTransitionMs)) { -it / 3 } + fadeIn(tween(200))) togetherWith
                    (slideOutHorizontally(tween(200)) { it } + fadeOut(tween(160)))
            }
        },
        label = "provider_view_switcher"
    ) { provider ->
        when {
            provider == "Bit Free (Kilo)" -> {
                BitFreeDetailView(
                    llmModelViewModel = llmModelViewModel,
                    onBack = { selectedProvider = null },
                    onOpenPrivacyNotice = { showPrivacyNoticeSheet = true }
                )
            }
            provider != null -> {
                ProviderDetailView(
                    providerName = provider,
                    viewModel = viewModel,
                    llmModelViewModel = llmModelViewModel,
                    onBack = { selectedProvider = null },
                    onEditKey = {
                        sheetPreset = provider
                        showAddEditSheet = true
                    }
                )
            }
            else -> {
                ProviderListView(
                    viewModel = viewModel,
                    llmModelViewModel = llmModelViewModel,
                    listState = listState,
                    topContentPadding = topContentPadding,
                    collapseProgress = collapseProgress,
                    onSelectProvider = { selectedProvider = it },
                    onOpenAddSheet = { preset ->
                        sheetPreset = preset
                        showAddEditSheet = true
                    },
                    onOpenPrivacyNotice = { showPrivacyNoticeSheet = true }
                )
            }
        }
    }

    if (showAddEditSheet) {
        AddEditProviderSheet(
            presetName = sheetPreset ?: "Custom API",
            viewModel = viewModel,
            llmModelViewModel = llmModelViewModel,
            onDismiss = { showAddEditSheet = false }
        )
    }

    if (showPrivacyNoticeSheet) {
        CommunityGatewayPrivacySheet(
            onDismiss = { showPrivacyNoticeSheet = false }
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 1. PROVIDERS LIST VIEW
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun ProviderListView(
    viewModel: ModelStoreViewModel,
    llmModelViewModel: com.bit.viewmodel.LLMModelViewModel,
    listState: androidx.compose.foundation.lazy.LazyListState,
    topContentPadding: Dp,
    collapseProgress: Float,
    onSelectProvider: (String) -> Unit,
    onOpenAddSheet: (String) -> Unit,
    onOpenPrivacyNotice: () -> Unit
) {
    val haptics = LocalBitHaptics.current
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val installedModels by viewModel.installedModels.collectAsState()
    val currentModelId by llmModelViewModel.currentModelID.collectAsStateWithLifecycle()
    val freeModels by FreeModelCatalog.modelsFlow.collectAsState()
    val rateLimit by KiloRateLimitTracker.rateLimitState.collectAsState()

    val presetProviders = remember {
        listOf(
            "Google Gemini" to "Gemini API key",
            "OpenAI" to "GPT & o-series endpoints",
            "Anthropic Claude" to "Claude API key",
            "DeepSeek" to "DeepSeek API key",
            "OpenRouter" to "Multi-model router",
            "Ollama" to "Local or LAN server",
            "Custom API" to "Custom OpenAI-compatible endpoint"
        )
    }

    fun isConfigured(provider: String): Boolean {
        val cleanName = provider.lowercase(Locale.US).replace(" ", "-")
        return installedModels.any { it.providerType == ProviderType.API && it.id.startsWith("api-$cleanName") }
    }

    fun getModelSummary(provider: String): Pair<String, Boolean> {
        val cleanName = provider.lowercase(Locale.US).replace(" ", "-")
        val matched = installedModels.firstOrNull {
            it.providerType == ProviderType.API && it.id.startsWith("api-$cleanName")
        }
        return if (matched?.isActive == true) {
            "Active · ${matched.modelName}" to true
        } else {
            (matched?.modelName ?: "Ready") to false
        }
    }

    val configuredProviders = remember(installedModels) {
        presetProviders.map { it.first }.filter { isConfigured(it) }
    }

    val activeCloudModel = remember(installedModels, currentModelId) {
        installedModels.firstOrNull {
            (it.isActive || it.id == currentModelId) &&
                (it.providerType == ProviderType.API || it.id.startsWith("free-"))
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.background),
        contentPadding = PaddingValues(
            start = DesignTokens.Space16,
            end = DesignTokens.Space16,
            top = topContentPadding,
            bottom = DesignTokens.bottomDockReservedPadding()
        ),
        verticalArrangement = Arrangement.spacedBy(DesignTokens.Space20)
    ) {
        item(key = "providers_large_title", contentType = "page_title") {
            LargePageTitle(
                title = "Providers",
                collapseProgress = collapseProgress
            )
        }

        // Optional "In use" card when a cloud/free provider model is currently active
        if (activeCloudModel != null) {
            item(key = "section_in_use", contentType = "in_use") {
                Column(verticalArrangement = Arrangement.spacedBy(DesignTokens.Space6)) {
                    StoreSectionHeader(title = "In use")
                    Surface(
                        shape = DesignTokens.ShapeCard,
                        color = scheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        ListRow(
                            title = activeCloudModel.modelName,
                            subtitle = if (activeCloudModel.id.startsWith("free-")) "Bit Free (Kilo) · Active" else "Cloud endpoint · Active",
                            leading = {
                                ModelAvatarTile(
                                    name = activeCloudModel.modelName,
                                    id = activeCloudModel.id,
                                    providerType = activeCloudModel.providerType,
                                    isActive = true
                                )
                            },
                            trailing = {
                                Text(
                                    text = "Active",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = ext.positive
                                )
                            },
                            onClick = {
                                val target = if (activeCloudModel.id.startsWith("free-")) {
                                    "Bit Free (Kilo)"
                                } else {
                                    presetProviders.firstOrNull {
                                        activeCloudModel.id.startsWith("api-${it.first.lowercase(Locale.US).replace(" ", "-")}")
                                    }?.first ?: "Custom API"
                                }
                                onSelectProvider(target)
                            }
                        )
                    }
                }
            }
        }

        // ── Section 1: Included ──
        item(key = "section_included", contentType = "included_provider") {
            Column(verticalArrangement = Arrangement.spacedBy(DesignTokens.Space6)) {
                StoreSectionHeader(title = "Included")

                Surface(
                    shape = DesignTokens.ShapeGroup,
                    color = scheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(DesignTokens.ShapeGroup)
                        .clickable {
                            haptics.selection()
                            onSelectProvider("Bit Free (Kilo)")
                        }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(DesignTokens.Space16),
                        verticalArrangement = Arrangement.spacedBy(DesignTokens.Space12)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(DesignTokens.Space12),
                                modifier = Modifier.weight(1f)
                            ) {
                                ModelAvatarTile(
                                    name = "Bit Free",
                                    id = "kilo",
                                    providerType = ProviderType.API
                                )

                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = "Bit Free (Kilo)",
                                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = scheme.onSurface
                                        )
                                        ProviderCapabilityChip(
                                            text = "Free",
                                            containerColor = scheme.tertiaryContainer,
                                            contentColor = scheme.onTertiaryContainer
                                        )
                                    }
                                    Text(
                                        text = "${freeModels.size} models · community gateway",
                                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                        color = scheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    ProviderStatusLine(
                                        isRateLimited = rateLimit.isRateLimited,
                                        hasRecentError = rateLimit.lastErrorTimestamp > 0 && !rateLimit.isRateLimited
                                    )
                                }
                            }

                            Icon(
                                imageVector = TnIcons.ChevronRight,
                                contentDescription = "View Models",
                                tint = scheme.onSurfaceVariant.copy(alpha = 0.65f),
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.45f))

                        UsageMeter(
                            rateLimit = rateLimit,
                            onRetryReset = {
                                haptics.action()
                                KiloRateLimitTracker.resetRateLimit()
                            }
                        )

                        PrivacyCallout(
                            onOpenDetails = {
                                haptics.selection()
                                onOpenPrivacyNotice()
                            }
                        )
                    }
                }
            }
        }

        // ── Section 2: Your providers ──
        item(key = "section_your_providers", contentType = "your_providers") {
            Column(verticalArrangement = Arrangement.spacedBy(DesignTokens.Space8)) {
                StoreSectionHeader(title = "Your providers")

                if (configuredProviders.isEmpty()) {
                    Text(
                        text = "No custom providers configured yet. Choose one below to store your API key encrypted on this device.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = DesignTokens.Space4)
                    )
                } else {
                    Surface(
                        shape = DesignTokens.ShapeGroup,
                        color = scheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            configuredProviders.forEachIndexed { idx, provider ->
                                val (summary, isActive) = getModelSummary(provider)
                                ListRow(
                                    title = provider,
                                    subtitle = summary,
                                    leading = {
                                        ProviderBrandTile(
                                            provider = provider,
                                            isActive = isActive
                                        )
                                    },
                                    trailing = {
                                        Icon(
                                            imageVector = TnIcons.ChevronRight,
                                            contentDescription = "Configure $provider",
                                            tint = scheme.onSurfaceVariant.copy(alpha = 0.65f),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    showDivider = idx != configuredProviders.lastIndex,
                                    onClick = { onSelectProvider(provider) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // ── Section 3: Add provider (clean vertical grouped list, never clipped horizontally) ──
        item(key = "section_add_provider", contentType = "add_providers") {
            Column(verticalArrangement = Arrangement.spacedBy(DesignTokens.Space8)) {
                StoreSectionHeader(title = "Add provider")

                Surface(
                    shape = DesignTokens.ShapeGroup,
                    color = scheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        presetProviders.forEachIndexed { idx, (fullName, desc) ->
                            val configured = isConfigured(fullName)
                            val displayTitle = if (fullName == "Custom API") "Custom endpoint" else fullName
                            ListRow(
                                title = displayTitle,
                                subtitle = if (configured) "Configured · tap to update" else desc,
                                leading = {
                                    ProviderBrandTile(
                                        provider = fullName,
                                        isActive = configured
                                    )
                                },
                                trailing = {
                                    Icon(
                                        imageVector = if (configured) TnIcons.Check else TnIcons.Plus,
                                        contentDescription = if (configured) "Edit $displayTitle" else "Add $displayTitle",
                                        tint = if (configured) ext.positive else scheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                },
                                showDivider = idx != presetProviders.lastIndex,
                                onClick = { onOpenAddSheet(fullName) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProviderBrandTile(
    provider: String,
    isActive: Boolean
) {
    val scheme = MaterialTheme.colorScheme
    val iconRes = providerIcon(provider)
    if (iconRes != 0) {
        Surface(
            shape = DesignTokens.ShapeTile,
            color = if (isActive) scheme.primaryContainer else scheme.surfaceContainerHigh,
            modifier = Modifier.size(DesignTokens.IconTileSize)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(id = iconRes),
                    contentDescription = null,
                    tint = if (isActive) scheme.onPrimaryContainer else scheme.onSurface,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    } else {
        ModelAvatarTile(
            name = if (provider == "Custom API") "Endpoint" else provider,
            id = provider,
            providerType = ProviderType.API,
            isActive = isActive
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 2. COMMUNITY GATEWAY PRIVACY NOTICE SHEET
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CommunityGatewayPrivacySheet(
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scheme = MaterialTheme.colorScheme

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = scheme.surfaceContainerHigh
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 12.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = TnIcons.Shield,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.size(26.dp)
                )
                Column {
                    Text(
                        text = "Community Gateway Privacy",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = scheme.onSurface
                    )
                    Text(
                        text = "How Kilo free community gateway works",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                }
            }

            HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.35f))

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PrivacyPoint(
                    title = "What is sent",
                    description = "When using Bit Free (Kilo), your prompt messages and context are transmitted to third-party endpoints hosted via Kilo Gateway."
                )
                PrivacyPoint(
                    title = "Agent execution & files",
                    description = "When autonomous agent tools run, referenced file excerpts, directory trees, or terminal output in the conversation are processed by the remote model."
                )
                PrivacyPoint(
                    title = "Recommendation for sensitive data",
                    description = "For confidential codebases, credentials, or proprietary documents, connect your own private API key or switch to Sovereign On-Device models (GGUF), which run 100% private with 0 bytes leaving your phone."
                )
            }

            Button(
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Understood", fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun PrivacyPoint(title: String, description: String) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 17.sp
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 3. ADD / EDIT PROVIDER SHEET (KEYSTORE BACKED & HTTPS VALIDATED)
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddEditProviderSheet(
    presetName: String,
    viewModel: ModelStoreViewModel,
    llmModelViewModel: com.bit.viewmodel.LLMModelViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val clipboardManager = LocalClipboardManager.current
    val haptics = LocalBitHaptics.current
    val scheme = MaterialTheme.colorScheme
    val extColors = MaterialTheme.extendedColors
    val installedModels by viewModel.installedModels.collectAsState()

    val cleanName = presetName.lowercase(Locale.US).replace(" ", "-")
    val modelId = "api-$cleanName"

    val existingModel = remember(installedModels, modelId) {
        installedModels.firstOrNull { it.id == modelId }
    }

    var endpointUrl by remember(presetName, existingModel) {
        mutableStateOf(
            when (presetName) {
                "Google Gemini" -> "https://generativelanguage.googleapis.com/v1beta"
                "OpenAI" -> "https://api.openai.com/v1"
                "Anthropic Claude" -> "https://api.anthropic.com/v1"
                "DeepSeek" -> "https://api.deepseek.com/v1"
                "OpenRouter" -> "https://openrouter.ai/api/v1"
                "Ollama" -> "http://10.0.2.2:11434"
                else -> ""
            }
        )
    }

    var apiKey by remember(modelId) {
        mutableStateOf(ProviderKeyStore.getKey(context, modelId) ?: "")
    }

    var keyVisible by remember { mutableStateOf(false) }
    var modelName by remember(presetName) {
        mutableStateOf(
            when (presetName) {
                "Google Gemini" -> "gemini-1.5-flash"
                "OpenAI" -> "gpt-4o-mini"
                "Anthropic Claude" -> "claude-3-5-haiku-20241022"
                "DeepSeek" -> "deepseek-chat"
                "OpenRouter" -> "meta-llama/llama-3-8b-instruct:free"
                "Ollama" -> "llama3"
                else -> ""
            }
        )
    }

    var testStatus by remember { mutableStateOf<String?>(null) }
    var isTesting by remember { mutableStateOf(false) }
    var testSucceeded by remember { mutableStateOf(false) }

    LaunchedEffect(existingModel) {
        existingModel?.let { model ->
            val config = viewModel.getModelConfig(model.id)
            config?.let { cfg ->
                val json = JSONObject(cfg.modelLoadingParams ?: "{}")
                val loadedEndpoint = json.optString("endpoint", "")
                val loadedModel = json.optString("model", "")
                if (loadedEndpoint.isNotEmpty()) endpointUrl = loadedEndpoint
                if (loadedModel.isNotEmpty()) modelName = loadedModel

                val legacyKey = json.optString("authHeader", "").trim()
                if (apiKey.isBlank() && legacyKey.isNotBlank()) {
                    apiKey = legacyKey
                    ProviderKeyStore.saveKey(context, model.id, legacyKey)
                }
            }
        }
    }

    val urlValidation = remember(endpointUrl) {
        ProviderValidator.validateEndpointUrl(endpointUrl)
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = scheme.surfaceContainerHigh
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 12.dp)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = if (existingModel != null) "Edit $presetName" else "Connect $presetName",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface
            )

            Text(
                text = "Credentials are encrypted with Android Keystore on this device.",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedTextField(
                    value = endpointUrl,
                    onValueChange = { endpointUrl = it },
                    label = { Text("Base endpoint URL") },
                    isError = urlValidation is UrlValidationResult.InvalidScheme || urlValidation is UrlValidationResult.MalformedUrl,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                )

                when (val result = urlValidation) {
                    is UrlValidationResult.RequiresConfirmationForLocalHttp -> {
                        Text(
                            text = "Local network cleartext http:// allowed (${result.host}).",
                            style = MaterialTheme.typography.bodySmall,
                            color = extColors.warning
                        )
                    }
                    is UrlValidationResult.InvalidScheme -> {
                        Text(
                            text = result.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.error
                        )
                    }
                    is UrlValidationResult.MalformedUrl -> {
                        Text(
                            text = result.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.error
                        )
                    }
                    else -> {}
                }
            }

            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it },
                label = { Text("API key / access token") },
                placeholder = { Text("sk-…") },
                visualTransformation = if (keyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { keyVisible = !keyVisible }) {
                            Icon(
                                imageVector = if (keyVisible) TnIcons.EyeOff else TnIcons.Eye,
                                contentDescription = if (keyVisible) "Hide key" else "Show key",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(onClick = {
                            val clipText = clipboardManager.getText()?.text
                            if (!clipText.isNullOrBlank()) {
                                apiKey = clipText.trim()
                            }
                        }) {
                            Icon(
                                imageVector = TnIcons.Clipboard,
                                contentDescription = "Paste key",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            )

            OutlinedTextField(
                value = modelName,
                onValueChange = { modelName = it },
                label = { Text("Default model identifier") },
                placeholder = { Text("e.g. gpt-4o-mini") },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            )

            OutlinedButton(
                onClick = {
                    isTesting = true
                    testStatus = "Connecting to endpoint…"
                    coroutineScope.launch {
                        try {
                            val models = com.bit.network.ExternalModelApiClient.fetchModels(endpointUrl, apiKey)
                            testSucceeded = true
                            testStatus = "Connected: ${models.size} models found"
                        } catch (e: Exception) {
                            testSucceeded = false
                            testStatus = ProviderValidator.mapErrorToUserMessage(e.message)
                        } finally {
                            isTesting = false
                        }
                    }
                },
                enabled = !isTesting && endpointUrl.isNotBlank() && (apiKey.isNotBlank() || presetName == "Ollama"),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isTesting) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Testing…")
                } else {
                    Text("Test connection")
                }
            }

            testStatus?.let { status ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (testSucceeded) extColors.positiveContainer else scheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = status,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (testSucceeded) extColors.onPositiveContainer else scheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            Button(
                onClick = {
                    haptics.action()
                    coroutineScope.launch {
                        val modelRepo = com.bit.di.AppContainer.getModelRepository()
                        ProviderKeyStore.saveKey(context, modelId, apiKey)

                        val model = Model(
                            id = modelId,
                            modelName = modelName.ifBlank { presetName },
                            modelPath = endpointUrl,
                            pathType = PathType.FILE,
                            providerType = ProviderType.API,
                            fileSize = null,
                            isActive = true
                        )

                        val loadingParams = JSONObject().apply {
                            put("endpoint", endpointUrl)
                            put("model", modelName)
                            put("stream", true)
                            put("authHeader", "")
                        }.toString()

                        val config = ModelConfig(
                            id = UUID.randomUUID().toString(),
                            modelId = modelId,
                            modelLoadingParams = loadingParams,
                            modelInferenceParams = JSONObject().apply { put("maxTokens", 4096) }.toString()
                        )

                        modelRepo.getModelById(modelId)?.let { modelRepo.deleteModel(it) }
                        modelRepo.getConfigByModelId(modelId)?.let { modelRepo.deleteConfig(it) }
                        modelRepo.insertModel(model)
                        modelRepo.insertConfig(config)

                        com.bit.data.AppSettingsDataStore(context).saveLastModelId(modelId)
                        llmModelViewModel.loadModel(model)
                        viewModel.loadInstalledModels()
                        onDismiss()
                    }
                },
                enabled = endpointUrl.isNotBlank() && (urlValidation is UrlValidationResult.Valid || urlValidation is UrlValidationResult.RequiresConfirmationForLocalHttp),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text("Save", fontWeight = FontWeight.Bold)
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 4. CUSTOM PROVIDER DETAIL SCREEN
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun ProviderDetailView(
    providerName: String,
    viewModel: ModelStoreViewModel,
    llmModelViewModel: com.bit.viewmodel.LLMModelViewModel,
    onBack: () -> Unit,
    onEditKey: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val haptics = LocalBitHaptics.current
    val scheme = MaterialTheme.colorScheme
    val extColors = MaterialTheme.extendedColors
    val backdrop = LocalBackdrop.current
    val snackbarHostState = remember { SnackbarHostState() }
    val installedModels by viewModel.installedModels.collectAsState()
    val cleanName = providerName.lowercase(Locale.US).replace(" ", "-")
    val modelId = "api-$cleanName"

    val existingModel = remember(installedModels, modelId) {
        installedModels.firstOrNull { it.id == modelId }
    }

    var endpointUrl by remember { mutableStateOf("") }
    var currentModelName by remember { mutableStateOf("") }
    var testStatus by remember { mutableStateOf<String?>(null) }
    var fetchError by remember { mutableStateOf<String?>(null) }
    var isTesting by remember { mutableStateOf(false) }
    var showRemoveDialog by remember { mutableStateOf(false) }
    var availableModels by remember { mutableStateOf<List<String>>(emptyList()) }
    var searchQuery by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    fun refreshCustomProviderModels() {
        val model = existingModel ?: return
        coroutineScope.launch {
            isTesting = true
            fetchError = null
            val key = ProviderKeyStore.getKey(context, model.id)
            runCatching {
                com.bit.network.ExternalModelApiClient.fetchModels(endpointUrl, key)
            }.onSuccess { list ->
                if (list.isNotEmpty()) availableModels = list
                testStatus = "Online · ${list.size} models available"
            }.onFailure { err ->
                fetchError = ProviderValidator.mapErrorToUserMessage(err.message)
            }
            isTesting = false
        }
    }

    LaunchedEffect(existingModel) {
        existingModel?.let { model ->
            val config = viewModel.getModelConfig(model.id)
            config?.let { cfg ->
                val json = JSONObject(cfg.modelLoadingParams ?: "{}")
                endpointUrl = json.optString("endpoint", model.modelPath)
                currentModelName = json.optString("model", model.modelName)
            }
            refreshCustomProviderModels()
        }
    }

    val filteredModels = remember(availableModels, searchQuery, currentModelName) {
        val baseList = (if (availableModels.isNotEmpty()) availableModels else listOfNotNull(currentModelName.takeIf { it.isNotBlank() }))
            .filterNot { modelId ->
                modelId != currentModelName && FreeModelCatalog.isPreviewModel(modelId)
            }
        if (searchQuery.isBlank()) baseList
        else baseList.filter { it.contains(searchQuery, ignoreCase = true) }
    }

    Scaffold(
        containerColor = scheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            com.bit.ui.components.BitHeaderRow(
                title = providerName,
                subtitle = endpointUrl,
                onBack = onBack,
                backIcon = TnIcons.ArrowLeft,
                backdrop = backdrop,
                backgroundColor = scheme.background
            )
        }
    ) { scaffoldPad ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(scaffoldPad),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 108.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Status Card
            item(key = "custom_status_card") {
                Surface(
                    shape = ProviderCardShape,
                    color = scheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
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
                            Text(
                                text = "Configured",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = extColors.positive
                            )
                            Text(
                                text = ProviderKeyStore.maskKey(ProviderKeyStore.getKey(context, modelId)),
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = onEditKey,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Edit key", style = MaterialTheme.typography.labelMedium)
                            }
                            FilledTonalButton(
                                onClick = { refreshCustomProviderModels() },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (isTesting) "Testing…" else "Test", style = MaterialTheme.typography.labelMedium)
                            }
                            Button(
                                onClick = { showRemoveDialog = true },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = scheme.errorContainer,
                                    contentColor = scheme.onErrorContainer
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Remove", style = MaterialTheme.typography.labelMedium)
                            }
                        }

                        testStatus?.let { status ->
                            Text(text = status, style = MaterialTheme.typography.bodySmall, color = scheme.primary)
                        }
                        fetchError?.let { err ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = scheme.errorContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = err,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = scheme.onErrorContainer,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = { refreshCustomProviderModels() }) {
                                        Text("Retry")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Search Bar
            item(key = "custom_search") {
                ProviderGlassSearchBar(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    placeholder = "Search models"
                )
            }

            // Models Header + Inset Grouped Card
            item(key = "custom_models_group") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Models (${filteredModels.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )

                    if (filteredModels.isEmpty()) {
                        Surface(
                            shape = ProviderCardShape,
                            color = scheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("No models match", style = MaterialTheme.typography.titleSmall, color = scheme.onSurface)
                                if (searchQuery.isNotBlank()) {
                                    TextButton(onClick = { searchQuery = "" }) {
                                        Text("Clear search")
                                    }
                                }
                            }
                        }
                    } else {
                        Surface(
                            shape = ProviderCardShape,
                            color = scheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                filteredModels.forEachIndexed { idx, mId ->
                                    val isCurrent = currentModelName.equals(mId, ignoreCase = true)
                                    val caps = ProviderValidator.classifyModelCapabilities(mId)

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                val previousModelName = currentModelName
                                                haptics.action()
                                                coroutineScope.launch {
                                                    val modelRepo = com.bit.di.AppContainer.getModelRepository()
                                                    val config = modelRepo.getConfigByModelId(modelId) ?: return@launch
                                                    val json = JSONObject(config.modelLoadingParams ?: "{}")
                                                    json.put("model", mId)
                                                    modelRepo.updateConfig(config.copy(modelLoadingParams = json.toString()))
                                                    existingModel?.let { m ->
                                                        val updatedModel = m.copy(modelName = mId, isActive = true)
                                                        modelRepo.updateModel(updatedModel)
                                                        llmModelViewModel.loadModel(updatedModel)
                                                    }
                                                    currentModelName = mId
                                                    val res = snackbarHostState.showSnackbar(
                                                        message = "Using $mId",
                                                        actionLabel = if (previousModelName.isNotBlank() && previousModelName != mId) "Undo" else null,
                                                        duration = SnackbarDuration.Short
                                                    )
                                                    if (res == SnackbarResult.ActionPerformed && previousModelName.isNotBlank()) {
                                                        val undoCfg = modelRepo.getConfigByModelId(modelId)
                                                        if (undoCfg != null) {
                                                            val undoJson = JSONObject(undoCfg.modelLoadingParams ?: "{}")
                                                            undoJson.put("model", previousModelName)
                                                            modelRepo.updateConfig(undoCfg.copy(modelLoadingParams = undoJson.toString()))
                                                        }
                                                        existingModel?.let { m ->
                                                            val reverted = m.copy(modelName = previousModelName, isActive = true)
                                                            modelRepo.updateModel(reverted)
                                                            llmModelViewModel.loadModel(reverted)
                                                        }
                                                        currentModelName = previousModelName
                                                    }
                                                }
                                            }
                                            .padding(horizontal = 16.dp, vertical = 14.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Text(
                                                    text = mId,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                                                    color = scheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false)
                                                )
                                                if (isCurrent) {
                                                    ProviderCapabilityChip(
                                                        text = "Active",
                                                        containerColor = scheme.primaryContainer,
                                                        contentColor = scheme.onPrimaryContainer
                                                    )
                                                }
                                            }
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                when (caps.toolSupport) {
                                                    ToolSupportLevel.SUPPORTED -> ProviderCapabilityChip("Tools", scheme.primaryContainer, scheme.onPrimaryContainer)
                                                    ToolSupportLevel.UNRELIABLE -> ProviderCapabilityChip("Tools: limited", extColors.warningContainer, extColors.onWarningContainer)
                                                    else -> {}
                                                }
                                                if (caps.hasVision) {
                                                    ProviderCapabilityChip("Vision", scheme.tertiaryContainer, scheme.onTertiaryContainer)
                                                }
                                            }
                                        }
                                        AnimatedSelectionCheckmark(selected = isCurrent)
                                    }

                                    if (idx != filteredModels.lastIndex) {
                                        HorizontalDivider(
                                            modifier = Modifier.padding(start = 16.dp, end = 16.dp),
                                            color = scheme.outlineVariant.copy(alpha = 0.45f)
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

    if (showRemoveDialog) {
        AlertDialog(
            onDismissRequest = { showRemoveDialog = false },
            title = { Text("Remove $providerName?") },
            text = { Text("This deletes the configuration and removes the stored API key from encrypted storage.") },
            confirmButton = {
                TextButton(onClick = {
                    coroutineScope.launch {
                        val modelRepo = com.bit.di.AppContainer.getModelRepository()
                        ProviderKeyStore.removeKey(context, modelId)
                        modelRepo.getModelById(modelId)?.let { modelRepo.deleteModel(it) }
                        modelRepo.getConfigByModelId(modelId)?.let { modelRepo.deleteConfig(it) }
                        viewModel.loadInstalledModels()
                        showRemoveDialog = false
                        onBack()
                    }
                }) {
                    Text("Remove", color = scheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRemoveDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 5. BIT FREE (KILO) DETAIL VIEW
// ─────────────────────────────────────────────────────────────────────────────

private enum class FreeModelFilter(val label: String) {
    TOOLS("Tools"),
    VISION("Vision"),
    LONG_CONTEXT("Long context")
}

@Composable
private fun BitFreeDetailView(
    llmModelViewModel: com.bit.viewmodel.LLMModelViewModel,
    onBack: () -> Unit,
    onOpenPrivacyNotice: () -> Unit
) {
    val haptics = LocalBitHaptics.current
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val extColors = MaterialTheme.extendedColors
    val backdrop = LocalBackdrop.current
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion

    val currentModelID by llmModelViewModel.currentModelID.collectAsState()
    val freeModels by FreeModelCatalog.modelsFlow.collectAsState()
    val rateLimit by KiloRateLimitTracker.rateLimitState.collectAsState()
    val isSyncing by FreeModelCatalog.isSyncing.collectAsState()

    var searchQuery by remember { mutableStateOf("") }
    var activeFilters by remember { mutableStateOf<Set<FreeModelFilter>>(emptySet()) }
    var syncError by remember { mutableStateOf<String?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()

    fun isFreeModelActive(def: FreeModelDefinition, activeId: String): Boolean {
        return activeId == def.id ||
            activeId == "free-${def.id.replace('/', '-').replace(':', '-')}" ||
            activeId.equals(def.modelName, ignoreCase = true)
    }

    val activeFreeDef = remember(freeModels, currentModelID) {
        freeModels.firstOrNull { isFreeModelActive(it, currentModelID) }
    }

    val filtered = remember(freeModels, searchQuery, activeFilters) {
        freeModels.filter { def ->
            val matchesQuery = searchQuery.isBlank() ||
                def.modelName.contains(searchQuery, ignoreCase = true) ||
                def.id.contains(searchQuery, ignoreCase = true)
            val matchesTools = FreeModelFilter.TOOLS !in activeFilters || def.supportsTools
            val matchesVision = FreeModelFilter.VISION !in activeFilters || def.supportsImages
            val matchesLongCtx = FreeModelFilter.LONG_CONTEXT !in activeFilters || def.contextSize >= 262_144
            matchesQuery && matchesTools && matchesVision && matchesLongCtx
        }
    }

    fun triggerSync() {
        coroutineScope.launch {
            syncError = null
            val res = FreeModelCatalog.syncRemoteFreeModels(context)
            res.fold(
                onSuccess = { count ->
                    snackbarHostState.showSnackbar("Synced $count free models from Kilo")
                },
                onFailure = { err ->
                    syncError = err.message ?: "Unable to reach Kilo Gateway"
                }
            )
        }
    }

    Scaffold(
        containerColor = scheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            com.bit.ui.components.BitHeaderRow(
                title = "Bit Free (Kilo)",
                subtitle = "${freeModels.size} models, community gateway",
                onBack = onBack,
                backIcon = TnIcons.ArrowLeft,
                backdrop = backdrop,
                backgroundColor = scheme.background,
                actions = {
                    ProviderCapabilityChip(
                        text = "Free",
                        containerColor = scheme.tertiaryContainer,
                        contentColor = scheme.onTertiaryContainer
                    )
                }
            )
        }
    ) { scaffoldPad ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(scaffoldPad),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 108.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {

            // Warning Banner when Rate Limit Reached
            if (rateLimit.isRateLimited) {
                item(key = "kilo_limit_banner") {
                    Surface(
                        shape = ProviderCardShape,
                        color = extColors.warningContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "Hourly limit reached. Resets in ${rememberLiveRateLimit(rateLimit).resetMinutes} min.",
                                style = MaterialTheme.typography.bodySmall,
                                color = extColors.onWarningContainer,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onBack) {
                                Text(
                                    text = "Switch provider",
                                    color = extColors.onWarningContainer,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            // Offline / Sync Error Banner
            if (syncError != null) {
                item(key = "kilo_error_banner") {
                    Surface(
                        shape = ProviderCardShape,
                        color = scheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "Sync failed: $syncError",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { triggerSync() }) {
                                Text("Retry", color = scheme.onErrorContainer, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // Status & Rate Limit Card
            item(key = "kilo_status_card") {
                val spinTransition = rememberInfiniteTransition(label = "kilo_refresh_spin")
                val spinDegrees by spinTransition.animateFloat(
                    initialValue = 0f,
                    targetValue = 360f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 900, easing = LinearEasing),
                        repeatMode = RepeatMode.Restart
                    ),
                    label = "kilo_spin_angle"
                )

                Surface(
                    shape = ProviderCardShape,
                    color = scheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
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
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "Rate limit status",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = scheme.onSurface
                                )
                                ProviderStatusLine(
                                    isRateLimited = rateLimit.isRateLimited,
                                    hasRecentError = rateLimit.lastErrorTimestamp > 0 && !rateLimit.isRateLimited
                                )
                            }
                            IconButton(
                                onClick = {
                                    haptics.action()
                                    triggerSync()
                                },
                                enabled = !isSyncing,
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = TnIcons.Refresh,
                                    contentDescription = "Refresh catalog",
                                    tint = scheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .graphicsLayer {
                                            if (isSyncing && !reduceMotion) rotationZ = spinDegrees
                                        }
                                )
                            }
                        }

                        UsageMeter(
                            rateLimit = rateLimit,
                            onRetryReset = {
                                haptics.action()
                                KiloRateLimitTracker.resetRateLimit()
                            }
                        )

                        PrivacyCallout(
                            onOpenDetails = {
                                haptics.selection()
                                onOpenPrivacyNotice()
                            }
                        )
                    }
                }
            }

            // Active Model Summary Card
            if (activeFreeDef != null) {
                item(key = "kilo_active_card") {
                    Surface(
                        shape = ProviderCardShape,
                        color = scheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = activeFreeDef.modelName,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = scheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    ProviderCapabilityChip(
                                        text = "Active",
                                        containerColor = scheme.primaryContainer,
                                        contentColor = scheme.onPrimaryContainer
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = FreeModelCatalog.getContextLabel(activeFreeDef),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = scheme.onSurfaceVariant
                                    )
                                    if (activeFreeDef.supportsTools) {
                                        ProviderCapabilityChip("Tools", scheme.primaryContainer, scheme.onPrimaryContainer)
                                    }
                                    if (activeFreeDef.supportsImages) {
                                        ProviderCapabilityChip("Vision", scheme.tertiaryContainer, scheme.onTertiaryContainer)
                                    }
                                }
                            }
                            TextButton(
                                onClick = {
                                    haptics.selection()
                                    coroutineScope.launch {
                                        listState.animateScrollToItem(4)
                                    }
                                }
                            ) {
                                Text("Change")
                            }
                        }
                    }
                }
            }

            // Search + Capability Filter Chips
            item(key = "kilo_search_and_filters") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ProviderGlassSearchBar(
                        query = searchQuery,
                        onQueryChange = { searchQuery = it },
                        placeholder = "Search free models"
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FreeModelFilter.entries.forEach { filter ->
                            val selected = filter in activeFilters
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    haptics.selection()
                                    activeFilters = if (selected) activeFilters - filter else activeFilters + filter
                                },
                                label = { Text(filter.label, style = MaterialTheme.typography.labelMedium) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = scheme.primaryContainer,
                                    selectedLabelColor = scheme.onPrimaryContainer
                                )
                            )
                        }
                    }
                }
            }

            // Models List Header + Inset Grouped Model List
            item(key = "kilo_models_list") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Included models (${filtered.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )

                    when {
                        isSyncing && freeModels.isEmpty() -> {
                            TabSkeletonColumn(cardCount = 3)
                        }
                        filtered.isEmpty() -> {
                            Surface(
                                shape = ProviderCardShape,
                                color = scheme.surfaceContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "No models match",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = scheme.onSurface
                                    )
                                    Text(
                                        text = "Try clearing search or capability filters.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = scheme.onSurfaceVariant
                                    )
                                    TextButton(
                                        onClick = {
                                            searchQuery = ""
                                            activeFilters = emptySet()
                                        }
                                    ) {
                                        Text("Clear filters")
                                    }
                                }
                            }
                        }
                        else -> {
                            Surface(
                                shape = ProviderCardShape,
                                color = scheme.surfaceContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    filtered.forEachIndexed { idx, freeDef ->
                                        val isActive = isFreeModelActive(freeDef, currentModelID)
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    val previousFree = activeFreeDef
                                                    haptics.action()
                                                    llmModelViewModel.loadFreeCloudModel(freeDef)
                                                    coroutineScope.launch {
                                                        val res = snackbarHostState.showSnackbar(
                                                            message = "Using ${freeDef.modelName}",
                                                            actionLabel = if (previousFree != null && previousFree.id != freeDef.id) "Undo" else null,
                                                            duration = SnackbarDuration.Short
                                                        )
                                                        if (res == SnackbarResult.ActionPerformed && previousFree != null) {
                                                            llmModelViewModel.loadFreeCloudModel(previousFree)
                                                        }
                                                    }
                                                }
                                                .padding(horizontal = 16.dp, vertical = 14.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Text(
                                                        text = freeDef.modelName,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                                                        color = scheme.onSurface,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f, fill = false)
                                                    )
                                                    if (isActive) {
                                                        ProviderCapabilityChip(
                                                            text = "Active",
                                                            containerColor = scheme.primaryContainer,
                                                            contentColor = scheme.onPrimaryContainer
                                                        )
                                                    }
                                                }

                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Text(
                                                        text = FreeModelCatalog.getContextLabel(freeDef),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = scheme.onSurfaceVariant
                                                    )
                                                    if (freeDef.supportsTools) {
                                                        ProviderCapabilityChip("Tools", scheme.primaryContainer, scheme.onPrimaryContainer)
                                                    }
                                                    if (freeDef.supportsImages) {
                                                        ProviderCapabilityChip("Vision", scheme.tertiaryContainer, scheme.onTertiaryContainer)
                                                    }
                                                    if (freeDef.supportsThinking) {
                                                        ProviderCapabilityChip("Reasoning", scheme.secondaryContainer, scheme.onSecondaryContainer)
                                                    }
                                                }
                                            }

                                            AnimatedSelectionCheckmark(selected = isActive)
                                        }

                                        if (idx != filtered.lastIndex) {
                                            HorizontalDivider(
                                                modifier = Modifier.padding(start = 16.dp, end = 16.dp),
                                                color = scheme.outlineVariant.copy(alpha = 0.45f)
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
    }
}

@Composable
private fun ProviderGlassSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val backdrop = LocalBackdrop.current

    GlassSurface(
        shape = RoundedCornerShape(percent = 50),
        backdrop = backdrop,
        elevation = GlassElevation.Low,
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = TnIcons.Search,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Box(modifier = Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant.copy(alpha = 0.65f)
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface),
                    cursorBrush = SolidColor(scheme.primary),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = TnIcons.X,
                        contentDescription = "Clear search",
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}
