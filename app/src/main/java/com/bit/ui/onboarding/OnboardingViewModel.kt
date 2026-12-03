package com.bit.ui.onboarding

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.bit.data.AppMode
import com.bit.data.AppSettingsDataStore
import com.bit.data.PersistedOnboardingState
import com.bit.data.SetupDataStore
import com.bit.data.TermsDataStore
import com.bit.di.AppContainer
import com.bit.di.ApplicationScope
import com.bit.models.data.ModelType
import com.bit.models.enums.ProviderType
import com.bit.repo.WorkspaceRepository
import com.bit.service.ModelDownloadService
import com.bit.ui.bitbot.AvatarPalette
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
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    val step: OnboardingStep = OnboardingStep.Splash,
    val thinkingMode: ThinkingMode = ThinkingMode.BYOK,
    val modeLocked: Boolean = false,
    val wifiOnlyDownloads: Boolean = true,
    val waitingForWifi: Boolean = false,
    val selectedOfflineModelId: String = "qwen3.5-0.8b-q4km"
)

internal object OnboardingSavedStateCodec {
    private const val KEY_STEP = "onboarding_step"
    private const val KEY_MODE = "onboarding_mode"
    private const val KEY_MODE_LOCKED = "onboarding_mode_locked"
    private const val KEY_WIFI_ONLY = "onboarding_wifi_only"
    private const val KEY_WAITING_WIFI = "onboarding_waiting_wifi"
    private const val KEY_SELECTED_MODEL = "onboarding_selected_model"

    fun restore(handle: SavedStateHandle): RestorableOnboardingSnapshot {
        val step = handle.get<String>(KEY_STEP)
            ?.let { raw -> OnboardingStep.entries.firstOrNull { it.name == raw } }
            ?: OnboardingStep.Splash
        val mode = handle.get<String>(KEY_MODE)
            ?.let { raw -> ThinkingMode.entries.firstOrNull { it.name == raw } }
            ?: ThinkingMode.BYOK
        return RestorableOnboardingSnapshot(
            step = step,
            thinkingMode = mode,
            modeLocked = handle.get<Boolean>(KEY_MODE_LOCKED) ?: false,
            wifiOnlyDownloads = handle.get<Boolean>(KEY_WIFI_ONLY) ?: true,
            waitingForWifi = handle.get<Boolean>(KEY_WAITING_WIFI) ?: false,
            selectedOfflineModelId = handle.get<String>(KEY_SELECTED_MODEL) ?: "qwen3.5-0.8b-q4km"
        )
    }

    fun persist(handle: SavedStateHandle, state: OnboardingUiState) {
        handle[KEY_STEP] = state.step.name
        handle[KEY_MODE] = state.thinkingMode.name
        handle[KEY_MODE_LOCKED] = state.modeLocked
        handle[KEY_WIFI_ONLY] = state.wifiOnlyDownloads
        handle[KEY_WAITING_WIFI] = state.waitingForWifi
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
    private val appSettingsDataStore = AppSettingsDataStore(application)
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
    private var essentialsCompletionNotified = false

    init {
        detectSystemRam()
        restorePersistedOnboardingAndAvatar()
        observeDownloadStates()
        observeWorkspaceStore()
        observeNetworkChanges()
        checkExistingModels()
        checkExistingEssentials()
    }

    private fun initialStateFromSavedHandle(): OnboardingUiState {
        val restored = OnboardingSavedStateCodec.restore(savedStateHandle)
        return OnboardingUiState(
            step = restored.step,
            thinkingMode = restored.thinkingMode,
            modeLocked = restored.modeLocked,
            wifiOnlyDownloads = restored.wifiOnlyDownloads,
            waitingForWifi = restored.waitingForWifi,
            selectedOfflineModelId = restored.selectedOfflineModelId
        )
    }

    fun configureReplay(isReplay: Boolean) {
        _uiState.update { it.copy(isReplay = isReplay) }
    }

    private fun restorePersistedOnboardingAndAvatar() {
        viewModelScope.launch {
            val saved = runCatching { setupDataStore.onboardingState.first() }.getOrNull()
            val appearance = runCatching { appSettingsDataStore.appearancePrefs.first() }.getOrNull()
            _uiState.update { cur ->
                val savedStep = saved?.stepName
                    ?.let { name -> OnboardingStep.entries.firstOrNull { it.name == name } }
                    ?: cur.step
                val effectiveStep = if (cur.step != OnboardingStep.Splash) cur.step else savedStep
                val savedMode = saved?.modeName
                    ?.let { name -> ThinkingMode.entries.firstOrNull { it.name == name } }
                    ?: cur.thinkingMode
                val resolvedModelId = saved?.selectedModelId?.takeIf { it.isNotBlank() }
                    ?: cur.recommendedOfflineModel.id
                cur.copy(
                    step = effectiveStep,
                    thinkingMode = savedMode,
                    modeLocked = saved?.modeLocked ?: cur.modeLocked,
                    wifiOnlyDownloads = saved?.wifiOnly ?: cur.wifiOnlyDownloads,
                    waitingForWifi = saved?.waitingForWifi ?: cur.waitingForWifi,
                    selectedOfflineModelId = resolvedModelId,
                    avatarShapeId = appearance?.avatar?.shapeId ?: cur.avatarShapeId,
                    avatarColorId = appearance?.avatar?.colorId ?: cur.avatarColorId,
                    customColorArgb = appearance?.avatar?.customColorArgb ?: cur.customColorArgb
                )
            }
            if (_uiState.value.step == OnboardingStep.GetReady &&
                _uiState.value.thinkingMode == ThinkingMode.BYOK &&
                !_uiState.value.essentialsDone
            ) {
                beginByokSetupIfPermitted()
            }
        }
    }

    private fun updateAndPersist(transform: (OnboardingUiState) -> OnboardingUiState) {
        var snapshotForDisk: PersistedOnboardingState? = null
        _uiState.update { prev ->
            val next = transform(prev)
            OnboardingSavedStateCodec.persist(savedStateHandle, next)
            snapshotForDisk = PersistedOnboardingState(
                stepName = next.step.name,
                modeName = next.thinkingMode.name,
                modeLocked = next.modeLocked,
                wifiOnly = next.wifiOnlyDownloads,
                waitingForWifi = next.waitingForWifi,
                selectedModelId = next.selectedOfflineModelId,
                activeDownloadTickets = next.activeDownloadTickets.joinToString(",")
            )
            next
        }
        snapshotForDisk?.let { persisted ->
            appScope.launch(Dispatchers.IO) {
                runCatching { setupDataStore.saveOnboardingState(persisted) }
            }
        }
    }

    private fun detectSystemRam() {
        val context = getApplication<Application>()
        val actManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        actManager?.getMemoryInfo(memInfo)
        val ramGb = memInfo.totalMem / (1024f * 1024f * 1024f)
        val models = buildRecommendedModels()
        val ramMatchedId = when {
            ramGb < 5.0f -> "liquid-lfm2-350m"
            ramGb >= 9.0f -> "qwen2.5-1.5b-q4km"
            else -> "qwen3.5-0.8b-q4km"
        }

        _uiState.update { cur ->
            val selected = if (cur.selectedOfflineModelId == targetModelId) ramMatchedId else cur.selectedOfflineModelId
            cur.copy(
                totalRamGb = ramGb,
                offlineModels = models,
                selectedOfflineModelId = selected
            )
        }
    }

    private fun buildRecommendedModels(): List<RecommendedModelItem> = listOf(
        RecommendedModelItem(
            id = "qwen3.5-0.8b-q4km",
            name = "Qwen 3.5 0.8B",
            size = "600 MB",
            desc = "Fits your phone"
        ),
        RecommendedModelItem(
            id = "liquid-lfm2-350m",
            name = "Liquid LFM2 350M",
            size = "280 MB",
            desc = "Fits your phone"
        ),
        RecommendedModelItem(
            id = "qwen2.5-1.5b-q4km",
            name = "Qwen 2.5 1.5B",
            size = "1.1 GB",
            desc = "Fits your phone"
        )
    )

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

    private fun isNetworkConnectedNow(): Boolean {
        val cm = connectivityManager ?: return true
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun isNetworkMeteredNow(): Boolean {
        val cm = connectivityManager ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return cm.isActiveNetworkMetered
        return !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    private fun observeNetworkChanges() {
        val cm = connectivityManager ?: return
        _uiState.update {
            it.copy(
                isNetworkConnected = isNetworkConnectedNow(),
                isMeteredNetwork = isNetworkMeteredNow()
            )
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = refreshConnectivityState()
            override fun onLost(network: Network) = refreshConnectivityState()
            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) = refreshConnectivityState()
        }
        runCatching {
            cm.registerDefaultNetworkCallback(callback)
            registeredNetworkCallback = callback
        }
    }

    private fun refreshConnectivityState() {
        val metered = isNetworkMeteredNow()
        val connected = isNetworkConnectedNow()
        _uiState.update { cur ->
            val clearedOfflineError = if (connected && cur.essentialsError == OFFLINE_ERROR_COPY) null else cur.essentialsError
            cur.copy(
                isNetworkConnected = connected,
                isMeteredNetwork = metered,
                essentialsError = clearedOfflineError
            )
        }
        val cur = _uiState.value
        val canDownloadOnWifi = connected && (!metered || !cur.wifiOnlyDownloads)
        if (canDownloadOnWifi && (cur.waitingForWifi || cur.essentialsError == null) && cur.step == OnboardingStep.GetReady) {
            if (cur.waitingForWifi) {
                updateAndPersist { it.copy(waitingForWifi = false, essentialsError = null) }
                if (cur.thinkingMode == ThinkingMode.BYOK) {
                    beginByokSetupIfPermitted()
                } else {
                    startModelDownload(cur.selectedOfflineModelId)
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        registeredNetworkCallback?.let { cb ->
            runCatching { connectivityManager?.unregisterNetworkCallback(cb) }
        }
        registeredNetworkCallback = null
    }

    private fun checkExistingModels() {
        viewModelScope.launch {
            runCatching {
                val installed = systemRepo.getAllModels().first()
                val hasTarget = installed.any { it.id == _uiState.value.selectedOfflineModelId || it.providerType == ProviderType.GGUF }
                if (hasTarget) {
                    _uiState.update { it.copy(modelState = ModelSetupState.Ready) }
                }
            }
        }
    }

    private fun checkExistingEssentials() {
        val context = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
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
                        gradleProgress = if (sdkReady) 1.0f else it.gradleProgress
                    )
                }
                checkEssentialsCompletion()
            }
        }
    }

    private fun checkEssentialsCompletion() {
        val s = _uiState.value
        val sttOk = s.sttProgress >= 1f || ModelDownloadService.downloadStates.value[sttModelId] is ModelDownloadService.DownloadState.Success
        val ttsOk = s.ttsProgress >= 1f || ModelDownloadService.downloadStates.value[ttsModelId] is ModelDownloadService.DownloadState.Success

        val allDone = if (s.thinkingMode == ThinkingMode.BYOK) {
            sttOk && ttsOk && s.workspaceProgress >= 1f && s.sdkProgress >= 1f
        } else {
            s.modelState is ModelSetupState.Ready
        }

        if (allDone && !s.essentialsDone) {
            _uiState.update {
                it.copy(
                    essentialsDone = true,
                    essentialsDownloading = false,
                    essentialsStageMessage = "All essentials ready!",
                    successMomentKey = it.successMomentKey + 1
                )
            }
            if (!essentialsCompletionNotified && s.thinkingMode == ThinkingMode.BYOK) {
                essentialsCompletionNotified = true
                postBackgroundReadyNotification()
            }
        }
    }

    private fun postBackgroundReadyNotification() {
        val context = getApplication<Application>()
        if (!com.bit.notification.NotificationHelper.hasPermission(context)) return
        appScope.launch(Dispatchers.IO) {
            runCatching {
                val prefs = appSettingsDataStore.notificationPrefs.first()
                com.bit.notification.NotificationHelper.postRunFinished(
                    context = context,
                    chatId = "onboarding_workspace_setup",
                    chatTitle = "BIT Workspace",
                    summary = "Workspace and voice tools are ready.",
                    prefs = prefs
                )
            }
        }
    }

    private fun observeDownloadStates() {
        viewModelScope.launch {
            ModelDownloadService.downloadStates.collect { states ->
                val activeModelId = _uiState.value.selectedOfflineModelId
                val mState = states[activeModelId] ?: states[targetModelId]
                if (mState != null) {
                    when (mState) {
                        is ModelDownloadService.DownloadState.Downloading -> {
                            val speedStr = if (mState.speedBytesPerSec > 0) {
                                String.format(java.util.Locale.US, "%.1f MB/s", mState.speedBytesPerSec / (1024f * 1024f))
                            } else ""
                            _uiState.update {
                                it.copy(
                                    modelState = ModelSetupState.Downloading(progress = mState.progress, speedText = speedStr),
                                    essentialsError = null
                                )
                            }
                        }
                        is ModelDownloadService.DownloadState.Paused -> {
                            _uiState.update {
                                it.copy(modelState = ModelSetupState.Downloading(progress = mState.progress))
                            }
                        }
                        is ModelDownloadService.DownloadState.Success -> {
                            _uiState.update {
                                it.copy(
                                    modelState = ModelSetupState.Ready,
                                    successMomentKey = it.successMomentKey + 1
                                )
                            }
                        }
                        is ModelDownloadService.DownloadState.Error -> {
                            _uiState.update {
                                it.copy(
                                    modelState = ModelSetupState.Failed(OFFLINE_ERROR_COPY),
                                    essentialsError = OFFLINE_ERROR_COPY,
                                    errorShakeKey = it.errorShakeKey + 1
                                )
                            }
                        }
                        else -> Unit
                    }
                }

                val sttState = states[sttModelId]
                val ttsState = states[ttsModelId]
                val sttProg = (sttState as? ModelDownloadService.DownloadState.Downloading)?.progress
                    ?: if (sttState is ModelDownloadService.DownloadState.Success) 1f else _uiState.value.sttProgress
                val ttsProg = (ttsState as? ModelDownloadService.DownloadState.Downloading)?.progress
                    ?: if (ttsState is ModelDownloadService.DownloadState.Success) 1f else _uiState.value.ttsProgress
                val voiceErr = if (sttState is ModelDownloadService.DownloadState.Error || ttsState is ModelDownloadService.DownloadState.Error) {
                    OFFLINE_ERROR_COPY
                } else null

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
            is OnboardingEvent.SplashFinished -> {
                if (_uiState.value.step == OnboardingStep.Splash) {
                    updateAndPersist { it.copy(step = OnboardingStep.Hello, lastDirection = 1) }
                }
            }
            is OnboardingEvent.SelectThinkingMode -> {
                updateAndPersist {
                    it.copy(
                        thinkingMode = event.mode,
                        nodKey = it.nodKey + 1
                    )
                }
                persistAppModeImmediately(event.mode)
            }
            is OnboardingEvent.SelectAvatarShape -> {
                updateAndPersist {
                    it.copy(
                        avatarShapeId = event.shapeId,
                        nodKey = it.nodKey + 1
                    )
                }
                appScope.launch(Dispatchers.IO) {
                    appSettingsDataStore.saveAvatarShape(event.shapeId)
                }
            }
            is OnboardingEvent.SelectAvatarColor -> {
                updateAndPersist {
                    it.copy(avatarColorId = event.colorId)
                }
                appScope.launch(Dispatchers.IO) {
                    appSettingsDataStore.saveAvatarColorId(event.colorId)
                }
            }
            is OnboardingEvent.ResetCustomizeAndSkip -> {
                updateAndPersist {
                    it.copy(
                        avatarShapeId = "round",
                        avatarColorId = AvatarPalette.DEFAULT_COLOR_ID,
                        step = OnboardingStep.GetReady,
                        lastDirection = 1
                    )
                }
                appScope.launch(Dispatchers.IO) {
                    appSettingsDataStore.saveAvatarShape("round")
                    appSettingsDataStore.saveAvatarColorId(AvatarPalette.DEFAULT_COLOR_ID)
                }
                onEnteredGetReadyStep()
            }
            is OnboardingEvent.SelectOfflineModel -> {
                updateAndPersist { it.copy(selectedOfflineModelId = event.modelId) }
            }
            is OnboardingEvent.StartOfflineModelDownload -> {
                startModelDownload(event.modelId)
            }
            is OnboardingEvent.SetWifiOnlyDownloads -> {
                updateAndPersist { it.copy(wifiOnlyDownloads = event.enabled) }
                if (!event.enabled && _uiState.value.waitingForWifi) {
                    updateAndPersist { it.copy(waitingForWifi = false, essentialsError = null) }
                    if (_uiState.value.thinkingMode == ThinkingMode.BYOK) {
                        beginByokSetupIfPermitted()
                    } else {
                        startModelDownload(_uiState.value.selectedOfflineModelId)
                    }
                } else if (event.enabled && isNetworkMeteredNow()) {
                    pauseOnboardingDownloads()
                    updateAndPersist { it.copy(waitingForWifi = true) }
                }
            }
            is OnboardingEvent.OpenDetailsSheet -> {
                _uiState.update { it.copy(showDetailsSheet = true) }
            }
            is OnboardingEvent.DismissDetailsSheet -> {
                _uiState.update { it.copy(showDetailsSheet = false) }
            }
            is OnboardingEvent.RetryBackgroundSetup -> {
                updateAndPersist { it.copy(essentialsError = null, waitingForWifi = false) }
                OnboardingWorkspaceProgressStore.snapshot.update { it.copy(error = null) }
                if (_uiState.value.thinkingMode == ThinkingMode.BYOK) {
                    beginByokSetupIfPermitted()
                } else {
                    startModelDownload(_uiState.value.selectedOfflineModelId)
                }
            }
            is OnboardingEvent.PrimaryAction -> handlePrimaryAction()
            is OnboardingEvent.BackPressed -> handleBackPressed()
        }
    }

    private fun persistAppModeImmediately(mode: ThinkingMode) {
        val mapped = when (mode) {
            ThinkingMode.BYOK -> AppMode.BOTH
            ThinkingMode.OfflineOnly -> AppMode.OFFLINE
        }
        com.bit.api.LlmProviderResolver.currentAppMode = mapped
        appScope.launch(Dispatchers.IO) {
            runCatching { appSettingsDataStore.saveAppMode(mapped) }
        }
    }

    private fun handlePrimaryAction() {
        when (_uiState.value.step) {
            OnboardingStep.Splash -> {
                updateAndPersist { it.copy(step = OnboardingStep.Hello, lastDirection = 1) }
            }
            OnboardingStep.Hello -> {
                updateAndPersist { it.copy(step = OnboardingStep.Mode, lastDirection = 1) }
            }
            OnboardingStep.Mode -> {
                persistAppModeImmediately(_uiState.value.thinkingMode)
                updateAndPersist {
                    it.copy(
                        modeLocked = true,
                        step = OnboardingStep.Customize,
                        lastDirection = 1
                    )
                }
            }
            OnboardingStep.Customize -> {
                updateAndPersist {
                    it.copy(step = OnboardingStep.GetReady, lastDirection = 1)
                }
                onEnteredGetReadyStep()
            }
            OnboardingStep.GetReady -> {
                updateAndPersist {
                    it.copy(
                        step = OnboardingStep.Done,
                        lastDirection = 1,
                        successMomentKey = it.successMomentKey + 1
                    )
                }
            }
            OnboardingStep.Done -> finishOnboarding()
        }
    }

    private fun handleBackPressed() {
        when (_uiState.value.step) {
            OnboardingStep.Done -> updateAndPersist {
                it.copy(step = OnboardingStep.GetReady, lastDirection = -1, showDetailsSheet = false)
            }
            OnboardingStep.GetReady -> updateAndPersist {
                it.copy(step = OnboardingStep.Customize, lastDirection = -1, showDetailsSheet = false)
            }
            OnboardingStep.Customize -> updateAndPersist {
                it.copy(step = OnboardingStep.Mode, lastDirection = -1, showDetailsSheet = false)
            }
            OnboardingStep.Mode -> updateAndPersist {
                it.copy(step = OnboardingStep.Hello, lastDirection = -1, showDetailsSheet = false)
            }
            OnboardingStep.Splash, OnboardingStep.Hello -> {
                viewModelScope.launch { _navEffect.emit(OnboardingNavigationEffect.ExitApp) }
            }
        }
    }

    private fun onEnteredGetReadyStep() {
        if (_uiState.value.thinkingMode == ThinkingMode.BYOK) {
            beginByokSetupIfPermitted()
        }
    }

    private fun beginByokSetupIfPermitted() {
        val cur = _uiState.value
        val connected = isNetworkConnectedNow()
        val metered = isNetworkMeteredNow()
        if (!connected) {
            updateAndPersist {
                it.copy(
                    isNetworkConnected = false,
                    essentialsError = OFFLINE_ERROR_COPY,
                    errorShakeKey = it.errorShakeKey + 1
                )
            }
            return
        }
        if (metered && cur.wifiOnlyDownloads) {
            updateAndPersist {
                it.copy(
                    isMeteredNetwork = true,
                    waitingForWifi = true,
                    essentialsError = null
                )
            }
            return
        }
        startEssentialsDownload()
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
        updateAndPersist {
            it.copy(
                essentialsDownloading = true,
                essentialsDone = false,
                waitingForWifi = false,
                essentialsError = null,
                essentialsStageMessage = "Setting up workspace...",
                activeDownloadTickets = listOf(sttModelId, ttsModelId, "workspace_rootfs")
            )
        }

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
                            it.copy(workspaceProgress = 0.1f, stageMessage = "Downloading Linux sandbox...")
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
                                    me.rerere.workspace.RootfsInstallStage.EXTRACTING ->
                                        0.4f + (p.entriesExtracted.toFloat() / 2000f).coerceIn(0f, 0.35f)
                                    me.rerere.workspace.RootfsInstallStage.CONFIGURING -> 0.8f
                                    me.rerere.workspace.RootfsInstallStage.INSTALLED -> 0.9f
                                    else -> 0.1f
                                }
                                OnboardingWorkspaceProgressStore.snapshot.update { s ->
                                    s.copy(workspaceProgress = frac, stageMessage = p.customStageMessage ?: "Preparing Linux workspace...")
                                }
                            }
                        )
                    }

                    OnboardingWorkspaceProgressStore.snapshot.update {
                        it.copy(workspaceProgress = 0.7f, stageMessage = "Installing developer tools...")
                    }
                    workspaceRepository.ensureToolchainInstalled(defaultWs.id)
                    OnboardingWorkspaceProgressStore.snapshot.update {
                        it.copy(workspaceProgress = 1.0f, stageMessage = "Developer tools ready")
                    }

                    OnboardingWorkspaceProgressStore.snapshot.update {
                        it.copy(sdkProgress = 0.2f, gradleProgress = 0.2f, stageMessage = "Installing Android toolchain...")
                    }
                    val sdkOk = workspaceRepository.ensureAndroidSdkInstalled(defaultWs.id, api = 35)
                    OnboardingWorkspaceProgressStore.snapshot.update {
                        it.copy(
                            sdkProgress = if (sdkOk) 1.0f else 0.5f,
                            gradleProgress = if (sdkOk) 1.0f else 0.5f,
                            stageMessage = if (sdkOk) "Workspace ready" else "Setup paused",
                            error = if (sdkOk) null else OFFLINE_ERROR_COPY
                        )
                    }
                } catch (e: Exception) {
                    android.util.Log.e("OnboardingViewModel", "Error provisioning workspace", e)
                    OnboardingWorkspaceProgressStore.snapshot.update {
                        it.copy(error = OFFLINE_ERROR_COPY, stageMessage = "Setup paused")
                    }
                }
            }
        }
    }

    fun startModelDownload(modelId: String = _uiState.value.selectedOfflineModelId) {
        val connected = isNetworkConnectedNow()
        val metered = isNetworkMeteredNow()
        if (!connected) {
            updateAndPersist {
                it.copy(
                    isNetworkConnected = false,
                    essentialsError = OFFLINE_ERROR_COPY,
                    modelState = ModelSetupState.Failed(OFFLINE_ERROR_COPY),
                    errorShakeKey = it.errorShakeKey + 1
                )
            }
            return
        }
        if (metered && _uiState.value.wifiOnlyDownloads) {
            updateAndPersist {
                it.copy(
                    isMeteredNetwork = true,
                    waitingForWifi = true,
                    essentialsError = null
                )
            }
            return
        }

        val context = getApplication<Application>()
        updateAndPersist {
            it.copy(
                selectedOfflineModelId = modelId,
                waitingForWifi = false,
                essentialsError = null,
                modelState = ModelSetupState.Downloading(progress = 0f, speedText = "Starting..."),
                activeDownloadTickets = listOf(modelId)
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
            val mode = when (_uiState.value.thinkingMode) {
                ThinkingMode.BYOK -> AppMode.BOTH
                ThinkingMode.OfflineOnly -> AppMode.OFFLINE
            }
            appSettingsDataStore.saveAppMode(mode)
            com.bit.api.LlmProviderResolver.currentAppMode = mode
            termsDataStore.acceptTerms()
            setupDataStore.completeSetup()
            _navEffect.emit(OnboardingNavigationEffect.NavigateToChat)
        }
    }

    companion object {
        const val OFFLINE_ERROR_COPY = "No connection. We'll keep trying on Wi-Fi."
    }
}
