package com.bit.ui.screen.model_config

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import com.bit.ui.theme.Motion
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bit.R
import com.bit.data.AppSettingsDataStore
import com.bit.global.Standards
import com.bit.models.enums.ProviderType
import com.bit.models.table_schema.Model
import com.bit.ui.components.ActionButton
import com.bit.ui.components.ActionTextButton
import com.bit.ui.components.ActionSwitch
import com.bit.viewmodel.ModelConfigEditorViewModel
import com.bit.ui.icons.TnIcons
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.bit.tts.TTSDataStore
import com.bit.tts.TTSSettings
import com.bit.util.VlmPaths
import com.bit.models.ModelContextDefaults
import com.bit.ui.components.ContextBudget
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ModelConfigEditorScreen(
    initialModelId: String? = null,
    onBackClick: () -> Unit,
    viewModel: ModelConfigEditorViewModel = hiltViewModel()
) {
    val models by viewModel.models.collectAsStateWithLifecycle(emptyList())
    val selectedModel by viewModel.selectedModel.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val saveSuccess by viewModel.saveSuccess.collectAsStateWithLifecycle()

    // Track which panel is showing (list or editor)
    var showingEditor by remember { mutableStateOf(!initialModelId.isNullOrBlank()) }

    // Auto-select initial model when passed
    LaunchedEffect(initialModelId, models) {
        if (!initialModelId.isNullOrBlank() && models.isNotEmpty()) {
            val target = models.find { it.id == initialModelId }
            if (target != null) {
                viewModel.selectModel(target)
                showingEditor = true
            }
        }
    }

    // Auto-show editor when model is selected
    LaunchedEffect(selectedModel) {
        if (selectedModel != null) {
            showingEditor = true
        }
    }

    Scaffold(
        topBar = {
            com.bit.ui.components.BitHeaderRow(
                title = if (showingEditor && selectedModel != null) {
                    selectedModel!!.modelName
                } else {
                    "Model Configuration"
                },
                centerTitle = true,
                onBack = {
                    if (showingEditor && initialModelId.isNullOrBlank()) {
                        showingEditor = false
                    } else {
                        onBackClick()
                    }
                },
                backgroundColor = MaterialTheme.colorScheme.background,
                actions = {
                    if (showingEditor && selectedModel != null) {
                        com.bit.ui.components.FloatingGlassCircleButton(
                            icon = TnIcons.DeviceFloppy,
                            contentDescription = "Save",
                            tint = MaterialTheme.colorScheme.primary,
                            onClick = { viewModel.saveConfiguration() }
                        )
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (models.isEmpty()) {
                EmptyModelsState()
            } else {
                // Animated content switching
                AnimatedContent(
                    targetState = showingEditor && selectedModel != null,
                    transitionSpec = {
                        if (targetState) {
                            // Going to editor
                            (slideInHorizontally(
                                initialOffsetX = { (it * 0.25f).toInt() },
                                animationSpec = Motion.entrance()
                            ) + fadeIn(Motion.entrance())) togetherWith
                            (slideOutHorizontally(
                                targetOffsetX = { -(it * 0.12f).toInt() },
                                animationSpec = Motion.exit()
                            ) + fadeOut(Motion.exit()))
                        } else {
                            // Going back to list
                            (slideInHorizontally(
                                initialOffsetX = { -(it * 0.18f).toInt() },
                                animationSpec = Motion.entrance()
                            ) + fadeIn(Motion.entrance())) togetherWith
                            (slideOutHorizontally(
                                targetOffsetX = { (it * 0.22f).toInt() },
                                animationSpec = Motion.exit()
                            ) + fadeOut(Motion.exit()))
                        }.using(SizeTransform(clip = false))
                    },
                    label = "panelSwitch"
                ) { isShowingEditor ->
                    if (isShowingEditor && selectedModel != null) {
                        // Show Editor Panel
                        ConfigEditorPanel(
                            model = selectedModel!!,
                            viewModel = viewModel,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        // Show Model List Panel
                        ModelListPanel(
                            models = models,
                            selectedModel = selectedModel,
                            onModelSelected = { model ->
                                viewModel.selectModel(model)
                                showingEditor = true
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }

            // Loading overlay
            AnimatedVisibility(
                visible = isLoading,
                enter = fadeIn(Motion.entrance()),
                exit = fadeOut(Motion.exit())
            ) {
                LoadingOverlay()
            }

            // Save success message
            AnimatedVisibility(
                visible = saveSuccess,
                enter = fadeIn(Motion.entrance()) + slideInVertically(
                    initialOffsetY = { it },
                    animationSpec = Motion.interactive()
                ),
                exit = fadeOut(Motion.exit()) + slideOutVertically(
                    targetOffsetY = { it },
                    animationSpec = Motion.exit()
                ),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = Standards.SpacingXxl)
            ) {
                SuccessMessage()
            }
        }
    }
}

@Composable
private fun ModelListPanel(
    models: List<Model>,
    selectedModel: Model?,
    onModelSelected: (Model) -> Unit,
    modifier: Modifier = Modifier
) {
    val uniqueModels = remember(models) { models.distinctBy { it.id } }
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
    ) {
        Column {
            Text(
                text = "Models (${uniqueModels.size})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(Standards.SpacingLg)
            )

            LazyColumn(
                contentPadding = PaddingValues(horizontal = Standards.SpacingSm, vertical = Standards.SpacingSm),
                verticalArrangement = Arrangement.spacedBy(Standards.SpacingSm)
            ) {
                items(uniqueModels, key = { it.id }) { model ->
                    ModelListItem(
                        model = model,
                        isSelected = selectedModel?.id == model.id,
                        onClick = { onModelSelected(model) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ModelListItem(
    model: Model,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val backgroundColor by animateColorAsState(
        targetValue = if (isSelected) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        animationSpec = Motion.state(),
        label = "itemBg"
    )

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(Standards.RadiusLg),
        color = backgroundColor,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .padding(Standards.SpacingMd)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Standards.SpacingMd),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = when (model.providerType) {
                    ProviderType.GGUF -> TnIcons.FileText
                    ProviderType.DIFFUSION -> TnIcons.Photo
                    else -> TnIcons.Database
                },
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = if (isSelected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            )

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = model.modelName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1
                )
                Text(
                    text = model.providerType.name,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (model.isActive) {
                Icon(
                    imageVector = TnIcons.CircleCheck,
                    contentDescription = "Active",
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
internal fun ConfigEditorPanel(
    model: Model,
    viewModel: ModelConfigEditorViewModel,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .navigationBarsPadding()
            .padding(horizontal = Standards.SpacingLg)
            .padding(top = Standards.SpacingMd)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = model.modelName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${model.providerType.name} Model Configuration",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(Standards.SpacingMd))

        // Config content based on model type
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(Standards.SpacingLg)
        ) {
            item {
                when (model.providerType) {
                    ProviderType.GGUF, ProviderType.VLM -> GgufConfigEditor(viewModel, model)
                    ProviderType.DIFFUSION -> DiffusionConfigEditor(viewModel)
                    ProviderType.STT -> SttConfigEditor(model)
                    ProviderType.TTS -> TtsConfigEditor(model)
                    ProviderType.API -> ApiConfigEditor(viewModel, model)
                }
            }
            
            item {
                Spacer(modifier = Modifier.height(Standards.SpacingSm))
                Button(
                    onClick = { viewModel.saveConfiguration() },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(Standards.RadiusLg),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Icon(
                        imageVector = TnIcons.DeviceFloppy,
                        contentDescription = "Save",
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Save Configuration",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.height(Standards.SpacingLg))
            }
        }
    }
}

@Composable
internal fun GgufConfigEditor(viewModel: ModelConfigEditorViewModel, model: Model) {
    val ggufConfig by viewModel.ggufConfig.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val hardwareTuningEnabled by remember {
        AppSettingsDataStore(context).hardwareTuningEnabled
    }.collectAsStateWithLifecycle(initialValue = true)

    val loadingLocked = hardwareTuningEnabled

    val physicalCores = remember {
        try {
            val text = java.io.File("/sys/devices/system/cpu/present").readText().trim()
            val parts = text.split("-")
            if (parts.size == 2) parts[1].toInt() + 1 else Runtime.getRuntime().availableProcessors()
        } catch (_: Exception) {
            Runtime.getRuntime().availableProcessors()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(Standards.SpacingLg)) {
        ConfigSection("Vision Projector (mmproj)") {
            val projectorPath by viewModel.projectorPath.collectAsStateWithLifecycle()
            val configScope = rememberCoroutineScope()

            val projectorPickerLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri != null) {
                    val hasPersistable = com.bit.util.SafAccess.tryTakePersistableReadPermission(context, uri)
                    val (projName, projSize) = runCatching { queryFileInfo(context, uri) }.getOrDefault("mmproj.gguf" to 0L)
                    if (com.bit.util.SafAccess.shouldCopyToPrivateStorage(context, uri, hasPersistable, projSize)) {
                        configScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                            val copied = runCatching {
                                com.bit.util.SafAccess.copyUriToPrivateFile(context, uri, projName, subDir = "imported")
                            }.getOrNull()
                            if (copied != null) {
                                viewModel.attachProjector(copied.absolutePath)
                            } else if (hasPersistable) {
                                viewModel.attachProjector(uri.toString())
                            }
                        }
                    } else {
                        viewModel.attachProjector(uri.toString())
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(Standards.RadiusLg),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(Standards.SpacingMd),
                    verticalArrangement = Arrangement.spacedBy(Standards.SpacingSm)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(Standards.SpacingSm),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = if (!projectorPath.isNullOrBlank()) TnIcons.Eye else TnIcons.Photo,
                                contentDescription = null,
                                tint = if (!projectorPath.isNullOrBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(24.dp)
                            )
                            Column {
                                Text(
                                    text = if (!projectorPath.isNullOrBlank()) "Vision Projector Attached (VLM)" else "Text-Only Model",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (!projectorPath.isNullOrBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (!projectorPath.isNullOrBlank())
                                        "Multimodal vision is enabled for image understanding in chat."
                                    else
                                        "Attach an mmproj file to give this local model vision capabilities.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (!projectorPath.isNullOrBlank()) {
                        val displayPath = projectorPath!!
                        val displayName = remember(displayPath) {
                            if (displayPath.startsWith("content://")) {
                                try {
                                    val uri = Uri.parse(displayPath)
                                    val (name, _) = queryFileInfo(context, uri)
                                    name
                                } catch (_: Exception) {
                                    displayPath.substringAfterLast("%2F").substringAfterLast("/")
                                }
                            } else {
                                java.io.File(displayPath).name
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(Standards.RadiusMd),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = Standards.SpacingMd, vertical = Standards.SpacingSm),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = displayPath,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                    )
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    IconButton(
                                        onClick = { projectorPickerLauncher.launch(arrayOf("*/*")) },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            imageVector = TnIcons.Edit,
                                            contentDescription = "Replace projector",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = { viewModel.detachProjector() },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            imageVector = TnIcons.Trash,
                                            contentDescription = "Detach projector",
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        val colocatedProj = remember(model.modelPath) {
                            if (!model.modelPath.startsWith("content://")) {
                                try {
                                    val f = java.io.File(model.modelPath)
                                    VlmPaths.colocatedMmproj(f)
                                } catch (_: Exception) { null }
                            } else null
                        }

                        if (colocatedProj != null) {
                            OutlinedButton(
                                onClick = { viewModel.attachProjector(colocatedProj.absolutePath) },
                                shape = RoundedCornerShape(Standards.RadiusMd),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    imageVector = TnIcons.CircleCheck,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    "Attach Colocated: ${colocatedProj.name}",
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = { projectorPickerLauncher.launch(arrayOf("*/*")) },
                            shape = RoundedCornerShape(Standards.RadiusMd),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = TnIcons.Plus,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Attach mmproj Projector (.gguf)")
                        }
                    }
                }
            }
        }

        ConfigSection("Loading Parameters") {
            AnimatedVisibility(
                visible = loadingLocked,
                enter = Motion.Enter,
                exit = Motion.Exit
            ) {
                Text(
                    text = "Managed by Performance Mode \u2014 disable Hardware Tuning in Settings to edit",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = Standards.SpacingSm)
                )
            }

            IntField(
                label = "Threads",
                value = ggufConfig.loadingParams.threads,
                onValueChange = { viewModel.updateGgufThreads(it) },
                range = 1..physicalCores,
                enabled = !loadingLocked
            )

            ContextPresetsRow(
                currentValue = ggufConfig.loadingParams.ctxSize,
                presets = intArrayOf(2048, 4096, 8192, 16384, 32768),
                onPresetSelect = { viewModel.updateGgufContextSize(it) },
                onAutoDetect = { viewModel.autoDetectGgufContext(model.modelName) },
                enabled = !loadingLocked
            )

            IntField(
                label = "Context Size",
                value = ggufConfig.loadingParams.ctxSize,
                onValueChange = { viewModel.updateGgufContextSize(it) },
                range = 512..32768,
                step = 512,
                description = "Allocated KV cache: ${ContextBudget.compactLabel(ggufConfig.loadingParams.ctxSize)} (${String.format("%,d", ggufConfig.loadingParams.ctxSize)} tokens)",
                enabled = !loadingLocked
            )

            SwitchField(
                label = "Use Memory Mapping (mmap)",
                checked = ggufConfig.loadingParams.useMmap,
                onCheckedChange = { viewModel.updateGgufUseMmap(it) },
                enabled = !loadingLocked
            )

            SwitchField(
                label = "Use Memory Lock (mlock)",
                checked = ggufConfig.loadingParams.useMlock,
                onCheckedChange = { viewModel.updateGgufUseMlock(it) },
                enabled = !loadingLocked
            )

            IntField(
                label = "Batch Size",
                value = ggufConfig.loadingParams.batchSize,
                onValueChange = { viewModel.updateGgufBatchSize(it) },
                range = 128..2048,
                step = 128,
                enabled = !loadingLocked
            )

            SwitchField(
                label = "Flash Attention",
                checked = ggufConfig.loadingParams.flashAttn,
                onCheckedChange = { viewModel.updateGgufFlashAttn(it) },
                description = "Enable flash attention to reduce memory bandwidth usage",
                enabled = !loadingLocked
            )

            SwitchField(
                label = "GPU Acceleration (Vulkan)",
                checked = ggufConfig.loadingParams.gpuAcceleration,
                onCheckedChange = { viewModel.updateGgufGpuAcceleration(it) },
                description = "Offload layers to GPU using Vulkan",
                enabled = !loadingLocked
            )

            SwitchField(
                label = "NPU Acceleration (QNN)",
                checked = ggufConfig.loadingParams.npuAcceleration,
                onCheckedChange = { viewModel.updateGgufNpuAcceleration(it) },
                description = "Offload layers to NPU using Qualcomm Snapdragon QNN",
                enabled = !loadingLocked
            )
        }

        ConfigSection("Inference Parameters") {
            FloatField(
                label = "Temperature",
                value = ggufConfig.inferenceParams.temperature,
                onValueChange = { viewModel.updateGgufTemperature(it) },
                range = 0f..2f,
                step = 0.1f,
                description = "Controls randomness (0.2 = focused, 0.7 = balanced). Hint: lower is better for tool use (default 0.6 in Agent mode)."
            )

            FloatField(
                label = "Repetition Penalty",
                value = ggufConfig.inferenceParams.repeatPenalty,
                onValueChange = { viewModel.updateGgufRepeatPenalty(it) },
                range = 1.0f..2.0f,
                step = 0.05f,
                description = "Penalize repetitive tokens (1.0 = disabled, 1.1 = subtle)"
            )

            IntField(
                label = "Top K",
                value = ggufConfig.inferenceParams.topK,
                onValueChange = { viewModel.updateGgufTopK(it) },
                range = 1..100
            )

            FloatField(
                label = "Top P",
                value = ggufConfig.inferenceParams.topP,
                onValueChange = { viewModel.updateGgufTopP(it) },
                range = 0f..1f,
                step = 0.05f
            )

            FloatField(
                label = "Min P",
                value = ggufConfig.inferenceParams.minP,
                onValueChange = { viewModel.updateGgufMinP(it) },
                range = 0f..1f,
                step = 0.05f
            )

            IntField(
                label = "Max Tokens",
                value = ggufConfig.inferenceParams.maxTokens,
                onValueChange = { viewModel.updateGgufMaxTokens(it) },
                range = 1..4096,
                step = 128
            )

            TextField(
                label = "Custom System Prompt",
                value = ggufConfig.inferenceParams.systemPrompt,
                onValueChange = { viewModel.updateGgufSystemPrompt(it) },
                multiline = true,
                minLines = 2
            )

            IntField(
                label = "Mirostat Mode",
                value = ggufConfig.inferenceParams.mirostat,
                onValueChange = { viewModel.updateGgufMirostat(it) },
                range = 0..2
            )

            if (ggufConfig.inferenceParams.mirostat > 0) {
                FloatField(
                    label = "Mirostat Tau",
                    value = ggufConfig.inferenceParams.mirostatTau,
                    onValueChange = { viewModel.updateGgufMirostatTau(it) },
                    range = 0f..10f,
                    step = 0.5f
                )

                FloatField(
                    label = "Mirostat Eta",
                    value = ggufConfig.inferenceParams.mirostatEta,
                    onValueChange = { viewModel.updateGgufMirostatEta(it) },
                    range = 0f..1f,
                    step = 0.05f
                )
            }
        }
    }
}

@Composable
internal fun DiffusionConfigEditor(viewModel: ModelConfigEditorViewModel) {
    val diffusionConfig by viewModel.diffusionConfig.collectAsStateWithLifecycle()
    val inferenceParams by viewModel.diffusionInferenceParams.collectAsStateWithLifecycle()

    Column(verticalArrangement = Arrangement.spacedBy(Standards.SpacingLg)) {
        ConfigSection("Model Configuration") {
            IntField(
                label = "Text Embedding Size",
                value = diffusionConfig.textEmbeddingSize,
                onValueChange = { viewModel.updateDiffusionEmbeddingSize(it) },
                range = 512..2048,
                step = 256
            )

            SwitchField(
                label = "Run on CPU",
                description = "Use CPU instead of NPU/GPU",
                checked = diffusionConfig.runOnCpu,
                onCheckedChange = { viewModel.updateDiffusionRunOnCpu(it) }
            )

            SwitchField(
                label = "Use CPU CLIP",
                description = "Process CLIP on CPU (MNN)",
                checked = diffusionConfig.useCpuClip,
                onCheckedChange = { viewModel.updateDiffusionUseCpuClip(it) }
            )

            SwitchField(
                label = "Pony v6 Model",
                description = "Enable for Pony Diffusion models",
                checked = diffusionConfig.isPony,
                onCheckedChange = { viewModel.updateDiffusionIsPony(it) }
            )

            SwitchField(
                label = "Safety Mode",
                description = "Enable content filtering",
                checked = diffusionConfig.safetyMode,
                onCheckedChange = { viewModel.updateDiffusionSafetyMode(it) }
            )
        }

        ConfigSection("Inference Parameters") {
            TextField(
                label = "Negative Prompt",
                value = inferenceParams.negativePrompt,
                onValueChange = { viewModel.updateDiffusionNegativePrompt(it) },
                multiline = true,
                minLines = 2
            )

            IntField(
                label = "Steps",
                value = inferenceParams.steps,
                onValueChange = { viewModel.updateDiffusionSteps(it) },
                range = 1..50,
                step = 1,
                description = "Number of denoising steps"
            )

            FloatField(
                label = "CFG Scale",
                value = inferenceParams.cfgScale,
                onValueChange = { viewModel.updateDiffusionCfgScale(it) },
                range = 1f..20f,
                step = 0.5f,
                description = "Classifier-free guidance scale"
            )

            FloatField(
                label = "Denoise Strength",
                value = inferenceParams.denoiseStrength,
                onValueChange = { viewModel.updateDiffusionDenoiseStrength(it) },
                range = 0f..1f,
                step = 0.05f,
                description = "Strength for img2img (0 = original, 1 = full denoise)"
            )

            // Scheduler dropdown
            Column(verticalArrangement = Arrangement.spacedBy(Standards.SpacingSm)) {
                Text(
                    text = "Scheduler",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )

                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(Standards.SpacingSm)
                ) {
                    listOf("dpm", "euler", "euler_a", "ddim", "pndm").forEach { scheduler ->
                        FilterChip(
                            selected = inferenceParams.scheduler == scheduler,
                            onClick = { viewModel.updateDiffusionScheduler(scheduler) },
                            label = {
                                Text(
                                    scheduler.uppercase(),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        )
                    }
                }
            }

            SwitchField(
                label = "Use OpenCL",
                description = "Enable OpenCL acceleration",
                checked = inferenceParams.useOpenCL,
                onCheckedChange = { viewModel.updateDiffusionUseOpenCL(it) }
            )

            SwitchField(
                label = "Show Diffusion Process",
                description = "Display intermediate images during generation",
                checked = inferenceParams.showDiffusionProcess,
                onCheckedChange = { viewModel.updateDiffusionShowProcess(it) }
            )

            if (inferenceParams.showDiffusionProcess) {
                IntField(
                    label = "Show Stride",
                    value = inferenceParams.showDiffusionStride,
                    onValueChange = { viewModel.updateDiffusionShowStride(it) },
                    range = 1..10,
                    step = 1,
                    description = "Show intermediate image every N steps"
                )
            }
        }
    }
}

@Composable
private fun ReadOnlyField(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(Standards.SpacingXs)) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Normal,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
internal fun SttConfigEditor(model: Model) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val appSettings = remember { AppSettingsDataStore(context) }

    val threads by appSettings.sttThreads.collectAsState(initial = 2)
    val language by appSettings.sttLanguage.collectAsState(initial = "auto")
    val keywords by appSettings.sttKeywords.collectAsState(initial = "")
    var keywordsDraft by remember(keywords) { mutableStateOf(keywords) }

    Column(verticalArrangement = Arrangement.spacedBy(Standards.SpacingLg)) {
        ConfigSection("Speech-to-Text Model Details") {
            ReadOnlyField(label = "Model ID", value = model.id)
            ReadOnlyField(label = "Model Path", value = model.modelPath)
            ReadOnlyField(label = "Format/Type", value = "Cactus Whistle (.cact)")
        }

        ConfigSection("Whistle Parameters") {
            IntField(
                label = "Inference Threads",
                value = threads,
                onValueChange = { newThreads ->
                    coroutineScope.launch {
                        appSettings.updateSttThreads(newThreads)
                    }
                },
                range = 1..4,
                description = "Number of CPU threads for Cactus Whistle transcription"
            )

            Spacer(modifier = Modifier.height(Standards.SpacingXs))

            Text(
                text = "Recognition Language",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = "Whistle supports Auto-detect and 7 languages",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Standards.SpacingSm),
                verticalArrangement = Arrangement.spacedBy(Standards.SpacingXs)
            ) {
                com.bit.stt.CactusSttEngine.SUPPORTED_LANGUAGES.forEach { opt ->
                    FilterChip(
                        selected = language == opt.first,
                        onClick = {
                            coroutineScope.launch {
                                appSettings.updateSttLanguage(opt.first)
                            }
                        },
                        label = { Text(opt.second) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(Standards.SpacingXs))

            OutlinedTextField(
                value = keywordsDraft,
                onValueChange = { next ->
                    keywordsDraft = next.take(240)
                    coroutineScope.launch { appSettings.updateSttKeywords(next) }
                },
                label = { Text("Keyword biasing (optional)") },
                placeholder = { Text("Comma-separated names or terms") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
internal fun TtsConfigEditor(model: Model) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val appSettings = remember { AppSettingsDataStore(context) }
    val ttsDataStore = remember { TTSDataStore(context) }

    val loadTTSOnStart by appSettings.loadTTSOnStart.collectAsState(initial = true)
    val ttsSettings by ttsDataStore.settings.collectAsState(initial = TTSSettings())

    Column(verticalArrangement = Arrangement.spacedBy(Standards.SpacingLg)) {
        ConfigSection("Voice Model Details") {
            ReadOnlyField(label = "Model ID", value = model.id)
            ReadOnlyField(label = "Model Path", value = model.modelPath)
            ReadOnlyField(label = "Format/Type", value = "VITS / Piper ONNX")
        }

        ConfigSection("TTS Parameters") {
            SwitchField(
                label = "Load TTS on App Start",
                checked = loadTTSOnStart,
                onCheckedChange = { checked ->
                    coroutineScope.launch {
                        appSettings.updateLoadTTSOnStart(checked)
                    }
                },
                description = "Pre-load voice weights into RAM at startup"
            )

            FloatField(
                label = "Playback Speed",
                value = ttsSettings.speed,
                onValueChange = { newSpeed ->
                    coroutineScope.launch {
                        ttsDataStore.updateSpeed(newSpeed)
                    }
                },
                range = 0.5f..2.0f,
                step = 0.05f,
                description = "Acoustic speech rate multiplier"
            )

            IntField(
                label = "Speaker ID",
                value = ttsSettings.voice.toIntOrNull() ?: 0,
                onValueChange = { newVoice ->
                    coroutineScope.launch {
                        ttsDataStore.updateVoice(newVoice.toString())
                    }
                },
                range = 0..9,
                description = "Synthesizer speaker profile index"
            )
        }
    }
}

@Composable
internal fun ApiConfigEditor(viewModel: ModelConfigEditorViewModel, model: Model) {
    val apiConfig by viewModel.apiConfig.collectAsStateWithLifecycle()

    Column(verticalArrangement = Arrangement.spacedBy(Standards.SpacingLg)) {
        ConfigSection("API Model Details") {
            ReadOnlyField(label = "Database Model ID", value = model.id)
            ReadOnlyField(label = "Model Name", value = model.modelName)
            ReadOnlyField(label = "Type", value = "Remote REST Endpoint")
        }

        ConfigSection("Endpoint & Authentication") {
            TextField(
                label = "Endpoint URL",
                value = apiConfig.endpoint,
                onValueChange = { viewModel.updateApiEndpoint(it) }
            )

            TextField(
                label = "API Model Name/ID (e.g. meta/llama-3.1-8b-instruct)",
                value = apiConfig.model,
                onValueChange = { viewModel.updateApiModel(it) }
            )

            TextField(
                label = "Authorization Token / API Key",
                value = apiConfig.authHeader,
                onValueChange = { viewModel.updateApiAuthHeader(it) }
            )

            SwitchField(
                label = "Enable Streaming",
                checked = apiConfig.stream,
                onCheckedChange = { viewModel.updateApiStream(it) },
                description = "Stream response tokens as they are generated"
            )
        }

        ConfigSection("Context Window & Token Budget") {
            ContextPresetsRow(
                currentValue = apiConfig.contextSize,
                presets = ModelContextDefaults.PRESETS,
                onPresetSelect = { viewModel.updateApiContextSize(it) },
                onAutoDetect = {
                    val targetName = apiConfig.model.ifBlank { model.modelName }
                    viewModel.autoDetectApiContext(targetName)
                }
            )

            IntField(
                label = "Context Window (Tokens)",
                value = apiConfig.contextSize,
                onValueChange = { viewModel.updateApiContextSize(it) },
                range = 4096..1048576,
                step = 4096,
                description = "Provider-visible conversation context budget: ${ContextBudget.compactLabel(apiConfig.contextSize)} (${String.format("%,d", apiConfig.contextSize)} tokens)"
            )
        }

        ConfigSection("Generation & Inference Parameters") {
            IntField(
                label = "Max Output Tokens",
                value = apiConfig.maxTokens,
                onValueChange = { viewModel.updateApiMaxTokens(it) },
                range = 256..16384,
                step = 256,
                description = "Maximum token limit for single generation turn"
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val maxTokenPresets = listOf(1024, 2048, 4096, 8192, 16384)
                maxTokenPresets.forEach { preset ->
                    val isSelected = apiConfig.maxTokens == preset
                    FilterChip(
                        selected = isSelected,
                        onClick = { viewModel.updateApiMaxTokens(preset) },
                        label = {
                            Text(
                                text = "${preset / 1024}K",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        shape = RoundedCornerShape(Standards.RadiusMd),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                        )
                    )
                }
            }

            FloatField(
                label = "Temperature",
                value = apiConfig.temperature,
                onValueChange = { viewModel.updateApiTemperature(it) },
                range = 0.0f..2.0f,
                step = 0.05f,
                description = "Controls randomness (0.2 = focused & deterministic, 0.7 = balanced). Hint: lower is better for tool use (default 0.6 in Agent mode)."
            )

            FloatField(
                label = "Top-P (Nucleus Sampling)",
                value = apiConfig.topP,
                onValueChange = { viewModel.updateApiTopP(it) },
                range = 0.05f..1.0f,
                step = 0.05f,
                description = "Cumulative probability threshold for candidate tokens"
            )

            SwitchField(
                label = "Reasoning / Thinking Mode",
                checked = apiConfig.thinkingEnabled,
                onCheckedChange = { viewModel.updateApiThinkingEnabled(it) },
                description = "Enable chain-of-thought thinking for reasoning models (Claude 3.7, DeepSeek R1, QwQ)"
            )

            if (apiConfig.thinkingEnabled) {
                IntField(
                    label = "Thinking Budget (Tokens)",
                    value = apiConfig.thinkingBudget,
                    onValueChange = { viewModel.updateApiThinkingBudget(it) },
                    range = 1024..32768,
                    step = 1024,
                    description = "Token allotment for intermediate reasoning thoughts"
                )
            }
        }

        ConfigSection("Custom System Prompt Override") {
            TextField(
                label = "Model System Prompt (Optional)",
                value = apiConfig.systemPrompt,
                onValueChange = { viewModel.updateApiSystemPrompt(it) },
                multiline = true,
                minLines = 3
            )
            Text(
                text = "Override the default system prompt for this specific model. Supports runtime variables: {TIME}, {DATE}, {SENT_TIME}, {ACTIVE_MEMORY}.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ContextPresetsRow(
    currentValue: Int,
    presets: IntArray,
    onPresetSelect: (Int) -> Unit,
    onAutoDetect: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val alpha = if (enabled) 1f else 0.5f
    Column(
        modifier = modifier
            .fillMaxWidth()
            .alpha(alpha),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Context Presets",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(
                onClick = { if (enabled) onAutoDetect() },
                enabled = enabled,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Icon(
                    imageVector = TnIcons.Sparkles,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Auto-Detect Default",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            presets.forEach { preset ->
                val isSelected = currentValue == preset
                FilterChip(
                    selected = isSelected,
                    onClick = { if (enabled) onPresetSelect(preset) },
                    enabled = enabled,
                    label = {
                        Text(
                            text = ContextBudget.compactLabel(preset),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                        )
                    },
                    shape = RoundedCornerShape(Standards.RadiusMd),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                    )
                )
            }
        }
    }
}

@Composable
private fun ConfigSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(Standards.SpacingMd)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary
        )

        Surface(
            shape = RoundedCornerShape(Standards.RadiusLg),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
        ) {
            Column(
                modifier = Modifier.padding(Standards.SpacingLg),
                verticalArrangement = Arrangement.spacedBy(Standards.SpacingMd)
            ) {
                content()
            }
        }
    }
}

@Composable
private fun IntField(
    label: String,
    value: Int,
    onValueChange: (Int) -> Unit,
    range: IntRange,
    step: Int = 1,
    description: String? = null,
    enabled: Boolean = true
) {
    val alpha = if (enabled) 1f else 0.5f
    Column(
        modifier = Modifier.alpha(alpha),
        verticalArrangement = Arrangement.spacedBy(Standards.SpacingSm)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                description?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(Standards.RadiusMd),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
            ) {
                Text(
                    text = value.toString(),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = Standards.SpacingMd, vertical = 6.dp)
                )
            }
        }

        com.bit.ui.components.BitSlider(
            value = value.toFloat(),
            onValueChange = { onValueChange(it.toInt()) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = ((range.last - range.first) / step - 1).coerceAtLeast(0),
            enabled = enabled
        )
    }
}

@Composable
private fun FloatField(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    description: String? = null
) {
    Column(verticalArrangement = Arrangement.spacedBy(Standards.SpacingSm)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                description?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(Standards.RadiusMd),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
            ) {
                Text(
                    text = "%.2f".format(value),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = Standards.SpacingMd, vertical = 6.dp)
                )
            }
        }

        com.bit.ui.components.BitSlider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            steps = (((range.endInclusive - range.start) / step).toInt() - 1).coerceAtLeast(0)
        )
    }
}

@Composable
private fun SwitchField(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    description: String? = null,
    enabled: Boolean = true
) {
    val alpha = if (enabled) 1f else 0.5f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(alpha),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            description?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        ActionSwitch(
            checked = checked,
            onCheckedChange = { if (enabled) onCheckedChange(it) },
            enabled = enabled
        )
    }
}

@Composable
private fun TextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    multiline: Boolean = false,
    minLines: Int = 1
) {
    Column(verticalArrangement = Arrangement.spacedBy(Standards.SpacingSm)) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )

        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            minLines = if (multiline) minLines else 1,
            maxLines = if (multiline) 6 else 1,
            shape = RoundedCornerShape(Standards.RadiusMd)
        )
    }
}

@Composable
private fun EmptyModelsState() {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Standards.SpacingLg)
        ) {
            Icon(
                imageVector = TnIcons.Sparkles,
                contentDescription = null,
                modifier = Modifier.size(64.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            )
            Text(
                "No Models Found",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "Add models to configure them",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun EmptySelectionState(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Standards.SpacingMd)
        ) {
            Icon(
                imageVector = TnIcons.Settings,
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            )
            Text(
                "Select a model to configure",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LoadingOverlay() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.8f)),
        contentAlignment = Alignment.Center
    ) {
        LoadingIndicator()
    }
}

@Composable
private fun SuccessMessage() {
    Surface(
        shape = RoundedCornerShape(Standards.RadiusLg),
        color = MaterialTheme.colorScheme.primaryContainer,
        shadowElevation = 8.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = Standards.SpacingMd),
            horizontalArrangement = Arrangement.spacedBy(Standards.SpacingMd),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = TnIcons.CircleCheck,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Text(
                "Configuration saved successfully",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }
}

private fun queryFileInfo(context: Context, uri: Uri): Pair<String, Long> {
    var name = "mmproj"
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
