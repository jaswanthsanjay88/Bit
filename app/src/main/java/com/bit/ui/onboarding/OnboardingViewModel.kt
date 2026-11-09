package com.bit.ui.onboarding

import android.Manifest
import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bit.data.SetupDataStore
import com.bit.data.TermsDataStore
import com.bit.di.AppContainer
import com.bit.models.data.ModelType
import com.bit.models.enums.ProviderType
import com.bit.service.ModelDownloadService
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

sealed interface OnboardingNavigationEffect {
    data object NavigateToChat : OnboardingNavigationEffect
    data object ExitApp : OnboardingNavigationEffect
}

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    application: Application
) : AndroidViewModel(application) {

    private val setupDataStore = SetupDataStore(application)
    private val termsDataStore = TermsDataStore(application)
    private val systemRepo = AppContainer.getModelRepository()

    private val _uiState = MutableStateFlow(OnboardingUiState())
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

    private val _navEffect = MutableSharedFlow<OnboardingNavigationEffect>()
    val navEffect: SharedFlow<OnboardingNavigationEffect> = _navEffect.asSharedFlow()

    private val targetModelId = "qwen3.5-0.8b-q4km"
    private val sttModelId = "whisper-tiny-stt"
    private val ttsModelId = "piper-amy-tts"

    init {
        detectSystemRam()
        checkInitialPermissions()
        observeDownloadStates()
        checkExistingModels()
        initRecommendedModels()
    }

    private fun detectSystemRam() {
        val context = getApplication<Application>()
        val actManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        actManager?.getMemoryInfo(memInfo)
        val ramGb = memInfo.totalMem / (1024f * 1024f * 1024f)
        val recommendedMode = if (ramGb >= 6.0f) ThinkingMode.BYOK else ThinkingMode.OfflineOnly

        _uiState.update {
            it.copy(
                totalRamGb = ramGb,
                thinkingMode = recommendedMode
            )
        }
    }

    private fun initRecommendedModels() {
        val models = listOf(
            RecommendedModelItem(
                id = "qwen3.5-0.8b-q4km",
                name = "Qwen 3.5 0.8B",
                size = "600 MB",
                desc = "Fast, efficient on-device intelligence."
            ),
            RecommendedModelItem(
                id = "liquid-lfm2-350m",
                name = "Liquid LFM2 350M",
                size = "280 MB",
                desc = "Ultra-compact on-device model."
            ),
            RecommendedModelItem(
                id = "qwen2.5-1.5b-q4km",
                name = "Qwen 2.5 1.5B",
                size = "1.1 GB",
                desc = "High-accuracy reasoning for 8GB+ RAM."
            )
        )
        _uiState.update { it.copy(offlineModels = models) }
    }

    fun checkInitialPermissions() {
        val context = getApplication<Application>()
        val micGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        val notifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val batteryIgnored = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            powerManager?.isIgnoringBatteryOptimizations(context.packageName) ?: true
        } else {
            true
        }

        _uiState.update {
            it.copy(
                micGranted = micGranted,
                notificationsGranted = notifGranted,
                batteryOptimizationIgnored = batteryIgnored
            )
        }
    }

    private fun checkExistingModels() {
        viewModelScope.launch {
            try {
                val installed = systemRepo.getAllModels().first()
                val hasTarget = installed.any { it.id == targetModelId || it.providerType == ProviderType.GGUF }
                if (hasTarget) {
                    _uiState.update { it.copy(modelState = ModelSetupState.Ready) }
                }
            } catch (_: Exception) {}
        }
    }

    private fun observeDownloadStates() {
        viewModelScope.launch {
            ModelDownloadService.downloadStates.collect { states ->
                // Model state
                val modelState = states[targetModelId]
                if (modelState != null) {
                    when (modelState) {
                        is ModelDownloadService.DownloadState.Downloading -> {
                            val speedStr = if (modelState.speedBytesPerSec > 0) {
                                val mb = modelState.speedBytesPerSec / (1024f * 1024f)
                                String.format(java.util.Locale.US, "%.1f MB/s", mb)
                            } else ""
                            val etaStr = if (modelState.etaSeconds > 0) {
                                val mins = modelState.etaSeconds / 60
                                val secs = modelState.etaSeconds % 60
                                if (mins > 0) "${mins}m ${secs}s" else "${secs}s"
                            } else ""

                            _uiState.update {
                                it.copy(
                                    modelState = ModelSetupState.Downloading(
                                        progress = modelState.progress,
                                        speedText = speedStr,
                                        etaText = etaStr
                                    )
                                )
                            }
                        }
                        is ModelDownloadService.DownloadState.Success -> {
                            _uiState.update { it.copy(modelState = ModelSetupState.Ready) }
                        }
                        is ModelDownloadService.DownloadState.Error -> {
                            _uiState.update {
                                it.copy(modelState = ModelSetupState.Failed(modelState.message))
                            }
                        }
                        else -> {}
                    }
                }

                // Essentials (STT & TTS)
                val sttState = states[sttModelId]
                val ttsState = states[ttsModelId]
                val sttProg = (sttState as? ModelDownloadService.DownloadState.Downloading)?.progress ?: 0f
                val ttsProg = (ttsState as? ModelDownloadService.DownloadState.Downloading)?.progress ?: 0f

                _uiState.update {
                    it.copy(
                        sttProgress = sttProg,
                        ttsProgress = ttsProg,
                        essentialsDone = (sttState is ModelDownloadService.DownloadState.Success && ttsState is ModelDownloadService.DownloadState.Success)
                    )
                }
            }
        }
    }

    fun onEvent(event: OnboardingEvent) {
        when (event) {
            is OnboardingEvent.SelectThinkingMode -> {
                _uiState.update { it.copy(thinkingMode = event.mode) }
            }
            is OnboardingEvent.SelectOfflineModel -> {
                _uiState.update { it.copy(selectedOfflineModelId = event.modelId) }
            }
            is OnboardingEvent.StartOfflineModelDownload -> {
                startModelDownload(event.modelId)
            }
            is OnboardingEvent.PrimaryAction -> handlePrimaryAction()
            is OnboardingEvent.SecondaryAction -> handleSecondaryAction()
            is OnboardingEvent.BackPressed -> handleBackPressed()
            is OnboardingEvent.RefreshPermissions -> checkInitialPermissions()
            is OnboardingEvent.UpdateMicPermission -> {
                _uiState.update {
                    it.copy(
                        micGranted = event.granted,
                        micPermanentlyDenied = event.permanentlyDenied
                    )
                }
            }
            is OnboardingEvent.UpdateNotificationsPermission -> {
                _uiState.update {
                    it.copy(
                        notificationsGranted = event.granted,
                        notificationsPermanentlyDenied = event.permanentlyDenied
                    )
                }
            }
            is OnboardingEvent.UpdateBatteryOptimization -> {
                _uiState.update {
                    it.copy(batteryOptimizationIgnored = event.ignored)
                }
            }
        }
    }

    private fun handlePrimaryAction() {
        when (_uiState.value.step) {
            OnboardingStep.ThinkingMode -> {
                startEssentialsDownload()
                _uiState.update { it.copy(step = OnboardingStep.Essentials) }
            }
            OnboardingStep.Essentials -> {
                _uiState.update { it.copy(step = OnboardingStep.ModelSetup) }
            }
            OnboardingStep.ModelSetup -> {
                _uiState.update { it.copy(step = OnboardingStep.Permissions) }
            }
            OnboardingStep.Permissions -> {
                _uiState.update { it.copy(step = OnboardingStep.Done) }
            }
            OnboardingStep.Done -> {
                finishOnboarding()
            }
        }
    }

    private fun handleSecondaryAction() {
        when (_uiState.value.step) {
            OnboardingStep.ThinkingMode -> {}
            OnboardingStep.Essentials -> {
                _uiState.update { it.copy(step = OnboardingStep.ModelSetup) }
            }
            OnboardingStep.ModelSetup -> {
                _uiState.update { it.copy(step = OnboardingStep.Permissions) }
            }
            OnboardingStep.Permissions -> {
                _uiState.update { it.copy(step = OnboardingStep.Done) }
            }
            OnboardingStep.Done -> {
                finishOnboarding()
            }
        }
    }

    private fun handleBackPressed() {
        when (_uiState.value.step) {
            OnboardingStep.Done -> {
                _uiState.update { it.copy(step = OnboardingStep.Permissions) }
            }
            OnboardingStep.Permissions -> {
                _uiState.update { it.copy(step = OnboardingStep.ModelSetup) }
            }
            OnboardingStep.ModelSetup -> {
                _uiState.update { it.copy(step = OnboardingStep.Essentials) }
            }
            OnboardingStep.Essentials -> {
                _uiState.update { it.copy(step = OnboardingStep.ThinkingMode) }
            }
            OnboardingStep.ThinkingMode -> {
                viewModelScope.launch {
                    _navEffect.emit(OnboardingNavigationEffect.ExitApp)
                }
            }
        }
    }

    fun startEssentialsDownload() {
        val context = getApplication<Application>()
        _uiState.update { it.copy(essentialsDownloading = true) }

        // 1. STT: Whisper Tiny
        triggerDownload(
            context = context,
            id = sttModelId,
            name = "Sherpa Whisper Tiny (English STT)",
            fileUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-whisper-tiny.en.tar.bz2",
            projectorUrl = null,
            isZip = false,
            modelType = ModelType.STT.name,
            runOnCpu = true,
            textEmbeddingSize = null
        )

        // 2. TTS: Piper Amy
        triggerDownload(
            context = context,
            id = ttsModelId,
            name = "Piper US Amy (English TTS)",
            fileUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-en_US-amy-low.tar.bz2",
            projectorUrl = null,
            isZip = false,
            modelType = ModelType.TTS.name,
            runOnCpu = true,
            textEmbeddingSize = null
        )

        // 3. Linux workspace: ensure directories exist
        viewModelScope.launch {
            try {
                val workspaceDir = File(context.filesDir, "workspace")
                workspaceDir.mkdirs()
                File(workspaceDir, "files").mkdirs()
                File(workspaceDir, "linux").mkdirs()
                File(workspaceDir, "temp").mkdirs()
            } catch (_: Exception) {}
        }
    }

    fun startModelDownload(modelId: String = targetModelId) {
        val context = getApplication<Application>()
        _uiState.update {
            it.copy(
                modelState = ModelSetupState.Downloading(progress = 0f, speedText = "Starting...")
            )
        }

        when (modelId) {
            "liquid-lfm2-350m" -> triggerDownload(
                context = context,
                id = "liquid-lfm2-350m",
                name = "Liquid LFM2 350M",
                fileUrl = "https://huggingface.co/LiquidCloud/LFM2-350M-GGUF/resolve/main/LFM2-350M-Q4_K_M.gguf",
                projectorUrl = null,
                isZip = false,
                modelType = ModelType.GGUF.name,
                runOnCpu = false,
                textEmbeddingSize = null
            )
            "qwen2.5-1.5b-q4km" -> triggerDownload(
                context = context,
                id = "qwen2.5-1.5b-q4km",
                name = "Qwen 2.5 1.5B",
                fileUrl = "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf",
                projectorUrl = null,
                isZip = false,
                modelType = ModelType.GGUF.name,
                runOnCpu = false,
                textEmbeddingSize = null
            )
            else -> triggerDownload(
                context = context,
                id = targetModelId,
                name = "Qwen 3.5 0.8B",
                fileUrl = "https://huggingface.co/unsloth/Qwen3.5-0.8B-GGUF/resolve/main/Qwen3.5-0.8B-Q4_K_M.gguf",
                projectorUrl = null,
                isZip = false,
                modelType = ModelType.GGUF.name,
                runOnCpu = false,
                textEmbeddingSize = null
            )
        }
    }

    private fun triggerDownload(
        context: Context,
        id: String,
        name: String,
        fileUrl: String,
        projectorUrl: String?,
        isZip: Boolean,
        modelType: String,
        runOnCpu: Boolean,
        textEmbeddingSize: Int?
    ) {
        val intent = Intent(context, ModelDownloadService::class.java).apply {
            action = ModelDownloadService.ACTION_START_DOWNLOAD
            putExtra(ModelDownloadService.EXTRA_MODEL_ID, id)
            putExtra(ModelDownloadService.EXTRA_MODEL_NAME, name)
            putExtra(ModelDownloadService.EXTRA_FILE_URL, fileUrl)
            putExtra(ModelDownloadService.EXTRA_PROJECTOR_URL, projectorUrl)
            putExtra(ModelDownloadService.EXTRA_IS_ZIP, isZip)
            putExtra(ModelDownloadService.EXTRA_MODEL_TYPE, modelType)
            putExtra(ModelDownloadService.EXTRA_RUN_ON_CPU, runOnCpu)
            putExtra(ModelDownloadService.EXTRA_TEXT_EMBEDDING_SIZE, textEmbeddingSize)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
    }

    private fun finishOnboarding() {
        viewModelScope.launch {
            val appSettingsDataStore = com.bit.data.AppSettingsDataStore(getApplication())
            val mode = when (_uiState.value.thinkingMode) {
                ThinkingMode.BYOK -> com.bit.data.AppMode.BOTH
                ThinkingMode.OfflineOnly -> com.bit.data.AppMode.OFFLINE
            }
            appSettingsDataStore.saveAppMode(mode)
            com.bit.api.LlmProviderResolver.currentAppMode = mode
            termsDataStore.acceptTerms()
            setupDataStore.completeSetup()
            _navEffect.emit(OnboardingNavigationEffect.NavigateToChat)
        }
    }
}
