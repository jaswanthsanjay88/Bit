package com.bit.ui.screen.model_store

import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bit.api.ProviderConfig
import com.bit.api.StreamEvent
import com.bit.api.LlmProviderResolver
import com.bit.api.ChatMessage
import com.bit.api.Participant
import com.bit.api.MessageStatus
import com.bit.models.enums.ProviderType
import com.bit.models.table_schema.Model
import com.bit.models.table_schema.ModelConfig
import com.bit.viewmodel.ModelStoreViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.Locale
import com.bit.ui.icons.TnIcons

@Composable
internal fun ProvidersTab(
    viewModel: ModelStoreViewModel,
    llmModelViewModel: com.bit.viewmodel.LLMModelViewModel
) {
    var selectedProvider by remember { mutableStateOf<String?>(null) }

    AnimatedContent(
        targetState = selectedProvider,
        transitionSpec = {
            if (targetState != null) {
                slideInHorizontally { it } + fadeIn() togetherWith slideOutHorizontally { -it } + fadeOut()
            } else {
                slideInHorizontally { -it } + fadeIn() togetherWith slideOutHorizontally { it } + fadeOut()
            }
        },
        label = "provider_navigation"
    ) { provider ->
        if (provider == "Bit Free (Kilo)") {
            KiloProviderDetailView(
                llmModelViewModel = llmModelViewModel,
                onBack = { selectedProvider = null }
            )
        } else if (provider != null) {
            ProviderDetailView(
                providerName = provider,
                viewModel = viewModel,
                llmModelViewModel = llmModelViewModel,
                onBack = { selectedProvider = null }
            )
        } else {
            ProviderListView(
                viewModel = viewModel,
                onSelectProvider = { selectedProvider = it }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProviderListView(
    viewModel: ModelStoreViewModel,
    onSelectProvider: (String) -> Unit
) {
    val haptics = com.bit.ui.theme.LocalBitHaptics.current
    val installedModels by viewModel.installedModels.collectAsState()
    val allAvailableProviders = remember {
        listOf(
            "Google Gemini",
            "OpenAI",
            "Anthropic Claude",
            "DeepSeek",
            "Hugging Face",
            "NVIDIA NIM",
            "Ollama",
            "OpenRouter",
            "Custom API"
        )
    }

    var showAddPicker by remember { mutableStateOf(false) }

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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Cloud & Remote Providers",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold
        )

        // 1. Bit Free (Kilo) Community Gateway Card (Built-in, Active, no key needed)
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    haptics.selection()
                    onSelectProvider("Bit Free (Kilo)")
                },
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
            ),
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = TnIcons.Sparkles,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Column {
                            Text(
                                text = "Bit Free (Kilo)",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Active, no key needed • 10 models",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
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
                Text(
                    text = "Community gateway, data leaves your phone, ~200 req/hour",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                )
            }
        }

        // 2. Active / Configured Custom Providers Only (No unconfigured cards)
        if (configuredProviders.isNotEmpty()) {
            configuredProviders.forEach { provider ->
                val activeModel = getActiveModelName(provider)
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptics.selection()
                            onSelectProvider(provider)
                        },
                    colors = CardDefaults.cardColors(
                        containerColor = if (activeModel != null) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                        }
                    ),
                    border = if (activeModel != null) {
                        androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                    } else null
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            val iconRes = com.bit.ui.components.providerIcon(provider)
                            if (provider.equals("Hugging Face", ignoreCase = true)) {
                                Icon(
                                    imageVector = TnIcons.HuggingFace,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(24.dp)
                                )
                            } else if (iconRes != 0) {
                                Icon(
                                    painter = androidx.compose.ui.res.painterResource(id = iconRes),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(24.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = when (provider) {
                                        "Ollama" -> TnIcons.Terminal
                                        else -> TnIcons.Upload
                                    },
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }

                            Column {
                                Text(
                                    text = provider,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                if (activeModel != null) {
                                    Text(
                                        text = "Active: " + activeModel,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                } else {
                                    Text(
                                        text = "Configured (Inactive)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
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
        } else {
            // 3. Clean Empty State
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "No custom API providers configured yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    Text(
                        text = "Add your API keys to connect Gemini, OpenAI, Claude, DeepSeek, and more.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            }
        }

        // 4. Single + Add Provider Button
        Button(
            onClick = {
                haptics.action()
                showAddPicker = true
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            )
        ) {
            Icon(imageVector = TnIcons.Plus, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(text = "Add Provider", fontWeight = FontWeight.Bold)
        }
    }

    // 5. Add Provider Picker Sheet
    if (showAddPicker) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showAddPicker = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Add Cloud Provider",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Select a provider to connect your API key",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(Modifier.height(4.dp))

                allAvailableProviders.forEach { provider ->
                    Surface(
                        onClick = {
                            haptics.selection()
                            showAddPicker = false
                            onSelectProvider(provider)
                        },
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                val iconRes = com.bit.ui.components.providerIcon(provider)
                                if (provider.equals("Hugging Face", ignoreCase = true)) {
                                    Icon(
                                        imageVector = TnIcons.HuggingFace,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(22.dp)
                                    )
                                } else if (iconRes != 0) {
                                    Icon(
                                        painter = androidx.compose.ui.res.painterResource(id = iconRes),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(22.dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = when (provider) {
                                            "Ollama" -> TnIcons.Terminal
                                            else -> TnIcons.Upload
                                        },
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }

                                Column {
                                    Text(
                                        text = provider,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = when (provider) {
                                            "Google Gemini" -> "Gemini 2.5 Flash, 2.0 Pro, 1.5 Flash"
                                            "OpenAI" -> "GPT-4o, GPT-4o mini, o3-mini"
                                            "Anthropic Claude" -> "Claude 3.7 Sonnet, 3.5 Haiku"
                                            "DeepSeek" -> "DeepSeek-V3, DeepSeek-R1"
                                            "Hugging Face" -> "Gated & open models with HF Token"
                                            "NVIDIA NIM" -> "Llama 3.3, Nemotron, Mistral"
                                            "Ollama" -> "Local desktop / server instances"
                                            "OpenRouter" -> "Unified gateway with 200+ models"
                                            else -> "Any OpenAI-compatible endpoint"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            Icon(
                                imageVector = TnIcons.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun ProviderDetailView(
    providerName: String,
    viewModel: ModelStoreViewModel,
    llmModelViewModel: com.bit.viewmodel.LLMModelViewModel,
    onBack: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val installedModels by viewModel.installedModels.collectAsState()
    val cleanName = providerName.lowercase(Locale.US).replace(" ", "-")
    val modelId = "api-$cleanName"

    val existingModel = remember(installedModels, modelId) {
        installedModels.firstOrNull { it.id == modelId }
    }

    var isEnabled by remember(existingModel) { mutableStateOf(existingModel != null) }
    var isActiveModel by remember(existingModel) { mutableStateOf(existingModel?.isActive ?: true) }

    var endpointUrl by remember(existingModel) {
        mutableStateOf(
            when (providerName) {
                "Google Gemini" -> "https://generativelanguage.googleapis.com/v1beta"
                "OpenAI" -> "https://api.openai.com/v1"
                "Anthropic Claude" -> "https://api.anthropic.com/v1"
                "Nvidia NIM" -> "https://integrate.api.nvidia.com/v1"
                "DeepSeek" -> "https://api.deepseek.com/v1"
                "OpenRouter" -> "https://openrouter.ai/api/v1"
                "Ollama" -> "http://10.0.2.2:11434"
                else -> ""
            }
        )
    }

    var modelName by remember(existingModel) {
        mutableStateOf(
            when (providerName) {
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

    var isImageModel by remember(existingModel) {
        mutableStateOf(
            if (existingModel != null) false else com.bit.api.RemoteImageClient.isImageModelName(modelName)
        )
    }

    var apiKey by remember(existingModel) { mutableStateOf("") }
    var testStatus by remember { mutableStateOf<String?>(null) }
    var isTesting by remember { mutableStateOf(false) }

    var availableModels by remember { mutableStateOf<List<String>>(emptyList()) }
    var isFetchingModels by remember { mutableStateOf(false) }
    var fetchError by remember { mutableStateOf<String?>(null) }
    var modelDropdownExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(existingModel) {
        existingModel?.let { model ->
            val config = viewModel.getModelConfig(model.id)
            config?.let { cfg ->
                val json = JSONObject(cfg.modelLoadingParams ?: "{}")
                val loadedEndpoint = json.optString("endpoint", "")
                val loadedModel = json.optString("model", "")
                val loadedKey = json.optString("authHeader", "")
                val loadedIsImage = json.optBoolean("isImageModel", com.bit.api.RemoteImageClient.isImageModelName(loadedModel))
                if (loadedEndpoint.isNotEmpty()) endpointUrl = loadedEndpoint
                if (loadedModel.isNotEmpty()) {
                    modelName = loadedModel
                    isImageModel = loadedIsImage
                }
                apiKey = loadedKey
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            IconButton(onClick = onBack) {
                Icon(TnIcons.ArrowLeft, contentDescription = "Back")
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "$providerName Settings",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        OutlinedTextField(
            value = endpointUrl,
            onValueChange = {
                endpointUrl = it
                availableModels = emptyList()
                if (it.isNotBlank()) isEnabled = true
            },
            label = { Text("Base Endpoint URL") },
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = apiKey,
            onValueChange = {
                apiKey = it
                availableModels = emptyList()
                if (it.isNotBlank()) isEnabled = true
            },
            label = { Text("API Key / Access Token") },
            modifier = Modifier.fillMaxWidth()
        )

        Button(
            onClick = {
                isFetchingModels = true
                fetchError = null
                coroutineScope.launch {
                    try {
                        val models = com.bit.network.ExternalModelApiClient.fetchModels(endpointUrl, apiKey)
                        if (models.isEmpty()) {
                            fetchError = "No models found"
                        } else {
                            availableModels = models
                            modelDropdownExpanded = true
                        }
                    } catch (e: Exception) {
                        fetchError = e.localizedMessage ?: e.message ?: "Failed to fetch models"
                    } finally {
                        isFetchingModels = false
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = !isFetchingModels && endpointUrl.isNotBlank() && apiKey.isNotBlank(),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary)
        ) {
            if (isFetchingModels) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), color = MaterialTheme.colorScheme.primary)
            } else {
                Text("Fetch Available Models")
            }
        }

        fetchError?.let { err ->
            Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }

        Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = modelName,
                onValueChange = {
                    modelName = it
                    if (it.isNotBlank()) {
                        isEnabled = true
                        isImageModel = com.bit.api.RemoteImageClient.isImageModelName(it)
                    }
                },
                label = { Text("Model ID") },
                modifier = Modifier.fillMaxWidth(),
                trailingIcon = {
                    if (availableModels.isNotEmpty()) {
                        IconButton(onClick = { modelDropdownExpanded = true }) {
                            Text("▼", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            )
            if (availableModels.isNotEmpty()) {
                DropdownMenu(
                    expanded = modelDropdownExpanded,
                    onDismissRequest = { modelDropdownExpanded = false },
                    modifier = Modifier.fillMaxWidth(0.9f).background(MaterialTheme.colorScheme.surface)
                ) {
                    availableModels.forEach { model ->
                        DropdownMenuItem(
                            text = { Text(model, color = MaterialTheme.colorScheme.onSurface) },
                            onClick = {
                                modelName = model
                                isEnabled = true
                                isImageModel = com.bit.api.RemoteImageClient.isImageModelName(model)
                                modelDropdownExpanded = false
                            }
                        )
                    }
                }
            }
        }

        Text(
            text = "Model Purpose",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            FilterChip(
                selected = !isImageModel,
                onClick = { isImageModel = false },
                label = { Text("Chat / Text") }
            )
            FilterChip(
                selected = isImageModel,
                onClick = { isImageModel = true },
                label = { Text("Image Generation") }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Enable Provider")
            Switch(
                checked = isEnabled,
                onCheckedChange = { isEnabled = it }
            )
        }

        if (isEnabled) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Set as Active Model")
                Switch(
                    checked = isActiveModel,
                    onCheckedChange = { isActiveModel = it }
                )
            }
        }

        Button(
            onClick = {
                isTesting = true
                testStatus = "Connecting..."
                coroutineScope.launch {
                    try {
                        if (isImageModel) {
                            val res = com.bit.api.RemoteImageClient.testConnection(
                                endpointUrl = endpointUrl,
                                apiKey = apiKey,
                                modelName = modelName
                            )
                            testStatus = res.fold(
                                onSuccess = { msg -> "Success! $msg" },
                                onFailure = { e -> "Failed: ${e.localizedMessage ?: e.message}" }
                            )
                        } else {
                            val provider = LlmProviderResolver.resolveProvider(endpointUrl, modelName)
                            val config = ProviderConfig(
                                apiKey = apiKey,
                                modelId = modelName,
                                maxContextWindow = 1,
                                thinkingEnabled = false,
                                baseUrl = LlmProviderResolver.cleanBaseUrl(endpointUrl)
                            )
                            val testPrompt = listOf(
                                ChatMessage(
                                    text = "Hello",
                                    participant = Participant.USER,
                                    status = MessageStatus.SUCCESS
                                )
                            )
                            var receivedChunk = false
                            provider.generateResponse(testPrompt, config).collect { event ->
                                if (event is StreamEvent.TextChunk) {
                                    receivedChunk = true
                                } else if (event is StreamEvent.Error) {
                                    throw Exception(event.message)
                                }
                            }
                            testStatus = if (receivedChunk) "Success! Connection OK." else "No response received."
                        }
                    } catch (e: Exception) {
                        testStatus = "Failed: ${e.localizedMessage ?: e.message}"
                    } finally {
                        isTesting = false
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
            enabled = !isTesting
        ) {
            if (isTesting) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), color = MaterialTheme.colorScheme.onSecondary)
            } else {
                Text("Test Connection")
            }
        }

        testStatus?.let { status ->
            Text(
                text = status,
                color = if (status.startsWith("Success")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }

        Button(
            onClick = {
                coroutineScope.launch {
                    val db = com.bit.di.AppContainer.getModelRepository()
                    val shouldSave = isEnabled || (endpointUrl.isNotBlank() && modelName.isNotBlank())
                    if (shouldSave) {
                        val model = Model(
                            id = modelId,
                            modelName = "$modelName ($providerName)",
                            modelPath = endpointUrl.trim(),
                            pathType = com.bit.models.enums.PathType.FILE,
                            providerType = ProviderType.API,
                            fileSize = null,
                            isActive = isActiveModel
                        )
                        db.insertModel(model)

                        val loadingJson = JSONObject().apply {
                            put("endpoint", endpointUrl.trim())
                            put("model", modelName.trim())
                            put("stream", true)
                            put("authHeader", apiKey.trim())
                            put("isImageModel", isImageModel)
                        }.toString()

                        val existingConfig = db.getConfigByModelId(modelId)
                        val config = ModelConfig(
                            id = existingConfig?.id ?: java.util.UUID.randomUUID().toString(),
                            modelId = modelId,
                            modelLoadingParams = loadingJson,
                            modelInferenceParams = existingConfig?.modelInferenceParams ?: "{}"
                        )
                        db.insertConfig(config)

                        if (isActiveModel) {
                            com.bit.data.AppSettingsDataStore(context).saveLastModelId(modelId)
                            llmModelViewModel.loadModel(model)
                        }
                    } else {
                        db.getModelById(modelId)?.let { db.deleteModel(it) }
                        db.getConfigByModelId(modelId)?.let { db.deleteConfig(it) }
                    }

                    // Reload installed models list in Store VM
                    viewModel.loadInstalledModels()
                    onBack()
                }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = !isTesting
        ) {
            Text("Save Settings")
        }
    }
}


@Composable
private fun KiloProviderDetailView(
    llmModelViewModel: com.bit.viewmodel.LLMModelViewModel,
    onBack: () -> Unit
) {
    val haptics = com.bit.ui.theme.LocalBitHaptics.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val currentModelID by llmModelViewModel.currentModelID.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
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
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Active · No key needed · 10 models available",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Community Gateway",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Data leaves your phone and is routed through Kilo free community gateway (~200 req/hour per IP). No sign-up or API key required.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Text(
            text = "Included Models (${com.bit.api.free.FreeModelCatalog.ALL_FREE_MODELS.size})",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )

        com.bit.api.free.FreeModelCatalog.ALL_FREE_MODELS.forEach { freeDef ->
            val isActive = currentModelID == freeDef.id
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        haptics.selection()
                        llmModelViewModel.loadFreeCloudModel(freeDef)
                        android.widget.Toast.makeText(context, "Activated ${freeDef.modelName}", android.widget.Toast.LENGTH_SHORT).show()
                    },
                colors = CardDefaults.cardColors(
                    containerColor = if (isActive) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                ),
                border = if (isActive) androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null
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
                                fontWeight = FontWeight.Bold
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
                        Text(
                            text = "${com.bit.api.free.FreeModelCatalog.getContextLabel(freeDef)} · ${freeDef.rateLimitNote}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(
                        onClick = {
                            haptics.selection()
                            llmModelViewModel.loadFreeCloudModel(freeDef)
                            android.widget.Toast.makeText(context, "Activated ${freeDef.modelName}", android.widget.Toast.LENGTH_SHORT).show()
                        },
                        colors = if (isActive) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                        else ButtonDefaults.filledTonalButtonColors()
                    ) {
                        Text(if (isActive) "Active" else "Select")
                    }
                }
            }
        }
    }
}
