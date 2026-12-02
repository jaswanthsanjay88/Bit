package com.bit.ui.onboarding

import android.Manifest
import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.bit.data.SetupDataStore
import com.bit.data.TermsDataStore
import com.bit.di.AppContainer
import com.bit.di.ApplicationScope
import com.bit.models.data.ModelType
import com.bit.models.enums.ProviderType
import com.bit.service.ModelDownloadService
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.bit.repo.WorkspaceRepository
import java.io.File
import javax.inject.Inject

sealed interface OnboardingNavigationEffect {
    data object NavigateToChat : OnboardingNavigationEffect
    data object ExitApp : OnboardingNavigationEffect
}

internal object OnboardingWorkspaceProgressStore {
    data class Snapshot(
        val workspaceProgress: Float = 0f,
        val sdkProgress: Float = 0f,
        val gradleProgress: Float = 0f,
        val stageMessage: String = "",
        val error: String? = null
    )

    val snapshot = MutableStateFlow(Snapshot())
    var activeJob: Job? = null
}

internal data class RestorableOnboardingSnapshot(
    val step: OnboardingStep = OnboardingStep.Welcome,
    val thinkingMode: ThinkingMode = ThinkingMode.BYOK,
    val modeLocked: Boolean = false,
    val waitingForWifi: Boolean = false,
    val meteredDecisionMade: Boolean = false,
    val voiceToggleOn: Boolean = true,
    val notificationsToggleOn: Boolean = true,
    val backgroundToggleOn: Boolean = true,
    val selectedOfflineModelId: String = "qwen3.5-0.8b-q4km"
)

internal object OnboardingSavedStateCodec {
    private const val KEY_STEP = "onboarding_step"
    private const val KEY_MODE = "onboarding_mode"
    private const val KEY_MODE_LOCKED = "onboarding_mode_locked"
    private const val KEY_WAITING_WIFI = "onboarding_waiting_wifi"
    private const val KEY_METERED_DECIDED = "onboarding_metered_decided"
    private const val KEY_VOICE_TOGGLE = "onboarding_voice_toggle"
    private const val KEY_NOTIF_TOGGLE = "onboarding_notif_toggle"
    private const val KEY_BG_TOGGLE = "onboarding_bg_toggle"
    private const val KEY_SELECTED_MODEL = "onboarding_selected_model"

    fun restore(handle: SavedStateHandle): RestorableOnboardingSnapshot {
        val step = handle.get<String>(KEY_STEP)
            ?.let { raw -> OnboardingStep.entries.firstOrNull { it.name == raw } }
            ?: OnboardingStep.Welcome
        val mode = handle.get<String>(KEY_MODE)
            ?.let { raw -> ThinkingMode.entries.firstOrNull { it.name == raw } }
            ?: ThinkingMode.BYOK
        return RestorableOnboardingSnapshot(
            step = step,
            thinkingMode = mode,
            modeLocked = handle.get<Boolean>(KEY_MODE_LOCKED) ?: false,
            waitingForWifi = handle.get<Boolean>(KEY_WAITING_WIFI) ?: false,
            meteredDecisionMade = handle.get<Boolean>(KEY_METERED_DECIDED) ?: false,
            voiceToggleOn = handle.get<Boolean>(KEY_VOICE_TOGGLE) ?: true,
            notificationsToggleOn = handle.get<Boolean>(KEY_NOTIF_TOGGLE) ?: true,
            backgroundToggleOn = handle.get<Boolean>(KEY_BG_TOGGLE) ?: true,
            selectedOfflineModelId = handle.get<String>(KEY_SELECTED_MODEL) ?: "qwen3.5-0.8b-q4km"
        )
    }

    fun persist(handle: SavedStateHandle, state: OnboardingUiState) {
        handle[KEY_STEP] = state.step.name
        handle[KEY_MODE] = state.thinkingMode.name
        handle[KEY_MODE_LOCKED] = state.modeLocked
        handle[KEY_WAITING_WIFI] = state.waitingForWifi
        handle[KEY_METERED_DECIDED] = state.meteredDecisionMade
        handle[KEY_VOICE_TOGGLE] = state.voiceToggleOn
        handle[KEY_NOTIF_TOGGLE] = state.notificationsToggleOn
        handle[KEY_BG_TOGGLE] = state.backgroundToggleOn
        handle[KEY_SELECTED_MODEL] = state.selectedOfflineModelId
    }
}

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    application: Application,
    private val workspaceRepository: WorkspaceRepository,
    @param:ApplicationScope private val appScope: CoroutineScope,
    private val savedStateHandle: SavedStateHandle
) : AndroidViewModel(application) {

    private val setupDataStore = SetupDataStore(application)
    private val termsDataStore = TermsDataStore(application)
    private val systemRepo = AppContainer.getModelRepository()
    private val connectivityManager = application.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private val _uiState = MutableStateFlow(initialStateFromSavedHandle())
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

    private val _navEffect = MutableSharedFlow<OnboardingNavigationEffect>()
    val navEffect: SharedFlow<OnboardingNavigationEffect> = _navEffect.asSharedFlow()

    private val targetModelId = "qwen3.5-0.8b-q4km"
    private val sttModelId = "whisper-tiny-stt"
    private val ttsModelId = "piper-amy-tts"
    private var registeredNetworkCallback: ConnectivityManager.NetworkCallback? = null

    init {
        detectSystemRam()
        checkInitialPermissions()
        observeDownloadStates()
        observeWorkspaceStore()
        observeNetworkChanges()
        checkExistingModels()
        checkExistingEssentials()
        initRecommendedModels()
    }

    private fun initialStateFromSavedHandle(): OnboardingUiState {
        val restored = OnboardingSavedStateCodec.restore(savedStateHandle)
        return OnboardingUiState(
            step = restored.step,
            thinkingMode = restored.thinkingMode,
            modeLocked = restored.modeLocked,
            waitingForWifi = restored.waitingForWifi,
            meteredDecisionMade = restored.meteredDecisionMade,
            voiceToggleOn = restored.voiceToggleOn,
            notificationsToggleOn = restored.notificationsToggleOn,
            backgroundToggleOn = restored.backgroundToggleOn,
            selectedOfflineModelId = restored.selectedOfflineModelId
        )
    }

    private fun updateAndPersist(transform: (OnboardingUiState) -> OnboardingUiState) {
        _uiState.update { prev ->
            val next = transform(prev)
            OnboardingSavedStateCodec.persist(savedStateHandle, next)
            next
        }
    }

    private fun detectSystemRam() {
        val context = getApplication<Application>()
        val actManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        actManager?.getMemoryInfo(memInfo)
        val ramGb = memInfo.totalMem / (1024f * 1024f * 1024f)

        _uiState.update {
            it.copy(totalRamGb = ramGb)
        }
    }

    private fun observeWorkspaceStore() {
        viewModelScope.launch {
            OnboardingWorkspaceProgressStore.snapshot.collect { snap ->
                _uiState.update { cur ->
                    val errChanged = snap.error != null && cur.essentialsError == null
                    cur.copy(
                        workspaceProgress = maxOf(cur.workspaceProgress, snap.workspaceProgress),
                        sdkProgress = maxOf(cur.sdkProgress, snap.sdkProgress),
                        gradleProgress = maxOf(cur.gradleProgress, snap.gradleProgress),
                        essentialsStageMessage = snap.stageMessage.ifBlank { cur.essentialsStageMessage },
                        essentialsError = snap.error ?: cur.essentialsError,
                        errorShakeKey = if (errChanged) cur.errorShakeKey + 1 else cur.errorShakeKey
                    )
                }
                checkEssentialsCompletion()
            }
        }
    }

    private fun isNetworkConnected(): Boolean {
        val cm = connectivityManager ?: return true
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun isNetworkMetered(): Boolean {
        val cm = connectivityManager ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return cm.isActiveNetworkMetered
        return !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    private fun observeNetworkChanges() {
        val cm = connectivityManager ?: return
        _uiState.update { it.copy(isMeteredNetwork = isNetworkMetered()) }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                refreshConnectivityState()
            }

            override fun onLost(network: Network) {
                refreshConnectivityState()
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                refreshConnectivityState()
            }
        }
        runCatching {
            cm.registerDefaultNetworkCallback(callback)
            registeredNetworkCallback = callback
        }
    }

    private fun refreshConnectivityState() {
        val metered = isNetworkMetered()
        val connected = isNetworkConnected()
        _uiState.update { it.copy(isMeteredNetwork = metered) }
        val cur = _uiState.value
        if (connected && !metered && cur.waitingForWifi && cur.modeLocked) {
            updateAndPersist {
                it.copy(
                    waitingForWifi = false,
                    essentialsError = null
                )
            }
            beginBackgroundSetupForSelectedMode()
        }
    }

    override fun onCleared() {
        super.onCleared()
        registeredNetworkCallback?.let { cb ->
            runCatching { connectivityManager?.unregisterNetworkCallback(cb) }
        }
        registeredNetworkCallback = null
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

    private fun checkExistingEssentials() {
        val context = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val sttDir = com.bit.global.AppPaths.sttModel(context)
                val sttReady = sttDir.exists() && (sttDir.listFiles()?.isNotEmpty() == true)

                val ttsParentDir = com.bit.global.AppPaths.ttsModel(context)
                val ttsDir = File(ttsParentDir, ttsModelId)
                val ttsReady = (ttsDir.exists() && ttsDir.listFiles()?.isNotEmpty() == true) || 
                               (ttsParentDir.exists() && ttsParentDir.listFiles()?.isNotEmpty() == true)

                val defaultWs = workspaceRepository.getAll().firstOrNull()
                val wsReady = defaultWs != null && workspaceRepository.manager.hasRootfs(defaultWs.root)
                val sdkReady = defaultWs != null && workspaceRepository.isAndroidSdkInstalled(defaultWs.id, 35)

                _uiState.update {
                    it.copy(
                        sttProgress = if (sttReady) 1.0f else it.sttProgress,
                        ttsProgress = if (ttsReady) 1.0f else it.ttsProgress,
                        workspaceProgress = if (wsReady) 1.0f else it.workspaceProgress,
                        sdkProgress = if (sdkReady) 1.0f else it.sdkProgress,
                        gradleProgress = if (sdkReady) 1.0f else it.gradleProgress,
                    )
                }
                checkEssentialsCompletion()
                val cur = _uiState.value
                if (cur.modeLocked && !cur.waitingForWifi && !cur.essentialsDone) {
                    kotlinx.coroutines.withContext(Dispatchers.Main) {
                        beginBackgroundSetupForSelectedMode()
                    }
                }
            } catch (_: Exception) {}
        }
    }

    private fun checkEssentialsCompletion() {
        val s = _uiState.value
        val sttOk = s.sttProgress >= 1f || ModelDownloadService.downloadStates.value[sttModelId] is ModelDownloadService.DownloadState.Success
        val ttsOk = s.ttsProgress >= 1f || ModelDownloadService.downloadStates.value[ttsModelId] is ModelDownloadService.DownloadState.Success

        val allDone = if (s.thinkingMode == ThinkingMode.BYOK) {
            val wsOk = s.workspaceProgress >= 1f
            val sdkOk = s.sdkProgress >= 1f
            sttOk && ttsOk && wsOk && sdkOk
        } else {
            sttOk && ttsOk
        }

        if (allDone) {
            _uiState.update {
                it.copy(
                    essentialsDone = true,
                    essentialsDownloading = false,
                    essentialsStageMessage = "All essentials ready!"
                )
            }
        }
    }

    private fun observeDownloadStates() {
        viewModelScope.launch {
            ModelDownloadService.downloadStates.collect { states ->
                // Model state
                val activeModelId = _uiState.value.selectedOfflineModelId
                val modelState = states[activeModelId] ?: states[targetModelId]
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
                        is ModelDownloadService.DownloadState.Paused -> {
                            _uiState.update {
                                it.copy(modelState = ModelSetupState.Downloading(progress = modelState.progress))
                            }
                        }
                        is ModelDownloadService.DownloadState.Success -> {
                            _uiState.update { it.copy(modelState = ModelSetupState.Ready) }
                        }
                        is ModelDownloadService.DownloadState.Error -> {
                            _uiState.update {
                                it.copy(
                                    modelState = ModelSetupState.Failed(modelState.message),
                                    errorShakeKey = it.errorShakeKey + 1
                                )
                            }
                        }
                        else -> {}
                    }
                }

                // Essentials (STT & TTS)
                val sttState = states[sttModelId]
                val ttsState = states[ttsModelId]
                val currentStt = _uiState.value.sttProgress
                val currentTts = _uiState.value.ttsProgress

                val sttProg = (sttState as? ModelDownloadService.DownloadState.Downloading)?.progress
                    ?: if (sttState is ModelDownloadService.DownloadState.Success) 1f else currentStt
                val ttsProg = (ttsState as? ModelDownloadService.DownloadState.Downloading)?.progress
                    ?: if (ttsState is ModelDownloadService.DownloadState.Success) 1f else currentTts

                val sttErr = (sttState as? ModelDownloadService.DownloadState.Error)?.message
                val ttsErr = (ttsState as? ModelDownloadService.DownloadState.Error)?.message
                val voiceErr = sttErr ?: ttsErr

                _uiState.update {
                    it.copy(
                        sttProgress = sttProg,
                        ttsProgress = ttsProg,
                        essentialsError = voiceErr ?: it.essentialsError,
                        errorShakeKey = if (voiceErr != null && it.essentialsError == null) it.errorShakeKey + 1 else it.errorShakeKey
                    )
                }
                checkEssentialsCompletion()
            }
        }
    }

    fun onEvent(event: OnboardingEvent) {
        when (event) {
            is OnboardingEvent.SelectThinkingMode -> {
                updateAndPersist { it.copy(thinkingMode = event.mode) }
            }
            is OnboardingEvent.SelectOfflineModel -> {
                updateAndPersist { it.copy(selectedOfflineModelId = event.modelId) }
            }
            is OnboardingEvent.StartOfflineModelDownload -> {
                startModelDownload(event.modelId)
            }
            is OnboardingEvent.PrimaryAction -> handlePrimaryAction()
            is OnboardingEvent.SecondaryAction -> handleSecondaryAction()
            is OnboardingEvent.BackPressed -> handleBackPressed()
            is OnboardingEvent.RefreshPermissions -> checkInitialPermissions()
            is OnboardingEvent.ToggleStatusExpanded -> {
                _uiState.update { it.copy(statusCapsuleExpanded = !it.statusCapsuleExpanded) }
            }
            is OnboardingEvent.ToggleTechnicalDetails -> {
                _uiState.update { it.copy(showTechnicalDetails = !it.showTechnicalDetails) }
            }
            is OnboardingEvent.RetryBackgroundSetup -> {
                updateAndPersist { it.copy(essentialsError = null, waitingForWifi = false) }
                OnboardingWorkspaceProgressStore.snapshot.update { it.copy(error = null) }
                beginBackgroundSetupForSelectedMode()
            }
            is OnboardingEvent.WaitForWifi -> {
                pauseOnboardingDownloads()
                updateAndPersist {
                    it.copy(
                        waitingForWifi = true,
                        meteredOfferVisible = false,
                        meteredDecisionMade = true
                    )
                }
            }
            is OnboardingEvent.DownloadNowOnMetered -> {
                updateAndPersist {
                    it.copy(
                        waitingForWifi = false,
                        meteredOfferVisible = false,
                        meteredDecisionMade = true,
                        essentialsError = null
                    )
                }
                beginBackgroundSetupForSelectedMode()
            }
            is OnboardingEvent.SetVoiceToggle -> {
                updateAndPersist { it.copy(voiceToggleOn = event.enabled) }
            }
            is OnboardingEvent.SetNotificationsToggle -> {
                updateAndPersist { it.copy(notificationsToggleOn = event.enabled) }
            }
            is OnboardingEvent.SetBackgroundToggle -> {
                updateAndPersist { it.copy(backgroundToggleOn = event.enabled) }
            }
            is OnboardingEvent.UpdateMicPermission -> {
                _uiState.update {
                    it.copy(
                        micGranted = event.granted,
                        micPermanentlyDenied = event.permanentlyDenied,
                        grantedBurstKey = if (event.granted) it.grantedBurstKey + 1 else it.grantedBurstKey
                    )
                }
            }
            is OnboardingEvent.UpdateNotificationsPermission -> {
                _uiState.update {
                    it.copy(
                        notificationsGranted = event.granted,
                        notificationsPermanentlyDenied = event.permanentlyDenied,
                        grantedBurstKey = if (event.granted) it.grantedBurstKey + 1 else it.grantedBurstKey
                    )
                }
            }
            is OnboardingEvent.UpdateBatteryOptimization -> {
                _uiState.update {
                    it.copy(
                        batteryOptimizationIgnored = event.ignored,
                        grantedBurstKey = if (event.ignored) it.grantedBurstKey + 1 else it.grantedBurstKey
                    )
                }
            }
        }
    }

    private fun handlePrimaryAction() {
        when (_uiState.value.step) {
            OnboardingStep.Welcome -> {
                updateAndPersist { it.copy(step = OnboardingStep.Mode, lastDirection = 1) }
            }
            OnboardingStep.Mode -> {
                val showMetered = isNetworkConnected() && isNetworkMetered() && !_uiState.value.meteredDecisionMade
                updateAndPersist {
                    it.copy(
                        modeLocked = true,
                        step = OnboardingStep.Permissions,
                        lastDirection = 1,
                        meteredOfferVisible = showMetered
                    )
                }
                beginBackgroundSetupForSelectedMode()
            }
            OnboardingStep.Permissions -> {
                updateAndPersist {
                    it.copy(
                        step = OnboardingStep.Done,
                        lastDirection = 1,
                        successMomentKey = it.successMomentKey + 1
                    )
                }
            }
            OnboardingStep.Done -> {
                if (_uiState.value.isChatReadyToOpen) {
                    finishOnboarding()
                }
            }
        }
    }

    private fun handleSecondaryAction() {
        when (_uiState.value.step) {
            OnboardingStep.Permissions -> {
                updateAndPersist {
                    it.copy(
                        step = OnboardingStep.Done,
                        lastDirection = 1,
                        successMomentKey = it.successMomentKey + 1
                    )
                }
            }
            else -> Unit
        }
    }

    private fun handleBackPressed() {
        when (_uiState.value.step) {
            OnboardingStep.Done -> {
                updateAndPersist {
                    it.copy(
                        step = OnboardingStep.Permissions,
                        lastDirection = -1,
                        statusCapsuleExpanded = false
                    )
                }
            }
            OnboardingStep.Permissions -> {
                updateAndPersist {
                    it.copy(
                        step = OnboardingStep.Mode,
                        lastDirection = -1,
                        statusCapsuleExpanded = false
                    )
                }
            }
            OnboardingStep.Mode -> {
                updateAndPersist {
                    it.copy(
                        step = OnboardingStep.Welcome,
                        lastDirection = -1,
                        statusCapsuleExpanded = false
                    )
                }
            }
            OnboardingStep.Welcome -> {
                viewModelScope.launch {
                    _navEffect.emit(OnboardingNavigationEffect.ExitApp)
                }
            }
        }
    }

    private fun beginBackgroundSetupForSelectedMode() {
        if (!isNetworkConnected()) {
            val offlineMsg = "No internet connection"
            OnboardingWorkspaceProgressStore.snapshot.update { it.copy(error = offlineMsg) }
            _uiState.update {
                it.copy(
                    essentialsError = offlineMsg,
                    modelState = if (it.thinkingMode == ThinkingMode.OfflineOnly && it.modelState !is ModelSetupState.Ready) {
                        ModelSetupState.Failed(offlineMsg)
                    } else {
                        it.modelState
                    },
                    errorShakeKey = it.errorShakeKey + 1
                )
            }
            return
        }
        startEssentialsDownload()
        if (_uiState.value.thinkingMode == ThinkingMode.OfflineOnly &&
            _uiState.value.modelState !is ModelSetupState.Ready &&
            _uiState.value.modelState !is ModelSetupState.Downloading
        ) {
            startModelDownload(_uiState.value.selectedOfflineModelId)
        }
    }

    private fun pauseOnboardingDownloads() {
        val context = getApplication<Application>()
        listOf(sttModelId, ttsModelId, _uiState.value.selectedOfflineModelId).forEach { id ->
            val intent = Intent(context, ModelDownloadService::class.java).apply {
                action = ModelDownloadService.ACTION_PAUSE_DOWNLOAD
                putExtra(ModelDownloadService.EXTRA_MODEL_ID, id)
            }
            runCatching { context.startService(intent) }
        }
    }

    fun startEssentialsDownload() {
        val context = getApplication<Application>()
        _uiState.update {
            it.copy(
                essentialsDownloading = true,
                essentialsDone = false,
                essentialsStageMessage = "Starting download..."
            )
        }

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

        // 3. For BYOK mode: Linux rootfs, toolchain (Node, npm, Python, Git), and Android SDK & Gradle
        // Launched on appScope so background provisioning continues cleanly if user enters chat early.
        if (_uiState.value.thinkingMode == ThinkingMode.BYOK &&
            OnboardingWorkspaceProgressStore.activeJob?.isActive != true
        ) {
            OnboardingWorkspaceProgressStore.activeJob = appScope.launch(Dispatchers.IO) {
                try {
                    OnboardingWorkspaceProgressStore.snapshot.update {
                        it.copy(stageMessage = "Initializing Linux workspace...", error = null)
                    }
                    val defaultWs = workspaceRepository.getOrCreateWorkspace()

                    val hasRootfs = workspaceRepository.manager.hasRootfs(defaultWs.root)
                    if (!hasRootfs) {
                        OnboardingWorkspaceProgressStore.snapshot.update {
                            it.copy(
                                workspaceProgress = 0.1f,
                                stageMessage = "Downloading Linux sandbox (Alpine)..."
                            )
                        }
                        workspaceRepository.installRootfs(
                            id = defaultWs.id,
                            url = WorkspaceRepository.getAlpineUrl(),
                            expectedSha256 = WorkspaceRepository.getAlpineSha256(),
                            onProgress = { p ->
                                val frac = when (p.stage) {
                                    me.rerere.workspace.RootfsInstallStage.DOWNLOADING -> {
                                        val total = p.totalBytes ?: 3_500_000L
                                        (p.bytesRead.toFloat() / total.toFloat()).coerceIn(0f, 0.9f) * 0.4f
                                    }
                                    me.rerere.workspace.RootfsInstallStage.EXTRACTING -> 0.4f + (p.entriesExtracted.toFloat() / 2000f).coerceIn(0f, 0.35f)
                                    me.rerere.workspace.RootfsInstallStage.CONFIGURING -> 0.8f
                                    me.rerere.workspace.RootfsInstallStage.INSTALLED -> 0.9f
                                    else -> 0.1f
                                }
                                OnboardingWorkspaceProgressStore.snapshot.update { s ->
                                    s.copy(
                                        workspaceProgress = frac,
                                        stageMessage = p.customStageMessage ?: "Extracting Linux sandbox..."
                                    )
                                }
                            }
                        )
                    }

                    // Provision Developer Tools (Node, npm, Python 3, Git)
                    OnboardingWorkspaceProgressStore.snapshot.update {
                        it.copy(
                            workspaceProgress = 0.7f,
                            stageMessage = "Installing Node.js, npm, Python 3 & Git..."
                        )
                    }
                    workspaceRepository.ensureToolchainInstalled(defaultWs.id)
                    OnboardingWorkspaceProgressStore.snapshot.update {
                        it.copy(
                            workspaceProgress = 1.0f,
                            stageMessage = "Developer tools ready!"
                        )
                    }

                    // Provision Android SDK & Gradle
                    OnboardingWorkspaceProgressStore.snapshot.update {
                        it.copy(
                            sdkProgress = 0.2f,
                            gradleProgress = 0.2f,
                            stageMessage = "Installing Android SDK (API 35) & Gradle..."
                        )
                    }
                    val sdkOk = workspaceRepository.ensureAndroidSdkInstalled(defaultWs.id, api = 35)
                    OnboardingWorkspaceProgressStore.snapshot.update {
                        it.copy(
                            sdkProgress = if (sdkOk) 1.0f else 0.5f,
                            gradleProgress = if (sdkOk) 1.0f else 0.5f,
                            stageMessage = if (sdkOk) "Android SDK & Gradle ready!" else "Configuring SDK...",
                            error = if (sdkOk) null else "Setup paused"
                        )
                    }
                } catch (e: Exception) {
                    android.util.Log.e("OnboardingViewModel", "Error provisioning essentials workspace", e)
                    OnboardingWorkspaceProgressStore.snapshot.update {
                        it.copy(
                            error = e.message ?: "Setup paused",
                            stageMessage = "Setup paused"
                        )
                    }
                }
            }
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
