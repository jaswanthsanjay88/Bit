package com.bit.ui.screen.model_store

import android.content.Context
import androidx.compose.animation.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bit.api.free.FreeModelCatalog
import com.bit.api.free.FreeModelDefinition
import com.bit.api.free.KiloRateLimitTracker
import com.bit.api.free.RateLimitInfo
import com.bit.data.ProviderKeyStore
import com.bit.models.enums.PathType
import com.bit.models.enums.ProviderType
import com.bit.models.table_schema.Model
import com.bit.models.table_schema.ModelConfig
import com.bit.ui.icons.TnIcons
import com.bit.viewmodel.ModelStoreViewModel
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProvidersTab(
    viewModel: ModelStoreViewModel,
    llmModelViewModel: com.bit.viewmodel.LLMModelViewModel
) {
    var selectedProvider by remember { mutableStateOf<String?>(null) }
    var showAddEditSheet by remember { mutableStateOf(false) }
    var sheetPreset by remember { mutableStateOf<String?>("OpenAI") }
    var showPrivacyNoticeSheet by remember { mutableStateOf(false) }

    AnimatedContent(
        targetState = selectedProvider,
        transitionSpec = {
            if (targetState != null) {
                slideInHorizontally { it } + fadeIn() togetherWith slideOutHorizontally { -it } + fadeOut()
            } else {
                slideInHorizontally { -it } + fadeIn() togetherWith slideOutHorizontally { it } + fadeOut()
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
            presetName = sheetPreset ?: "Custom",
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
    onSelectProvider: (String) -> Unit,
    onOpenAddSheet: (String) -> Unit,
    onOpenPrivacyNotice: () -> Unit
) {
    val haptics = com.bit.ui.theme.LocalBitHaptics.current
    val installedModels by viewModel.installedModels.collectAsState()
    val freeModels by FreeModelCatalog.modelsFlow.collectAsState()
    val rateLimit by KiloRateLimitTracker.rateLimitState.collectAsState()

    val allAvailableProviders = remember {
        listOf(
            "Google Gemini",
            "OpenAI",
            "Anthropic Claude",
            "DeepSeek",
            "OpenRouter",
            "Ollama",
            "Custom API"
        )
    }

    fun isConfigured(provider: String): Boolean {
        val cleanName = provider.lowercase(Locale.US).replace(" ", "-")
        return installedModels.any { it.providerType == ProviderType.API && it.id.startsWith("api-$cleanName") }
    }

    fun getActiveModelName(provider: String): String? {
        val cleanName = provider.lowercase(Locale.US).replace(" ", "-")
        val model = installedModels.firstOrNull { it.providerType == ProviderType.API && it.id.startsWith("api-$cleanName") && it.isActive }
        return model?.modelName
    }

    val configuredProviders = remember(installedModels) {
        allAvailableProviders.filter { isConfigured(it) }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .padding(bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Section 1: Community Gateway
            Text(
                text = "Cloud & Remote Providers",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            // Bit Free (Kilo) Compact Row
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                border = androidx.compose.foundation.BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable {
                        haptics.selection()
                        onSelectProvider("Bit Free (Kilo)")
                    }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Header Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                                modifier = Modifier.size(38.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = TnIcons.Sparkles,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "Bit Free (Kilo)",
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                                    ) {
                                        Text(
                                            text = "Free",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    // Status Dot (Green / Amber / Red)
                                    val warnColor = com.bit.ui.theme.AppleTokens.warning
                                    val errColor = MaterialTheme.colorScheme.error
                                    val okColor = com.bit.ui.theme.AppleTokens.success
                                    Canvas(modifier = Modifier.size(8.dp)) {
                                        val dotColor = when {
                                            rateLimit.isRateLimited -> warnColor
                                            rateLimit.lastErrorTimestamp > 0 && !rateLimit.isRateLimited -> errColor
                                            else -> okColor
                                        }
                                        drawCircle(color = dotColor)
                                    }
                                }
                                Text(
                                    text = "${freeModels.size} models · Community gateway",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Icon(
                            imageVector = TnIcons.ChevronRight,
                            contentDescription = "View Models",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    // Notice with Info Icon
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                haptics.selection()
                                onOpenPrivacyNotice()
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = TnIcons.InfoCircle,
                                contentDescription = "Privacy Information",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "Community gateway: your messages are sent to a third party.",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = TnIcons.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }

                    // Rate-limit progress bar
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LinearProgressIndicator(
                            progress = { rateLimit.progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = if (rateLimit.isRateLimited) Color(0xFFFF9800) else MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = rateLimit.formattedStatus,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (rateLimit.isRateLimited) {
                                Text(
                                    text = "Retry",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.clickable {
                                        haptics.action()
                                        KiloRateLimitTracker.resetRateLimit()
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // Section 2: Your Providers
            Text(
                text = "Your Providers",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            if (configuredProviders.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "No custom providers yet",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // Horizontal Preset Chips
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(vertical = 4.dp)
                    ) {
                        items(listOf("Gemini", "OpenAI", "Claude", "DeepSeek", "OpenRouter", "Custom")) { preset ->
                            SuggestionChip(
                                onClick = {
                                    haptics.selection()
                                    val fullPreset = when (preset) {
                                        "Gemini" -> "Google Gemini"
                                        "Claude" -> "Anthropic Claude"
                                        "Custom" -> "Custom API"
                                        else -> preset
                                    }
                                    onOpenAddSheet(fullPreset)
                                },
                                label = { Text("+ $preset") },
                                colors = SuggestionChipDefaults.suggestionChipColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                    labelColor = MaterialTheme.colorScheme.onSurface
                                ),
                                border = SuggestionChipDefaults.suggestionChipBorder(
                                    enabled = true,
                                    borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                                )
                            )
                        }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    configuredProviders.forEach { provider ->
                        val activeModel = getActiveModelName(provider)
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (activeModel != null) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                            },
                            border = androidx.compose.foundation.BorderStroke(
                                1.dp,
                                if (activeModel != null) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    haptics.selection()
                                    onSelectProvider(provider)
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            val iconRes = com.bit.ui.components.providerIcon(provider)
                                            if (iconRes != 0) {
                                                Icon(
                                                    painter = androidx.compose.ui.res.painterResource(id = iconRes),
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            } else {
                                                Icon(
                                                    imageVector = TnIcons.Cloud,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }

                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = provider,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = activeModel?.let { "Active: $it" } ?: "Configured (Ready)",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (activeModel != null) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                Icon(
                                    imageVector = TnIcons.ChevronRight,
                                    contentDescription = "Configure",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Extended Floating Action Button (Cleanly positioned above the bottom dock)
        ExtendedFloatingActionButton(
            onClick = {
                haptics.action()
                onOpenAddSheet("OpenAI")
            },
            icon = { Icon(TnIcons.Plus, contentDescription = null, modifier = Modifier.size(18.dp)) },
            text = { Text("Add provider", fontWeight = FontWeight.SemiBold) },
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 4.dp),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 16.dp)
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

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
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
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(26.dp)
                )
                Column {
                    Text(
                        text = "Community Gateway Privacy",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "How Kilo free community gateway works",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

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
                shape = RoundedCornerShape(12.dp)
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
    val haptics = com.bit.ui.theme.LocalBitHaptics.current
    val installedModels by viewModel.installedModels.collectAsState()

    val cleanName = presetName.lowercase(Locale.US).replace(" ", "-")
    val modelId = "api-$cleanName"

    val existingModel = remember(installedModels, modelId) {
        installedModels.firstOrNull { it.id == modelId }
    }

    var selectedPreset by remember { mutableStateOf(presetName) }
    var endpointUrl by remember(selectedPreset, existingModel) {
        mutableStateOf(
            when (selectedPreset) {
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
    var modelName by remember(selectedPreset) {
        mutableStateOf(
            when (selectedPreset) {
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

                // Migrate legacy key to Keystore if needed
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
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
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
                text = if (existingModel != null) "Edit $selectedPreset" else "Connect $selectedPreset",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            // Base URL Field
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedTextField(
                    value = endpointUrl,
                    onValueChange = { endpointUrl = it },
                    label = { Text("Base Endpoint URL") },
                    isError = urlValidation is UrlValidationResult.InvalidScheme || urlValidation is UrlValidationResult.MalformedUrl,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )

                when (val result = urlValidation) {
                    is UrlValidationResult.RequiresConfirmationForLocalHttp -> {
                        Text(
                            text = "Notice: cleartext http:// permitted for local network (${result.host}).",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFFF9800)
                        )
                    }
                    is UrlValidationResult.InvalidScheme -> {
                        Text(
                            text = result.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    is UrlValidationResult.MalformedUrl -> {
                        Text(
                            text = result.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    else -> {}
                }
            }

            // API Key Field (Masked visual transformation + Keystore backed)
            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it },
                label = { Text("API Key / Access Token") },
                placeholder = { Text("sk-…") },
                visualTransformation = if (keyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { keyVisible = !keyVisible }) {
                            Icon(
                                imageVector = if (keyVisible) TnIcons.EyeOff else TnIcons.Eye,
                                contentDescription = if (keyVisible) "Hide Key" else "Show Key",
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
                                contentDescription = "Paste",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            )

            // Model ID Field
            OutlinedTextField(
                value = modelName,
                onValueChange = { modelName = it },
                label = { Text("Default Model Identifier") },
                placeholder = { Text("e.g. gpt-4o-mini") },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            )

            // Test Connection Button
            Button(
                onClick = {
                    isTesting = true
                    testStatus = "Connecting to endpoint..."
                    coroutineScope.launch {
                        try {
                            val models = com.bit.network.ExternalModelApiClient.fetchModels(endpointUrl, apiKey)
                            testSucceeded = true
                            testStatus = "OK: ${models.size} models found"
                        } catch (e: Exception) {
                            testSucceeded = false
                            testStatus = ProviderValidator.mapErrorToUserMessage(e.message)
                        } finally {
                            isTesting = false
                        }
                    }
                },
                enabled = !isTesting && endpointUrl.isNotBlank() && (apiKey.isNotBlank() || selectedPreset == "Ollama"),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isTesting) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Testing…")
                } else {
                    Text("Test Connection")
                }
            }

            testStatus?.let { status ->
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (testSucceeded) Color(0xFF4CAF50).copy(alpha = 0.15f)
                    else MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = status,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (testSucceeded) Color(0xFF2E7D32) else MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            // Save Settings Button
            Button(
                onClick = {
                    haptics.action()
                    coroutineScope.launch {
                        val modelRepo = com.bit.di.AppContainer.getModelRepository()
                        ProviderKeyStore.saveKey(context, modelId, apiKey)

                        val model = Model(
                            id = modelId,
                            modelName = modelName.ifBlank { selectedPreset },
                            modelPath = endpointUrl,
                            pathType = PathType.FILE,
                            providerType = ProviderType.API,
                            fileSize = null,
                            isActive = true
                        )

                        // Do not store plaintext secrets in database JSON
                        val loadingParams = JSONObject().apply {
                            put("endpoint", endpointUrl)
                            put("model", modelName)
                            put("stream", true)
                            put("authHeader", "") // Hardware Keystore stores the key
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
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text("Save Provider", fontWeight = FontWeight.Bold)
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 4. PROVIDER DETAIL SCREEN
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
    val haptics = com.bit.ui.theme.LocalBitHaptics.current
    val installedModels by viewModel.installedModels.collectAsState()
    val cleanName = providerName.lowercase(Locale.US).replace(" ", "-")
    val modelId = "api-$cleanName"

    val existingModel = remember(installedModels, modelId) {
        installedModels.firstOrNull { it.id == modelId }
    }

    var endpointUrl by remember { mutableStateOf("") }
    var currentModelName by remember { mutableStateOf("") }
    var testStatus by remember { mutableStateOf<String?>(null) }
    var isTesting by remember { mutableStateOf(false) }
    var showRemoveDialog by remember { mutableStateOf(false) }
    var availableModels by remember { mutableStateOf<List<String>>(emptyList()) }
    var searchQuery by remember { mutableStateOf("") }

    LaunchedEffect(existingModel) {
        existingModel?.let { model ->
            val config = viewModel.getModelConfig(model.id)
            config?.let { cfg ->
                val json = JSONObject(cfg.modelLoadingParams ?: "{}")
                endpointUrl = json.optString("endpoint", model.modelPath)
                currentModelName = json.optString("model", model.modelName)
            }
            // Fetch live models list if available
            coroutineScope.launch {
                val key = ProviderKeyStore.getKey(context, model.id)
                val list = runCatching {
                    com.bit.network.ExternalModelApiClient.fetchModels(endpointUrl, key)
                }.getOrDefault(emptyList())
                if (list.isNotEmpty()) availableModels = list
            }
        }
    }

    val filteredModels = remember(availableModels, searchQuery, currentModelName) {
        val baseList = if (availableModels.isNotEmpty()) availableModels else listOf(currentModelName)
        if (searchQuery.isBlank()) baseList
        else baseList.filter { it.contains(searchQuery, ignoreCase = true) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
            .padding(bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Top Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(TnIcons.ArrowLeft, contentDescription = "Back")
            }
            Spacer(Modifier.width(8.dp))
            Column {
                Text(
                    text = providerName,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = endpointUrl,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Header Card with Actions
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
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
                        text = "Status: Online • Configured",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF4CAF50)
                    )
                    Text(
                        text = ProviderKeyStore.maskKey(ProviderKeyStore.getKey(context, modelId)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = onEditKey,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Edit Key", style = MaterialTheme.typography.labelSmall)
                    }

                    FilledTonalButton(
                        onClick = {
                            isTesting = true
                            coroutineScope.launch {
                                val key = ProviderKeyStore.getKey(context, modelId)
                                val res = runCatching {
                                    com.bit.network.ExternalModelApiClient.fetchModels(endpointUrl, key)
                                }
                                testStatus = res.fold(
                                    onSuccess = { "OK (${it.size} models)" },
                                    onFailure = { ProviderValidator.mapErrorToUserMessage(it.message) }
                                )
                                isTesting = false
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (isTesting) "Testing…" else "Test", style = MaterialTheme.typography.labelSmall)
                    }

                    Button(
                        onClick = { showRemoveDialog = true },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Remove", style = MaterialTheme.typography.labelSmall)
                    }
                }

                testStatus?.let {
                    Text(text = it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        // Models Section
        Text(
            text = "Models (${filteredModels.size})",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Search models...") },
            trailingIcon = { Icon(TnIcons.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        )

        filteredModels.forEach { mId ->
            val isCurrent = currentModelName.equals(mId, ignoreCase = true)
            val caps = ProviderValidator.classifyModelCapabilities(mId)

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                border = androidx.compose.foundation.BorderStroke(
                    1.dp,
                    if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable {
                        haptics.selection()
                        coroutineScope.launch {
                            val modelRepo = com.bit.di.AppContainer.getModelRepository()
                            val config = modelRepo.getConfigByModelId(modelId) ?: return@launch
                            val json = JSONObject(config.modelLoadingParams ?: "{}")
                            json.put("model", mId)
                            val updatedConfig = config.copy(modelLoadingParams = json.toString())
                            modelRepo.updateConfig(updatedConfig)

                            existingModel?.let { m ->
                                val updatedModel = m.copy(modelName = mId, isActive = true)
                                modelRepo.updateModel(updatedModel)
                                llmModelViewModel.loadModel(updatedModel)
                            }
                            currentModelName = mId

                            if (caps.toolSupport == ToolSupportLevel.UNRELIABLE) {
                                android.widget.Toast.makeText(
                                    context,
                                    "Note: $mId has limited tool support. Coding agent tasks may require manual guidance.",
                                    android.widget.Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = mId,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (isCurrent) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                                ) {
                                    Text(
                                        text = "Default",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }

                        // Badges Row
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            when (caps.toolSupport) {
                                ToolSupportLevel.SUPPORTED -> {
                                    CapabilityBadge(text = "Tools", color = MaterialTheme.colorScheme.primary)
                                }
                                ToolSupportLevel.UNRELIABLE -> {
                                    CapabilityBadge(text = "Tools: unreliable", color = Color(0xFFFF9800))
                                }
                                ToolSupportLevel.UNKNOWN -> {
                                    CapabilityBadge(text = "Tools: unknown", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                ToolSupportLevel.UNSUPPORTED -> {}
                            }

                            if (caps.hasVision) {
                                CapabilityBadge(text = "Vision", color = MaterialTheme.colorScheme.tertiary)
                            }
                            if (caps.hasReasoning) {
                                CapabilityBadge(text = "Reasoning", color = MaterialTheme.colorScheme.secondary)
                            }
                        }
                    }

                    RadioButton(
                        selected = isCurrent,
                        onClick = null
                    )
                }
            }
        }
    }

    if (showRemoveDialog) {
        AlertDialog(
            onDismissRequest = { showRemoveDialog = false },
            title = { Text("Remove $providerName?") },
            text = { Text("This will delete the configuration and remove stored API credentials.") },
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
                    Text("Remove", color = MaterialTheme.colorScheme.error)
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

@Composable
private fun BitFreeDetailView(
    llmModelViewModel: com.bit.viewmodel.LLMModelViewModel,
    onBack: () -> Unit,
    onOpenPrivacyNotice: () -> Unit
) {
    val haptics = com.bit.ui.theme.LocalBitHaptics.current
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val currentModelID by llmModelViewModel.currentModelID.collectAsState()
    val freeModels by FreeModelCatalog.modelsFlow.collectAsState()
    val rateLimit by KiloRateLimitTracker.rateLimitState.collectAsState()
    val isSyncing by FreeModelCatalog.isSyncing.collectAsState()
    var searchQuery by remember { mutableStateOf("") }

    val filtered = remember(freeModels, searchQuery) {
        if (searchQuery.isBlank()) freeModels
        else freeModels.filter { it.modelName.contains(searchQuery, ignoreCase = true) || it.id.contains(searchQuery, ignoreCase = true) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
            .padding(bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(imageVector = TnIcons.ArrowLeft, contentDescription = "Back")
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text(
                    text = "Bit Free (Kilo)",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${freeModels.size} models · Kilo Community Gateway",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Rate Limit Summary Card
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Rate Limit Status",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    IconButton(
                        onClick = {
                            haptics.action()
                            coroutineScope.launch {
                                val res = FreeModelCatalog.syncRemoteFreeModels(context)
                                res.fold(
                                    onSuccess = { count ->
                                        android.widget.Toast.makeText(context, "Synced $count models from Kilo", android.widget.Toast.LENGTH_SHORT).show()
                                    },
                                    onFailure = { err ->
                                        android.widget.Toast.makeText(context, "Sync failed: ${err.message}", android.widget.Toast.LENGTH_SHORT).show()
                                    }
                                )
                            }
                        },
                        enabled = !isSyncing,
                        modifier = Modifier.size(24.dp)
                    ) {
                        if (isSyncing) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 1.8.dp)
                        } else {
                            Icon(imageVector = TnIcons.Refresh, contentDescription = "Refresh", modifier = Modifier.size(16.dp))
                        }
                    }
                }

                LinearProgressIndicator(
                    progress = { rateLimit.progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = if (rateLimit.isRateLimited) Color(0xFFFF9800) else MaterialTheme.colorScheme.primary
                )

                Text(
                    text = rateLimit.formattedStatus,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Search free models...") },
            trailingIcon = { Icon(TnIcons.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        )

        Text(
            text = "Included Models (${filtered.size})",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )

        filtered.forEach { freeDef ->
            val isActive = currentModelID == freeDef.id ||
                currentModelID == "free-${freeDef.id.replace('/', '-').replace(':', '-')}" ||
                currentModelID.equals(freeDef.modelName, ignoreCase = true)

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (isActive) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                border = androidx.compose.foundation.BorderStroke(
                    1.dp,
                    if (isActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable {
                        haptics.selection()
                        llmModelViewModel.loadFreeCloudModel(freeDef)
                        android.widget.Toast.makeText(context, "Activated ${freeDef.modelName}", android.widget.Toast.LENGTH_SHORT).show()
                    }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = freeDef.modelName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (isActive) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                                ) {
                                    Text(
                                        text = "Active",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "${FreeModelCatalog.getContextLabel(freeDef)} · ${freeDef.rateLimitNote}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (freeDef.supportsTools) {
                                CapabilityBadge("Tools", MaterialTheme.colorScheme.primary)
                            }
                            if (freeDef.supportsImages) {
                                CapabilityBadge("Vision", MaterialTheme.colorScheme.tertiary)
                            }
                        }
                    }

                    RadioButton(
                        selected = isActive,
                        onClick = null
                    )
                }
            }
        }
    }
}

@Composable
private fun CapabilityBadge(text: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = color.copy(alpha = 0.12f)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
            color = color,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
        )
    }
}
