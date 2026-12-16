package com.bit.activity

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.bit.R
import com.bit.di.AppContainer
import com.bit.data.AppSettingsDataStore
import com.bit.global.DeviceTuner
import com.bit.global.HardwareScanner
import com.bit.models.engine_schema.GgufEngineSchema
import com.bit.models.enums.PathType
import com.bit.models.enums.ProviderType
import com.bit.models.table_schema.Model
import com.bit.models.table_schema.ModelConfig
import com.bit.ui.components.ActionButton
import com.bit.ui.theme.NeuroVerseTheme
import com.bit.ui.theme.maple
import com.bit.worker.DiffusionConfig
import com.bit.worker.DiffusionModelInfo
import com.bit.worker.ModelDataParser
import com.bit.worker.ModelInfo
import com.bit.worker.ModelLoadResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import java.io.File
import com.bit.ui.icons.TnIcons
import androidx.compose.ui.graphics.vector.rememberVectorPainter

class ModelLoadingActivity : ComponentActivity() {
    private val modelParser = ModelDataParser()
    private var loadedEngine: Any? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Check if launched from ModelPickerActivity with a URI or file path
        val pickerUri = intent.getStringExtra(ModelPickerActivity.EXTRA_RESULT_URI)
            ?.let { Uri.parse(it) }
        val pickerFilePath = intent.getStringExtra(ModelPickerActivity.EXTRA_RESULT_FILE_PATH)
            ?: intent.getStringExtra("model_path")
            ?: intent.getStringExtra("model_file_path")
        val pickerMode = intent.getStringExtra(ModelPickerActivity.EXTRA_PICKER_MODE)
        val pickerProjectorUri = intent.getStringExtra(ModelPickerActivity.EXTRA_PROJECTOR_URI)
            ?.let { Uri.parse(it) }
        val autoInstall = intent.getBooleanExtra("auto_install", false)
        val openChat = intent.getBooleanExtra("open_chat", false)

        setContent {
            NeuroVerseTheme {
                ModelLoadingScreen(
                    modelParser = modelParser,
                    initialUri = pickerUri,
                    initialFilePath = pickerFilePath,
                    initialProjectorUri = pickerProjectorUri,
                    initialProviderType = when (pickerMode) {
                        ProviderType.DIFFUSION.name -> ProviderType.DIFFUSION
                        ProviderType.VLM.name -> ProviderType.VLM
                        else -> if (pickerProjectorUri != null) ProviderType.VLM else null
                    },
                    initialAutoInstall = autoInstall,
                    initialOpenChat = openChat,
                    onEngineLoaded = { loadedEngine = it },
                    onClose = { finish() }
                )
            }
        }
    }

    override fun onDestroy() {
        val engine = loadedEngine
        if (engine != null) {
            CoroutineScope(Dispatchers.IO).launch {
                modelParser.unloadModel(engine)
            }
        }
        super.onDestroy()
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ModelLoadingScreen(
    modelParser: ModelDataParser,
    initialUri: Uri? = null,
    initialFilePath: String? = null,
    initialProjectorUri: Uri? = null,
    initialProviderType: ProviderType? = null,
    initialAutoInstall: Boolean = false,
    initialOpenChat: Boolean = false,
    onEngineLoaded: (Any) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    var loadingState by remember { mutableStateOf<LoadingState>(LoadingState.Idle) }
    var installState by remember { mutableStateOf<InstallState>(InstallState.NotInstalled) }
    var currentModel by remember { mutableStateOf<Model?>(null) }
    var selectedUri by remember { mutableStateOf(initialUri) }
    var selectedFilePath by remember { mutableStateOf(initialFilePath) }
    var selectedProjectorUri by remember { mutableStateOf(initialProjectorUri) }
    var resolvedProjectorPath by remember { mutableStateOf<String?>(null) }
    var selectedProviderType by remember { mutableStateOf(initialProviderType) }
    val scope = rememberCoroutineScope()
    val repository = AppContainer.getModelRepository()
    var isProcessing by remember { mutableStateOf(false) }

    fun openChatWithModel(model: Model) {
        scope.launch {
            val appSettings = AppSettingsDataStore(context)
            appSettings.saveLastModelId(model.id)
            context.startActivity(
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                }
            )
            onClose()
        }
    }

    // SAF file picker launcher
    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            com.bit.util.SafAccess.tryTakePersistableReadPermission(context, uri)
            selectedUri = uri
        }
    }

    // Animated blur effect
    val infiniteTransition = rememberInfiniteTransition(label = "blur_animation")
    val blurRadius by infiniteTransition.animateFloat(
        initialValue = 5f,
        targetValue = 16f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "blur_radius"
    )

    // Function to open file picker
    fun openFilePicker() {
        filePickerLauncher.launch(arrayOf("application/octet-stream", "*/*"))
    }

    // Process selected URI
    LaunchedEffect(selectedUri) {
        val uri = selectedUri ?: return@LaunchedEffect

        loadingState = LoadingState.Loading
        scope.launch(Dispatchers.IO) {
            isProcessing = true
            try {
                // Get file info from URI while the picker read grant is active
                val modelName = modelParser.getFileNameFromUri(context, uri)
                val fileSize = modelParser.getFileSizeFromUri(context, uri)
                val hasPersistableGrant = com.bit.util.SafAccess.tryTakePersistableReadPermission(context, uri)
                val shouldCopyModel = com.bit.util.SafAccess.shouldCopyToPrivateStorage(
                    context = context,
                    uri = uri,
                    hasPersistableGrant = hasPersistableGrant,
                    sizeBytes = fileSize
                )

                val effectiveProviderType = when {
                    selectedProviderType == ProviderType.VLM || selectedProjectorUri != null -> ProviderType.VLM
                    selectedProviderType != null -> selectedProviderType!!
                    else -> ProviderType.GGUF
                }

                // Resolve projector URI to local file if non-persistable or Downloads msf:
                val projUri = selectedProjectorUri
                if (projUri != null && projUri.scheme == "content") {
                    val hasProjGrant = com.bit.util.SafAccess.tryTakePersistableReadPermission(context, projUri)
                    val projName = modelParser.getFileNameFromUri(context, projUri)
                    val projSize = modelParser.getFileSizeFromUri(context, projUri)
                    if (com.bit.util.SafAccess.shouldCopyToPrivateStorage(context, projUri, hasProjGrant, projSize)) {
                        runCatching {
                            com.bit.util.SafAccess.copyUriToPrivateFile(context, projUri, projName, subDir = "imported")
                        }.onSuccess { copiedProj ->
                            resolvedProjectorPath = copiedProj.absolutePath
                        }
                    }
                }

                val copiedModelFile = if (shouldCopyModel) {
                    try {
                        com.bit.util.SafAccess.copyUriToPrivateFile(context, uri, modelName, subDir = "imported")
                    } catch (copyErr: Exception) {
                        if (!hasPersistableGrant) {
                            loadingState = LoadingState.Error(
                                "Storage provider did not grant persistent permission and BIT could not copy the model to app storage: ${copyErr.message}"
                            )
                            isProcessing = false
                            return@launch
                        }
                        null
                    }
                } else {
                    null
                }

                val model = if (copiedModelFile != null) {
                    val modelHash = modelParser.checksumSHA256(copiedModelFile.absolutePath)
                    Model(
                        id = modelHash,
                        modelPath = copiedModelFile.absolutePath,
                        modelName = copiedModelFile.name,
                        pathType = PathType.FILE,
                        providerType = effectiveProviderType,
                        fileSize = copiedModelFile.length()
                    )
                } else {
                    // Fast partial hash for deduplication (first 4 MB + metadata)
                    val modelHash = modelParser.checksumSHA256FromUri(context, uri)
                    Model(
                        id = modelHash,
                        modelPath = uri.toString(),  // Store the persisted content:// URI string
                        modelName = modelName,
                        pathType = PathType.CONTENT_URI,
                        providerType = effectiveProviderType,
                        fileSize = fileSize
                    )
                }
                currentModel = model

                // Check if already installed
                val existingModel = repository.getModelById(model.id)
                installState = if (existingModel != null) {
                    InstallState.Installed
                } else {
                    InstallState.NotInstalled
                }

                val result = if (copiedModelFile != null) {
                    modelParser.loadModel(model, null)
                } else {
                    modelParser.loadModelFromUri(context, uri, modelName, null)
                }
                when (result) {
                    is ModelLoadResult.Success -> {
                        onEngineLoaded(result.engine)
                        loadingState = LoadingState.Loaded(result.info)
                    }

                    is ModelLoadResult.Error -> {
                        loadingState = LoadingState.Error(result.message)
                    }
                }
            } catch (e: Exception) {
                loadingState = LoadingState.Error(e.message ?: "Unknown error")
            }
            isProcessing = false
        }
    }

    fun installModel() {
        currentModel?.let { model ->
            scope.launch {
                installState = InstallState.Installing
                try {
                    // Insert model
                    repository.insertModel(model)

                    // Create and insert config based on provider type
                    val config = when (model.providerType) {
                        ProviderType.GGUF -> {
                            // Use hardware-tuned params if enabled
                            val appSettings = AppSettingsDataStore(context)
                            val tuningEnabled = appSettings.hardwareTuningEnabled.firstOrNull() ?: true
                            val loadingParams = if (tuningEnabled) {
                                val perfMode = appSettings.performanceMode.firstOrNull() ?: com.bit.global.PerformanceMode.PERFORMANCE
                                val modelSizeMB = ((model.fileSize ?: 0L) / (1024 * 1024)).toInt()
                                val profile = HardwareScanner.scan(context)
                                DeviceTuner.tune(profile, modelSizeMB, model.modelName, perfMode)
                            } else {
                                com.bit.models.engine_schema.GgufLoadingParams()
                            }
                            val schema = GgufEngineSchema(loadingParams = loadingParams)
                            ModelConfig(
                                modelId = model.id,
                                modelLoadingParams = schema.toLoadingJson(),
                                modelInferenceParams = schema.toInferenceJson()
                            )
                        }

                        ProviderType.DIFFUSION -> {
                            val diffusionConfig = DiffusionConfig()
                            ModelConfig(
                                modelId = model.id,
                                modelLoadingParams = diffusionConfig.toJson(),
                                modelInferenceParams = null
                            )
                        }
                        ProviderType.TTS -> {
                            ModelConfig(
                                modelId = model.id,
                                modelLoadingParams = """{"type":"tts"}""",
                                modelInferenceParams = """{"voice":"0","speed":1.0,"language":"en"}"""
                            )
                        }

                        ProviderType.STT -> {
                            ModelConfig(
                                modelId = model.id,
                                modelLoadingParams = """{"engine":"sherpa-onnx","type":"whisper"}""",
                                modelInferenceParams = "{}"
                            )
                        }

                        ProviderType.VLM -> {
                            val projPathOrUri = resolvedProjectorPath
                                ?: selectedProjectorUri?.toString()
                                ?: "mmproj-Qwen2-VL-2B-Instruct-f16.gguf"
                            val appSettings = AppSettingsDataStore(context)
                            val tuningEnabled = appSettings.hardwareTuningEnabled.firstOrNull() ?: true
                            val loadingParams = if (tuningEnabled) {
                                val perfMode = appSettings.performanceMode.firstOrNull() ?: com.bit.global.PerformanceMode.PERFORMANCE
                                val modelSizeMB = ((model.fileSize ?: 0L) / (1024 * 1024)).toInt()
                                val profile = HardwareScanner.scan(context)
                                DeviceTuner.tune(profile, modelSizeMB, model.modelName, perfMode)
                            } else {
                                com.bit.models.engine_schema.GgufLoadingParams()
                            }
                            val schema = GgufEngineSchema(loadingParams = loadingParams)
                            val loadingJson = org.json.JSONObject(schema.toLoadingJson())
                                .put("type", "vlm")
                                .put("projector", projPathOrUri)
                                .toString()
                            ModelConfig(
                                modelId = model.id,
                                modelLoadingParams = loadingJson,
                                modelInferenceParams = schema.toInferenceJson()
                            )
                        }

                        ProviderType.API -> {
                            ModelConfig(
                                modelId = model.id,
                                modelLoadingParams = "{}",
                                modelInferenceParams = null
                            )
                        }
                    }

                    repository.insertConfig(config)
                    val appSettings = AppSettingsDataStore(context)
                    appSettings.saveLastModelId(model.id)
                    installState = InstallState.Installed
                    if (initialOpenChat) {
                        openChatWithModel(model)
                    }
                } catch (e: Exception) {
                    installState = InstallState.Error(e.message ?: "Installation failed")
                }
            }
        }
    }

    fun uninstallModel() {
        currentModel?.let { model ->
            scope.launch {
                installState = InstallState.Installing
                try {
                    repository.getModelById(model.id)?.let {
                        repository.deleteModel(it)
                    }
                    installState = InstallState.NotInstalled
                } catch (e: Exception) {
                    installState = InstallState.Error(e.message ?: "Uninstall failed")
                }
            }
        }
    }

    // Auto-install trigger
    LaunchedEffect(loadingState) {
        if (loadingState is LoadingState.Loaded && initialAutoInstall && installState == InstallState.NotInstalled) {
            installModel()
        }
    }

    // Process file path from ModelPickerActivity (direct file system path)
    LaunchedEffect(selectedFilePath) {
        val rawPath = selectedFilePath ?: return@LaunchedEffect

        loadingState = LoadingState.Loading
        scope.launch(Dispatchers.IO) {
            isProcessing = true
            try {
                var file = File(rawPath)
                if (!file.canRead()) {
                    val privateModelFile = File(context.getExternalFilesDir("models"), file.name)
                    if (privateModelFile.exists() && privateModelFile.canRead()) {
                        file = privateModelFile
                    }
                }
                val path = file.absolutePath
                val providerType = selectedProviderType ?: ProviderType.GGUF
                val modelHash = modelParser.checksumSHA256(path)

                val pathType = if (file.isDirectory) PathType.DIRECTORY else PathType.FILE
                val model = Model(
                    id = modelHash,
                    modelPath = path,
                    modelName = file.name,
                    pathType = pathType,
                    providerType = providerType,
                    fileSize = if (file.isFile) file.length() else null
                )
                currentModel = model

                val existingModel = repository.getModelById(model.id)
                installState = if (existingModel != null) {
                    InstallState.Installed
                } else {
                    InstallState.NotInstalled
                }

                when (val result = modelParser.loadModel(model, null)) {
                    is ModelLoadResult.Success -> {
                        onEngineLoaded(result.engine)
                        loadingState = LoadingState.Loaded(result.info)
                    }
                    is ModelLoadResult.Error -> {
                        loadingState = LoadingState.Error(result.message)
                    }
                }
            } catch (e: Exception) {
                loadingState = LoadingState.Error(e.message ?: "Unknown error")
            }
            isProcessing = false
        }
    }

    // Auto-launch SAF file picker on first load if no model selected and no file path provided
    LaunchedEffect(Unit) {
        if (selectedUri == null && selectedFilePath == null && loadingState == LoadingState.Idle) {
            openFilePicker()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "Model Loader",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }, actions = {
                    ActionButton(
                        onClickListener = onClose,
                        icon = TnIcons.X,
                        contentDescription = "Close",
                        shape = RoundedCornerShape(12.dp)
                    )
                }, colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            AnimatedContent(
                targetState = loadingState,
                modifier = Modifier.then(
                    if (isProcessing) Modifier.blur(radius = blurRadius.dp) else Modifier
                ),
                transitionSpec = {
                    fadeIn(tween(300)) togetherWith fadeOut(tween(300))
                }, label = "loading_state"
            ) { state ->
                when (state) {
                    is LoadingState.Idle -> EmptyState { openFilePicker() }
                    is LoadingState.Loading -> LoadingStateView()
                    is LoadingState.Loaded -> ModelInfoView(
                        info = state.info,
                        installState = installState,
                        onChangeModel = { openFilePicker() },
                        onInstall = { installModel() },
                        onUninstall = { uninstallModel() },
                        onOpenChat = { currentModel?.let { openChatWithModel(it) } }
                    )

                    is LoadingState.Error -> ErrorStateView(state.message) { openFilePicker() }
                }
            }

            AnimatedVisibility(
                visible = isProcessing,
                enter = fadeIn(animationSpec = tween(300)),
                exit = fadeOut(animationSpec = tween(300))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f))
                )
            }

            AnimatedVisibility(
                visible = isProcessing,
                modifier = Modifier.align(Alignment.Center),
                enter = fadeIn(animationSpec = tween(400)) + scaleIn(
                    initialScale = 0.85f,
                    animationSpec = tween(400, easing = FastOutSlowInEasing)
                ),
                exit = fadeOut(animationSpec = tween(250)) + scaleOut(
                    targetScale = 0.85f,
                    animationSpec = tween(250)
                )
            ) {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = 6.dp,
                    shadowElevation = 8.dp,
                    modifier = Modifier
                        .widthIn(min = 260.dp, max = 320.dp)
                        .padding(24.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(48.dp),
                            color = MaterialTheme.colorScheme.primary,
                            strokeWidth = 4.dp
                        )

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Loading AI Model",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Initializing weights & native engine memory...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyState(onPickModel: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.padding(24.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 2.dp
        ) {
            Column(
                modifier = Modifier.padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(80.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(0.1f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = TnIcons.Sparkles,
                        contentDescription = null,
                        modifier = Modifier.size(40.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "No Model Loaded",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Select a model file to begin",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }

                ActionButton(
                    onClickListener = onPickModel,
                    icon = TnIcons.Upload,
                    contentDescription = "Pick Model",
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.size(64.dp)
                )

                Text(
                    "Tap to browse",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LoadingStateView() {
    Box(
        modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.padding(24.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            Column(
                modifier = Modifier.padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                LoadingIndicator(
                    modifier = Modifier.size(48.dp)
                )
                Text(
                    "Loading Model...",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    "This may take a moment",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ModelInfoView(
    info: ModelInfo,
    installState: InstallState,
    onChangeModel: () -> Unit,
    onInstall: () -> Unit,
    onUninstall: () -> Unit,
    onOpenChat: () -> Unit
) {
    var showDiffusionSettings by remember { mutableStateOf(false) }
    var diffusionConfig by remember {
        mutableStateOf(
            if (info is DiffusionModelInfo) info.modelConfig else DiffusionConfig()
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header Card with Model Icon & Info
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            tonalElevation = 1.dp
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(0.2f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = when (info.providerType) {
                                ProviderType.DIFFUSION -> TnIcons.Photo
                                else -> TnIcons.Sparkles
                            },
                            contentDescription = null,
                            modifier = Modifier.size(32.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            info.name,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                info.architecture,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(0.7f)
                            )

                            // Model type badge
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = MaterialTheme.colorScheme.primary.copy(0.2f)
                            ) {
                                Text(
                                    text = when (info.providerType) {
                                        ProviderType.GGUF -> "TEXT"
                                        ProviderType.DIFFUSION -> "IMAGE"
                                        else -> "OTHER"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(
                                        horizontal = 6.dp, vertical = 2.dp
                                    ),
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    ActionButton(
                        onClickListener = onChangeModel,
                        icon = TnIcons.Refresh,
                        contentDescription = "Change Model",
                        shape = RoundedCornerShape(12.dp)
                    )
                }

                // Installation Status Badge
                Spacer(modifier = Modifier.height(16.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.onPrimaryContainer.copy(0.1f))
                Spacer(modifier = Modifier.height(16.dp))

                AnimatedContent(
                    targetState = installState, label = "install_state", transitionSpec = {
                        (fadeIn() + scaleIn()) togetherWith (fadeOut() + scaleOut())
                    }) { state ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            when (state) {
                                InstallState.Installed -> {
                                    Icon(
                                        TnIcons.CircleCheck,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(24.dp)
                                    )
                                    Column {
                                        Text(
                                            "Installed",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                        Text(
                                            "Ready to use",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(
                                                0.6f
                                            )
                                        )
                                    }
                                }

                                InstallState.Installing -> {
                                    LoadingIndicator(
                                        modifier = Modifier.size(24.dp)
                                    )
                                    Text(
                                        "Processing...",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Medium
                                    )
                                }

                                InstallState.NotInstalled -> {
                                    Icon(
                                        TnIcons.Download,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer.copy(
                                            0.6f
                                        ),
                                        modifier = Modifier.size(24.dp)
                                    )
                                    Column {
                                        Text(
                                            "Not Installed",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                        Text(
                                            "Add to database",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(
                                                0.6f
                                            )
                                        )
                                    }
                                }

                                is InstallState.Error -> {
                                    Text(
                                        "Error: ${state.message}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }

                        // Action Buttons Row
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            // Settings button for Diffusion models
                            if (info is DiffusionModelInfo && state == InstallState.Installed) {
                                ActionButton(
                                    onClickListener = { showDiffusionSettings = true },
                                    icon = TnIcons.Settings,
                                    contentDescription = "Configure",
                                    shape = RoundedCornerShape(12.dp)
                                )
                            }

                            // Chat button when installed
                            if (state == InstallState.Installed) {
                                ActionButton(
                                    onClickListener = onOpenChat,
                                    icon = TnIcons.Sparkles,
                                    contentDescription = "Chat",
                                    shape = RoundedCornerShape(12.dp)
                                )
                            }

                            // Install/Uninstall button
                            if (state != InstallState.Installing) {
                                ActionButton(
                                    onClickListener = {
                                        when (state) {
                                            InstallState.NotInstalled -> onInstall()
                                            InstallState.Installed -> onUninstall()
                                            else -> {}
                                        }
                                    }, icon = when (state) {
                                        InstallState.NotInstalled -> TnIcons.Download
                                        InstallState.Installed -> TnIcons.Trash
                                        else -> TnIcons.Download
                                    }, contentDescription = when (state) {
                                        InstallState.NotInstalled -> "Install"
                                        InstallState.Installed -> "Uninstall"
                                        else -> "Action"
                                    }, shape = RoundedCornerShape(12.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Description Section
        if (info.description.isNotEmpty()) {
            InfoSection(title = "Description") {
                InfoCard {
                    Text(
                        info.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        // Parameters Section
        if (info.parameters.isNotEmpty()) {
            InfoSection(
                title = when (info.providerType) {
                    ProviderType.DIFFUSION -> "Model Configuration"
                    else -> "Model Parameters"
                }
            ) {
                InfoCard {
                    info.parameters.entries.forEachIndexed { index, (key, value) ->
                        InfoRow(key, value)
                        if (index < info.parameters.size - 1) {
                            Spacer(modifier = Modifier.height(8.dp))
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.onSurface.copy(0.08f),
                                thickness = 1.dp
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                    }
                }
            }
        }

        // Additional Info Section (Vocabulary for GGUF, Model Info for Diffusion)
        info.additionalInfo?.let { additionalData ->
            if (additionalData.isNotEmpty()) {
                InfoSection(
                    title = when (info.providerType) {
                        ProviderType.DIFFUSION -> "Additional Info"
                        else -> "Vocabulary Info"
                    }
                ) {
                    InfoCard {
                        additionalData.entries.forEachIndexed { index, (key, value) ->
                            InfoRow(key, value)
                            if (index < additionalData.size - 1) {
                                Spacer(modifier = Modifier.height(8.dp))
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.onSurface.copy(0.08f),
                                    thickness = 1.dp
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }

    // Diffusion Settings Dialog
    if (showDiffusionSettings && info is DiffusionModelInfo) {
        DiffusionConfigDialog(
            config = diffusionConfig,
            onDismiss = { showDiffusionSettings = false },
            onSave = { newConfig ->
                diffusionConfig = newConfig
                // TODO: Save to database
                showDiffusionSettings = false
            })
    }
}

@Composable
private fun DiffusionConfigDialog(
    config: DiffusionConfig, onDismiss: () -> Unit, onSave: (DiffusionConfig) -> Unit
) {
    var runOnCpu by remember { mutableStateOf(config.runOnCpu) }
    var useCpuClip by remember { mutableStateOf(config.useCpuClip) }
    var safetyMode by remember { mutableStateOf(config.safetyMode) }
    var isPony by remember { mutableStateOf(config.isPony) }
    var textEmbeddingSize by remember { mutableStateOf(config.textEmbeddingSize) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                "Diffusion Model Settings",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 4.dp)
            ) {
                // Backend Section
                Text(
                    "Backend Configuration",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )

                SettingRow(
                    label = "Run on CPU",
                    description = "Use CPU instead of NPU/GPU",
                    checked = runOnCpu,
                    onCheckedChange = { runOnCpu = it })

                SettingRow(
                    label = "CPU CLIP",
                    description = "Use CPU for CLIP model",
                    checked = useCpuClip,
                    onCheckedChange = { useCpuClip = it })

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                // Model Variant Section
                Text(
                    "Model Variant",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )

                SettingRow(
                    label = "Pony Diffusion",
                    description = "Enable Pony v6 specific optimizations",
                    checked = isPony,
                    onCheckedChange = { isPony = it })

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                // Safety Section
                Text(
                    "Safety & Filtering",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )

                SettingRow(
                    label = "Safety Filter",
                    description = "Enable content safety checker",
                    checked = safetyMode,
                    onCheckedChange = { safetyMode = it })

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                // Text Embedding Size
                Text(
                    "Advanced",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column {
                        Text(
                            "Text Embedding Size",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            "Current: $textEmbeddingSize",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = textEmbeddingSize == 768,
                            onClick = { textEmbeddingSize = 768 },
                            label = { Text("768") })
                        FilterChip(
                            selected = textEmbeddingSize == 1024,
                            onClick = { textEmbeddingSize = 1024 },
                            label = { Text("1024") })
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        config.copy(
                            runOnCpu = runOnCpu,
                            useCpuClip = useCpuClip,
                            safetyMode = safetyMode,
                            isPony = isPony,
                            textEmbeddingSize = textEmbeddingSize
                        )
                    )
                }
            ) {
                Text("Save Changes")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
        shape = RoundedCornerShape(28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 6.dp
    )
}

@Composable
private fun SettingRow(
    label: String, description: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium
            )
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        com.bit.ui.components.BitSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
private fun ErrorStateView(message: String, onRetry: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.padding(24.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.errorContainer
        ) {
            Column(
                modifier = Modifier.padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    "Error Loading Model",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
                Text(
                    message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer.copy(0.8f),
                    textAlign = TextAlign.Center
                )

                ActionButton(
                    onClickListener = onRetry,
                    icon = TnIcons.Refresh,
                    contentDescription = "Try Another Model",
                    shape = RoundedCornerShape(12.dp)
                )
            }
        }
    }
}

@Composable
private fun InfoSection(
    title: String, content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        content()
    }
}

@Composable
private fun InfoCard(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(
            modifier = Modifier.padding(16.dp)
        ) {
            content()
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1.2f)
        )
        Spacer(Modifier.width(16.dp))
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f)
        )
    }
}

sealed class LoadingState {
    data object Idle : LoadingState()
    data object Loading : LoadingState()
    data class Loaded(val info: ModelInfo) : LoadingState()
    data class Error(val message: String) : LoadingState()
}

sealed class InstallState {
    data object NotInstalled : InstallState()
    data object Installing : InstallState()
    data object Installed : InstallState()
    data class Error(val message: String) : InstallState()
}
