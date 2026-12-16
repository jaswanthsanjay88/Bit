package com.bit.ui.screen.home

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.net.Uri
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextOverflow
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalDensity
import com.bit.ui.theme.extendedColors
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.Manifest
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import com.bit.activity.RagActivity
import com.bit.global.Standards
import com.bit.ui.theme.Spacing
import com.bit.ui.theme.BitShapeScale
import com.bit.models.ModelType
import com.bit.models.table_schema.Model
import com.bit.ui.components.ActionButton
import com.bit.ui.components.ActionProgressButton
import com.bit.ui.components.ActionToggleButton
import com.bit.ui.components.GlassChip
import com.bit.ui.components.GlassDivider
import com.bit.ui.components.MemoryOverlayBottomSheet
import com.bit.ui.components.ModeToggleSwitch
import com.bit.ui.components.ModelListItem
import com.bit.ui.components.ModelList
import com.bit.ui.components.PluginOverlayBottomSheet
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.Glass
import com.bit.ui.theme.Motion
import com.bit.viewmodel.ChatViewModel
import com.bit.viewmodel.ChatUiState
import com.bit.viewmodel.ChatConfigState
import com.bit.viewmodel.LLMModelViewModel
import com.bit.viewmodel.MemoryViewModel
import com.bit.viewmodel.PluginViewModel
import com.bit.viewmodel.RagViewModel
import io.github.fletchmckee.liquid.LiquidState
import io.github.fletchmckee.liquid.liquid
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.mutableLongStateOf


// ── Slash Command Matching & Visual Transformation ──────────────────────────────

internal data class SlashMatch(
    val slashIndex: Int,
    val query: String,
    val range: IntRange
)

internal fun findActiveSlash(text: String): SlashMatch? {
    if (!text.contains("/")) return null
    val lastSlash = text.lastIndexOf('/')
    if (lastSlash < 0) return null
    if (lastSlash > 0 && !text[lastSlash - 1].isWhitespace()) return null

    val afterSlash = text.substring(lastSlash + 1)
    if (!afterSlash.all { it.isLetterOrDigit() || it == '-' || it == '_' || it == ':' }) return null

    return SlashMatch(
        slashIndex = lastSlash,
        query = afterSlash.trim(),
        range = lastSlash until text.length
    )
}

internal class SlashCommandVisualTransformation(
    private val badgeBackground: Color,
    private val badgeContentColor: Color,
    private val partialTailStart: Int = -1,
    private val partialTailColor: Color = Color.Unspecified
) : VisualTransformation {
    private val commandRegex = Regex("""(?<=^|\s)(?:/[a-zA-Z0-9_:-]*(?=$|\s)|@[A-Za-z0-9._\-/]+)""")

    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val hasPartialTail = partialTailStart in 0 until raw.length && partialTailColor != Color.Unspecified
        if (!raw.contains("/") && !raw.contains("@") && !hasPartialTail) {
            return TransformedText(text, OffsetMapping.Identity)
        }

        val builder = AnnotatedString.Builder(raw)
        if (hasPartialTail) {
            builder.addStyle(
                SpanStyle(color = partialTailColor),
                partialTailStart.coerceIn(0, raw.length),
                raw.length
            )
        }
        for (match in commandRegex.findAll(raw)) {
            val start = match.range.first
            val end = match.range.last + 1
            if (end > start) {
                builder.addStyle(
                    SpanStyle(
                        color = badgeContentColor,
                        background = badgeBackground,
                        fontWeight = FontWeight.Bold
                    ),
                    start,
                    end
                )
            }
        }
        return TransformedText(builder.toAnnotatedString(), OffsetMapping.Identity)
    }
}

// ── BottomBar ───────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun BottomBar(
    chatViewModel: ChatViewModel = hiltViewModel(),
    llmModelViewModel: LLMModelViewModel = hiltViewModel(),
    ragViewModel: RagViewModel = hiltViewModel(),
    pluginViewModel: PluginViewModel = hiltViewModel(),
    memoryViewModel: MemoryViewModel = hiltViewModel(),
    toolCallingEnabled: Boolean = true,
    onModelSelectedNavigate: (Model) -> Unit = {},
    onOpenModelStore: () -> Unit = {},
    onLiveVoiceClick: () -> Unit = {},
    onSettingsClick: () -> Unit = {},
    onWorkspaceClick: () -> Unit = {},
    onOpenProjectPicker: () -> Unit = {},
    onOpenSkillsClick: () -> Unit = {},
    liquidState: LiquidState? = null,
    backdrop: com.kyant.backdrop.Backdrop? = null
) {
    val context = LocalContext.current
    var showSttDownloadDialog by remember { mutableStateOf(false) }
    var showPermissionPicker by remember { mutableStateOf(false) }
    var showChatSkillsSheet by remember { mutableStateOf(false) }
    val value by chatViewModel.composerDraft.collectAsStateWithLifecycle()
    val updateValue: (String) -> Unit = remember(chatViewModel) { { chatViewModel.setComposerDraft(it) } }
    var attachedSkill by remember { mutableStateOf<com.bit.models.Skill?>(null) }
    var suppressSlashAfterPaste by remember { mutableStateOf(false) }
    var composerState by remember { mutableStateOf(com.bit.ui.composer.ComposerState.Collapsed) }
    var isComposerFocused by remember { mutableStateOf(false) }
    val composerFocusRequester = remember { FocusRequester() }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val keyboardController = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val planModeEnabled by chatViewModel.planModeEnabled.collectAsStateWithLifecycle()
    val dualPlanningEnabled by chatViewModel.dualPlanningEnabled.collectAsStateWithLifecycle()
    val isIncognitoChat by chatViewModel.isIncognitoChat.collectAsStateWithLifecycle()
    val isPlanMode = planModeEnabled && !dualPlanningEnabled
    val activePlan by chatViewModel.activePlanUiState.collectAsStateWithLifecycle()
    val composerFocusRequestCount by chatViewModel.composerFocusRequestCount.collectAsStateWithLifecycle()
    var openAfterRunFilesDialog by remember { mutableStateOf<kotlinx.collections.immutable.ImmutableList<com.bit.agent.harness.coding.SessionFileChange>?>(null) }

    LaunchedEffect(composerFocusRequestCount) {
        if (composerFocusRequestCount > 0) {
            composerState = com.bit.ui.composer.ComposerState.Expanded
            try {
                composerFocusRequester.requestFocus()
            } catch (_: Exception) {}
            keyboardController?.show()
        }
    }

    val allSkills by remember { com.bit.skills.SkillManager.getInstance(context).skills }.collectAsStateWithLifecycle(emptyList())
    val workspaceSkills by chatViewModel.workspaceAgentSkills.collectAsStateWithLifecycle()
    LaunchedEffect(allSkills.size, composerState) {
        chatViewModel.refreshWorkspaceContext()
    }
    val combinedEnabledSkills = remember(allSkills, workspaceSkills) {
        val seen = mutableSetOf<String>()
        buildList {
            workspaceSkills.filter { it.enabled }.forEach { s ->
                val slug = com.bit.skills.SkillManager.getSkillSlug(s).lowercase()
                if (seen.add(slug)) add(s)
            }
            allSkills.filter { it.enabled && !it.isBuiltIn }.forEach { s ->
                val slug = com.bit.skills.SkillManager.getSkillSlug(s).lowercase()
                if (seen.add(slug)) add(s)
            }
            allSkills.filter { it.enabled && it.isBuiltIn }.forEach { s ->
                val slug = com.bit.skills.SkillManager.getSkillSlug(s).lowercase()
                if (seen.add(slug)) add(s)
            }
        }
    }
    val workspaceMentionFiles by chatViewModel.workspaceMentionFiles.collectAsStateWithLifecycle()
    val activeSlash = remember(value) { findActiveSlash(value) }
    val activeMenuQuery = remember(value) { com.bit.skills.SlashCommandResolver.menuQuery(value) }
    val activeMention = remember(value) { com.bit.ui.components.MentionToken.parse(value) }
    val showSlashSuggestions = remember(activeSlash, activeMenuQuery, activeMention, attachedSkill) {
        attachedSkill == null && activeMention == null && (activeSlash != null || activeMenuQuery != null)
    }
    val showMentionSuggestions = remember(activeMention) { activeMention != null }

    val liveDictation by chatViewModel.liveDictationState.collectAsStateWithLifecycle()
    val badgeBg = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f)
    val badgeFg = MaterialTheme.colorScheme.primary
    val partialTailColor = MaterialTheme.colorScheme.onSurfaceVariant
    val slashVisualTransformation = remember(badgeBg, badgeFg, liveDictation.partialStartIndex, liveDictation.partial, partialTailColor) {
        val startIdx = if (liveDictation.partial.isNotBlank()) liveDictation.partialStartIndex else -1
        SlashCommandVisualTransformation(badgeBg, badgeFg, startIdx, partialTailColor)
    }
    val isSttRecording by chatViewModel.isSttRecording.collectAsStateWithLifecycle()
    val isSttTranscribing by chatViewModel.isSttTranscribing.collectAsStateWithLifecycle()
    val sttAmplitude by chatViewModel.sttAmplitude.collectAsStateWithLifecycle()
    var showMicPermissionExplainer by remember { mutableStateOf(false) }

    var offlineFlagForMic by remember { mutableStateOf(false) }
    val sttEngineMode by chatViewModel.appSettingsDataStore.sttEngineMode.collectAsStateWithLifecycle(
        initialValue = com.bit.data.AppSettingsDataStore.SttEngineMode.CACTUS_WHISTLE
    )
    var pendingLaunchLiveMode by remember { mutableStateOf(false) }
    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        val launchLive = pendingLaunchLiveMode
        pendingLaunchLiveMode = false
        if (isGranted) {
            if (launchLive) {
                onLiveVoiceClick()
            } else {
                val requiresCactus = offlineFlagForMic ||
                    sttEngineMode == com.bit.data.AppSettingsDataStore.SttEngineMode.CACTUS_WHISTLE
                val hasCactus = com.bit.stt.CactusSttEngine.hasModelFiles(context)
                val hasPlatform = !requiresCactus && android.speech.SpeechRecognizer.isRecognitionAvailable(context)
                if ((requiresCactus && !hasCactus) || (!requiresCactus && !hasPlatform && !hasCactus)) {
                    showSttDownloadDialog = true
                } else {
                    chatViewModel.startSttRecording(
                        initialDraft = chatViewModel.composerDraft.value,
                        offlineOnly = offlineFlagForMic
                    )
                }
            }
        }
    }

    LaunchedEffect(liveDictation.committed, liveDictation.partial, isSttRecording) {
        if ((isSttRecording || isSttTranscribing) &&
            (liveDictation.committed.length + liveDictation.partial.length) > 28 &&
            composerState == com.bit.ui.composer.ComposerState.Collapsed
        ) {
            composerState = com.bit.ui.composer.ComposerState.Expanded
        }
    }
    val installedModels by llmModelViewModel.installedModels.collectAsStateWithLifecycle(emptyList())
    val currentModelID by llmModelViewModel.currentModelID.collectAsStateWithLifecycle()
    val chatState by chatViewModel.chatUiState.collectAsStateWithLifecycle()
    val config by chatViewModel.chatConfigState.collectAsStateWithLifecycle()
    val isTextModelLoaded by chatViewModel.isTextModelLoaded.collectAsStateWithLifecycle()
    val isImageModelLoaded by chatViewModel.isImageModelLoaded.collectAsStateWithLifecycle()
    val isVlmLoaded by chatViewModel.isVlmLoaded.collectAsStateWithLifecycle()
    val huggingFaceToken by chatViewModel.huggingFaceToken.collectAsStateWithLifecycle()
    val isAgentMode by chatViewModel.isAgentMode.collectAsStateWithLifecycle()
    val currentTodos by chatViewModel.currentTodos.collectAsStateWithLifecycle()
    val activeQuestionBatch by chatViewModel.activeQuestionBatch.collectAsStateWithLifecycle()
    val isQuestionPanelCollapsed by chatViewModel.isQuestionPanelCollapsed.collectAsStateWithLifecycle()
    val approvalMode by chatViewModel.approvalMode.collectAsStateWithLifecycle()
    val steeringMode by chatViewModel.currentSteeringMode.collectAsStateWithLifecycle()
    val appMode by chatViewModel.appMode.collectAsStateWithLifecycle(initialValue = com.bit.data.AppMode.BOTH)
    val isOfflineOnly = appMode == com.bit.data.AppMode.OFFLINE
    offlineFlagForMic = isOfflineOnly
    var showOfflineNoticeBanner by remember { mutableStateOf(false) }

    val currentModelName = remember(currentModelID, installedModels) {
        val id = currentModelID.trim()
        when {
            id.isBlank() -> "Select model"
            id.equals("kilo-auto/free", ignoreCase = true) ||
                id.equals("free-kilo-auto-free", ignoreCase = true) -> "Auto Free"
            id.equals("openrouter/free", ignoreCase = true) ||
                id.equals("free-openrouter-free", ignoreCase = true) -> "OpenRouter Free"
            else -> com.bit.api.free.FreeModelCatalog.find(id)?.modelName
                ?: installedModels.firstOrNull { it.id == id }?.modelName
                ?: id
        }
    }
    val currentProjectId by chatViewModel.currentProjectId.collectAsStateWithLifecycle()
    val currentWorkspaceId by chatViewModel.currentWorkspaceId.collectAsStateWithLifecycle()
    var projectName by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(currentProjectId, currentWorkspaceId) {
        projectName = currentProjectId?.let { pid ->
            withContext(Dispatchers.IO) { com.bit.data.VaultManager.chatRepo?.getProject(pid)?.name }
        } ?: currentWorkspaceId?.takeIf { it.isNotBlank() }?.let { wsId ->
            val resolvedName = withContext(Dispatchers.IO) {
                (context.applicationContext as? com.bit.NVApplication)?.workspaceRepository?.getById(wsId)?.name
            }
            resolvedName?.takeIf { it.isNotBlank() } ?: if (wsId == "default") "Main Workspace" else wsId
        }
    }

    var showAttachmentSheet by remember { mutableStateOf(false) }
    var lastSendTime by remember { mutableLongStateOf(0L) }

    val pendingImages by chatViewModel.pendingImageAttachments.collectAsStateWithLifecycle()
    val pendingFiles by chatViewModel.pendingFileAttachments.collectAsStateWithLifecycle()
    val isAttachmentImporting by chatViewModel.isAttachmentImporting.collectAsStateWithLifecycle()

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let {
            chatViewModel.attachImage(it)
            showAttachmentSheet = false
        }
    }

    val isRagProcessing by chatViewModel.isRagProcessing.collectAsStateWithLifecycle()

    val fileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { selectedUri ->
            try {
                context.contentResolver.takePersistableUriPermission(
                    selectedUri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {}
            chatViewModel.attachDocument(selectedUri)
            showAttachmentSheet = false
        }
    }

    // RAG State
    val loadedRags by ragViewModel.loadedRags.collectAsStateWithLifecycle()
    val isRagEnabledForChat by ragViewModel.isRagEnabledForChat.collectAsStateWithLifecycle()
    val lastRagResults by ragViewModel.lastRagResults.collectAsStateWithLifecycle()
    val unifiedSources by ragViewModel.unifiedSources.collectAsStateWithLifecycle()

    // Plugin State
    val showPluginOverlay by pluginViewModel.showPluginOverlay.collectAsStateWithLifecycle()
    val registeredPlugins by pluginViewModel.registeredPlugins.collectAsStateWithLifecycle()
    val enabledPluginNames by pluginViewModel.enabledPluginNames.collectAsStateWithLifecycle()
    val expandedPluginIds by pluginViewModel.expandedPluginIds.collectAsStateWithLifecycle()
    val multiTurnEnabled by pluginViewModel.multiTurnEnabled.collectAsStateWithLifecycle()
    val toolCallingConfig by pluginViewModel.toolCallingConfig.collectAsStateWithLifecycle()
    val isToolCallingModelLoaded by pluginViewModel.isToolCallingModelLoaded.collectAsStateWithLifecycle()

    // Memory State
    val showMemoryOverlay by memoryViewModel.showMemoryOverlay.collectAsStateWithLifecycle()
    val isMemoryEnabled by memoryViewModel.isMemoryEnabled.collectAsStateWithLifecycle()
    val memoryResults by memoryViewModel.memoryResults.collectAsStateWithLifecycle()
    val vaultStats by memoryViewModel.vaultStats.collectAsStateWithLifecycle()
    val memoryEntryCount by memoryViewModel.memoryEntryCount.collectAsStateWithLifecycle()
    val memoryDocuments by memoryViewModel.documents.collectAsStateWithLifecycle()
    val memoryFacts by memoryViewModel.facts.collectAsStateWithLifecycle()

    // Web Search & non-WebSearch plugins
    val isWebSearchEnabled by pluginViewModel.isWebSearchEnabled.collectAsStateWithLifecycle()
    val nonWebSearchPlugins by pluginViewModel.nonWebSearchPlugins.collectAsStateWithLifecycle()

    // Coroutine scope for RAG queries
    val scope = rememberCoroutineScope()
    
    val haptics = com.bit.ui.theme.LocalBitHaptics.current



    // Plugin Overlay (excludes Web Search — it has its own toggle)
    PluginOverlayBottomSheet(
        show = showPluginOverlay,
        plugins = nonWebSearchPlugins,
        enabledPluginNames = enabledPluginNames,
        expandedPluginIds = expandedPluginIds,
        multiTurnEnabled = multiTurnEnabled,
        toolCallingConfig = toolCallingConfig,
        onDismiss = { pluginViewModel.hidePluginOverlay() },
        onPluginToggle = { name, enabled ->
            pluginViewModel.togglePluginEnabled(name, enabled)
        },
        onPluginExpand = { name ->
            pluginViewModel.togglePluginExpanded(name)
        },
        onMultiTurnToggle = { pluginViewModel.setMultiTurnEnabled(it) },
        onMaxRoundsChange = { pluginViewModel.setMaxRounds(it) }
    )

    // Memory Overlay
    MemoryOverlayBottomSheet(
        show = showMemoryOverlay,
        isMemoryEnabled = isMemoryEnabled,
        documents = memoryDocuments,
        facts = memoryFacts,
        vaultStats = vaultStats,
        memoryResults = memoryResults,
        memoryEntryCount = memoryEntryCount,
        onDismiss = { memoryViewModel.dismissMemoryOverlay() },
        onMemoryEnabledChange = { memoryViewModel.setMemoryEnabled(it) },
        onAddFact = { memoryViewModel.addFact(it) },
        onUploadDocument = { fileLauncher.launch(arrayOf("*/*")) },
        onDeleteNote = { memoryViewModel.deleteNote(it) },
        onRefreshStats = { memoryViewModel.refreshStats() }
    )

    // Model attachment capabilities
    val hasAnyModel = isTextModelLoaded || isImageModelLoaded || isVlmLoaded

    val canAttachImages = hasAnyModel

    val imagesDisabledReason = when {
        !hasAnyModel -> "Please load a model first"
        else -> null
    }

    val canAttachDocuments = when {
        !hasAnyModel -> false
        isImageModelLoaded && !isTextModelLoaded && !isVlmLoaded -> false
        isTextModelLoaded || isVlmLoaded -> true
        else -> false
    }

    val documentsDisabledReason = when {
        !hasAnyModel -> "Please load a model first"
        !canAttachDocuments -> "Document files not supported for image models"
        else -> null
    }

    val liveModeConfig by chatViewModel.liveModeSettings.collectAsStateWithLifecycle()
    val launchLiveVoice: () -> Unit = {
        if (!liveModeConfig.enabled) {
            android.widget.Toast.makeText(
                context,
                "Enable Live Mode in Settings > Live Mode",
                android.widget.Toast.LENGTH_SHORT
            ).show()
        } else {
            val hasPermission = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (hasPermission) {
                onLiveVoiceClick()
            } else {
                pendingLaunchLiveMode = true
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    // Add Attachment Sheet
    AddAttachmentBottomSheet(
        show = showAttachmentSheet,
        onDismiss = { showAttachmentSheet = false },
        isPlanMode = isPlanMode,
        onSelectPlanMode = { enabled -> chatViewModel.setPlanMode(enabled) },
        onLiveVoiceClick = {
            showAttachmentSheet = false
            launchLiveVoice()
        },
        onModelClick = {
            if (config.showModelList) chatViewModel.hideModelList() else chatViewModel.showModelList()
            showAttachmentSheet = false
        },
        onGalleryClick = {
            galleryLauncher.launch("image/*")
            showAttachmentSheet = false
        },
        onFilesClick = {
            fileLauncher.launch(arrayOf("*/*"))
            showAttachmentSheet = false
        },
        canAttachImages = canAttachImages,
        imagesDisabledReason = imagesDisabledReason,
        canAttachDocuments = canAttachDocuments,
        documentsDisabledReason = documentsDisabledReason,
        toolCallingEnabled = toolCallingEnabled,
        isWebSearchEnabled = isWebSearchEnabled,
        onWebSearchToggle = { pluginViewModel.toggleWebSearch(it) },
        isMemoryEnabled = isMemoryEnabled,
        onMemoryClick = {
            memoryViewModel.toggleMemoryOverlay()
            showAttachmentSheet = false
        },
        isRagEnabled = isRagEnabledForChat,
        onRagClick = {
            ragViewModel.toggleRagForChat(!isRagEnabledForChat)
            showAttachmentSheet = false
        },
        activePluginCount = enabledPluginNames.count { it != "Web Search" },
        onPluginClick = {
            pluginViewModel.showPluginOverlay()
            showAttachmentSheet = false
        },
        activeSkillCount = combinedEnabledSkills.size,
        onSkillsClick = {
            showAttachmentSheet = false
            chatViewModel.refreshWorkspaceContext()
            showChatSkillsSheet = true
        },
        isThinkingEnabled = chatState.thinkingEnabled,
        onThinkingToggle = { chatViewModel.setThinkingMode(it) },
        isDualPlanning = dualPlanningEnabled,
        onDualPlanningToggle = { chatViewModel.toggleDualPlanning() },
        isIncognito = isIncognitoChat,
        onIncognitoToggle = { chatViewModel.toggleIncognitoChat() },
        approvalModeLabel = approvalMode.shortLabel,
        onPermissionClick = {
            showAttachmentSheet = false
            showPermissionPicker = true
        },
        isOfflineOnly = isOfflineOnly,
        onOperatingModeChange = { mode ->
            chatViewModel.setAppMode(mode)
            if (mode != com.bit.data.AppMode.OFFLINE) showOfflineNoticeBanner = false
        },
        onOfflineNetworkAttempt = { showOfflineNoticeBanner = true }
    )

    ChatSkillsBottomSheet(
        show = showChatSkillsSheet,
        skills = combinedEnabledSkills,
        onDismiss = { showChatSkillsSheet = false },
        onPickSkill = { skill ->
            attachedSkill = skill
            showChatSkillsSheet = false
            composerState = com.bit.ui.composer.ComposerState.Expanded
            runCatching { composerFocusRequester.requestFocus() }
        },
        onManageSkills = {
            showChatSkillsSheet = false
            onOpenSkillsClick()
        }
    )

    if (showPermissionPicker) {
        com.bit.ui.components.ApprovalModePickerDialog(
            currentMode = approvalMode,
            onSelectMode = { chatViewModel.setApprovalMode(it) },
            onDismiss = { showPermissionPicker = false }
        )
    }

    if (showSttDownloadDialog) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showSttDownloadDialog = false },
            title = { Text("Cactus Whistle STT Required") },
            text = { Text("Download the 16.9 MB Cactus Whistle speech model for clear offline microphone transcription, or switch to Default STT in Voice settings.") },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        showSttDownloadDialog = false
                        val intent = android.content.Intent(context, com.bit.service.ModelDownloadService::class.java).apply {
                            action = com.bit.service.ModelDownloadService.ACTION_START_DOWNLOAD
                            putExtra(com.bit.service.ModelDownloadService.EXTRA_MODEL_ID, com.bit.stt.CactusSttEngine.MODEL_ID)
                            putExtra(com.bit.service.ModelDownloadService.EXTRA_MODEL_NAME, com.bit.stt.CactusSttEngine.MODEL_DISPLAY_NAME)
                            putExtra(com.bit.service.ModelDownloadService.EXTRA_FILE_URL, com.bit.stt.CactusSttEngine.MODEL_DOWNLOAD_URL)
                            putExtra(com.bit.service.ModelDownloadService.EXTRA_IS_ZIP, false)
                            putExtra(com.bit.service.ModelDownloadService.EXTRA_MODEL_TYPE, "STT")
                            putExtra(com.bit.service.ModelDownloadService.EXTRA_RUN_ON_CPU, true)
                            putExtra(com.bit.service.ModelDownloadService.EXTRA_TEXT_EMBEDDING_SIZE, 0)
                        }
                        androidx.core.content.ContextCompat.startForegroundService(context, intent)
                    }
                ) {
                    Text("Download (16.9 MB)")
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        showSttDownloadDialog = false
                        onSettingsClick()
                    }
                ) {
                    Text("Voice Settings")
                }
            }
        )
    }

    // Message Queue card state + STT/Run state observed once at BottomBar level
    val queuedMessages by chatViewModel.queuedMessages.collectAsStateWithLifecycle()
    val openInProjectSuggestion by chatViewModel.openInProjectSuggestion.collectAsStateWithLifecycle()
    val activityState by chatViewModel.activityState.collectAsStateWithLifecycle()
    val pendingApprovalState by chatViewModel.pendingApproval.collectAsStateWithLifecycle()
    val harnessState by chatViewModel.harnessState.collectAsStateWithLifecycle()
    val activeRunSummaries by chatViewModel.activeRunSummaries.collectAsStateWithLifecycle()
    val otherActiveRuns = remember(activeRunSummaries, chatState.currentChatId) {
        activeRunSummaries.filter { it.chatId != chatState.currentChatId }
    }
    val isWaitingForQuestion = activeQuestionBatch != null ||
        (harnessState as? com.bit.agent.harness.state.AgentHarnessState.AwaitingApproval)
            ?.toolName.equals("ask_user", ignoreCase = true)
    val isWaitingForUser = isWaitingForQuestion || pendingApprovalState != null ||
        harnessState is com.bit.agent.harness.state.AgentHarnessState.AwaitingApproval
    val isRunActive = chatState.isGenerating || activityState.isRunning || isWaitingForUser
    val activeProviderType by com.bit.worker.ActiveModelSession.currentModelType.collectAsStateWithLifecycle()
    val appState by com.bit.state.AppStateManager.appState.collectAsStateWithLifecycle()
    // No local model and no active remote API provider: the chip sends the user to the store.
    val isOfflineModelLoading = (appState as? com.bit.models.state.AppState.LoadingModel)
        ?.let { !llmModelViewModel.isApiModelActive() } == true
    val loadingModelName = (appState as? com.bit.models.state.AppState.LoadingModel)?.modelName
    val noModelsInstalled = installedModels.isEmpty() &&
        activeProviderType != com.bit.models.enums.ProviderType.API &&
        activityState.modelName.isBlank() &&
        currentModelID.isBlank()

                // ── Send Handler & Capabilities ──
                val canSend = !isOfflineModelLoading && (value.isNotBlank() || attachedSkill != null || pendingImages.isNotEmpty() || pendingFiles.isNotEmpty())
                val handleSendMessage: () -> Unit = handleSendMessage@{
                    val now = System.currentTimeMillis()
                    if (now - lastSendTime >= 1000L) {
                        if (isOfflineModelLoading) {
                            haptics.reject()
                            com.bit.ui.components.BitToastManager.showInfo(
                                loadingModelName?.let { "Wait for $it to finish loading" } ?: "Wait for offline model to load"
                            )
                        } else if (isAttachmentImporting) {
                            haptics.action()
                            com.bit.ui.components.BitToastManager.showInfo("Still preparing attachment…")
                        } else if (pendingImages.isNotEmpty() && !canAttachImages) {
                            haptics.action()
                            com.bit.ui.components.BitToastManager.showError(
                                imagesDisabledReason ?: "Please load a model first"
                            )
                        } else if (pendingFiles.isNotEmpty() && !canAttachDocuments) {
                            haptics.action()
                            com.bit.ui.components.BitToastManager.showError(
                                documentsDisabledReason ?: "Current model does not support document input"
                            )
                        } else {
                            lastSendTime = now
                            haptics.action()
                            val trimmedValue = value.trim()
                            if (isWaitingForQuestion && trimmedValue.isNotBlank()) {
                                chatViewModel.answerAgentQuestion(trimmedValue)
                                updateValue("")
                                attachedSkill = null
                                focusManager.clearFocus(force = true)
                                keyboardController?.hide()
                                composerState = com.bit.ui.composer.ComposerState.Collapsed
                                return@handleSendMessage
                            }
                            if (chatState.isGenerating) {
                                if (trimmedValue.isNotBlank()) {
                                    if (steeringMode == com.bit.data.SteeringMode.AH_AUTO) {
                                        chatViewModel.sendTextMessage(trimmedValue)
                                    } else {
                                        chatViewModel.enqueueMessage(trimmedValue)
                                    }
                                    updateValue("")
                                    attachedSkill = null
                                    focusManager.clearFocus(force = true)
                                    keyboardController?.hide()
                                    composerState = com.bit.ui.composer.ComposerState.Collapsed
                                }
                                return@handleSendMessage
                            }
                            val effectivePrompt = if (attachedSkill != null) {
                                val slug = com.bit.skills.SkillManager.getSkillSlug(attachedSkill!!)
                                if (trimmedValue.startsWith("/$slug", ignoreCase = true)) {
                                    trimmedValue
                                } else if (trimmedValue.isNotBlank()) {
                                    "/$slug $trimmedValue"
                                } else {
                                    "/$slug"
                                }
                            } else {
                                trimmedValue
                            }
                            val isImageTrigger = effectivePrompt.startsWith("/image", ignoreCase = true) ||
                                    effectivePrompt.startsWith("/draw", ignoreCase = true) ||
                                    effectivePrompt.startsWith("/paint", ignoreCase = true) ||
                                    effectivePrompt.startsWith("generate image", ignoreCase = true) ||
                                    effectivePrompt.startsWith("create image", ignoreCase = true)

                            val shouldGenerateImage = isImageModelLoaded && (isImageTrigger || !isTextModelLoaded || chatState.generationType == ModelType.IMAGE_GENERATION)

                            if (shouldGenerateImage) {
                                val cleanPrompt = when {
                                    effectivePrompt.startsWith("/image", ignoreCase = true) -> effectivePrompt.substring(6).trim()
                                    effectivePrompt.startsWith("/draw", ignoreCase = true) -> effectivePrompt.substring(5).trim()
                                    effectivePrompt.startsWith("/paint", ignoreCase = true) -> effectivePrompt.substring(6).trim()
                                    effectivePrompt.startsWith("generate image", ignoreCase = true) -> effectivePrompt.substring(14).trim()
                                    effectivePrompt.startsWith("create image", ignoreCase = true) -> effectivePrompt.substring(12).trim()
                                    else -> effectivePrompt
                                }.removePrefix(":").removePrefix(" ").trim()

                                val inputImagePath = pendingImages.firstOrNull()?.storedFilePath
                                chatViewModel.clearPendingAttachments()
                                chatViewModel.sendImageRequest(cleanPrompt, inputImage = inputImagePath)
                                updateValue("")
                                attachedSkill = null
                                focusManager.clearFocus(force = true)
                                keyboardController?.hide()
                                composerState = com.bit.ui.composer.ComposerState.Collapsed
                            } else {
                                val finalPrompt = effectivePrompt
                                val hasPackages = loadedRags.isNotEmpty() && isRagEnabledForChat
                                val hasActiveKnowledge = unifiedSources.any { it.isEnabled }
                                val hasRags = (loadedRags.isNotEmpty() || hasActiveKnowledge) && isRagEnabledForChat
                                val hasAttachedDoc = pendingFiles.isNotEmpty() || chatViewModel.attachedFileName.value != null
                                val imagesSnap = pendingImages

                                // 1. Instant UI update: clear text field, dismiss expanded input immediately (0ms UI latency)
                                val promptToSend = finalPrompt
                                android.util.Log.i("PERF_TRACE", "send_tapped t=${System.currentTimeMillis()} prompt=\"$promptToSend\"")
                                updateValue("")
                                attachedSkill = null
                                focusManager.clearFocus(force = true)
                                keyboardController?.hide()
                                composerState = com.bit.ui.composer.ComposerState.Collapsed

                                val isLocalVlmDirect = com.bit.worker.ActiveModelSession.currentModelType.value != com.bit.models.enums.ProviderType.API &&
                                    isVlmLoaded && imagesSnap.isNotEmpty()
                                if (isLocalVlmDirect) {
                                    scope.launch(Dispatchers.IO) {
                                        val store = com.bit.data.ImageStore.getInstance(context)
                                        val imageBytesList = imagesSnap.mapNotNull { store.resolveBytes(it.storedFileName) }
                                        chatViewModel.clearPendingAttachments()
                                        if (hasPackages) {
                                            val ragContext = ragViewModel.queryAndStoreResults(promptToSend)
                                            withContext(Dispatchers.Main) {
                                                chatViewModel.setRagContext(
                                                    ragContext.ifBlank { null },
                                                    ragViewModel.lastRagResults.value
                                                )
                                                chatViewModel.sendChatWithImages(promptToSend, imageBytesList)
                                            }
                                        } else {
                                            withContext(Dispatchers.Main) {
                                                if (!hasAttachedDoc && !hasRags) {
                                                    chatViewModel.clearRagContext()
                                                }
                                                chatViewModel.sendChatWithImages(promptToSend, imageBytesList)
                                            }
                                        }
                                    }
                                } else {
                                    if (hasPackages && !chatViewModel.isGreetingOrChitChat(promptToSend)) {
                                        scope.launch(Dispatchers.IO) {
                                            val ragContext = ragViewModel.queryAndStoreResults(promptToSend)
                                            withContext(Dispatchers.Main) {
                                                chatViewModel.setRagContext(
                                                    ragContext.ifBlank { null },
                                                    ragViewModel.lastRagResults.value
                                                )
                                                chatViewModel.sendTextMessage(promptToSend)
                                            }
                                        }
                                    } else {
                                        if (!hasAttachedDoc && !hasRags) {
                                            chatViewModel.clearRagContext()
                                        }
                                        // Yield one frame so composer collapse & IME hide commit smoothly without jank
                                        scope.launch {
                                            kotlinx.coroutines.yield()
                                            chatViewModel.sendTextMessage(promptToSend)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

    val isImageInputMode = isImageModelLoaded &&
        (!isTextModelLoaded || chatState.generationType == ModelType.IMAGE_GENERATION)

    val displayModelLabel = remember(currentModelName, activityState.modelName) {
        if (currentModelName != "Select model") currentModelName
        else activityState.modelName.takeIf { it.isNotBlank() }?.let { activeId ->
            when {
                activeId.equals("kilo-auto/free", ignoreCase = true) ||
                    activeId.equals("free-kilo-auto-free", ignoreCase = true) -> "Auto Free"
                activeId.equals("openrouter/free", ignoreCase = true) ||
                    activeId.equals("free-openrouter-free", ignoreCase = true) -> "OpenRouter Free"
                else -> com.bit.api.free.FreeModelCatalog.find(activeId)?.modelName ?: activeId
            }
        } ?: "Select model"
    }

    val allMessages = chatViewModel.messages
    val latestTurnChanges = remember(allMessages.size, allMessages.lastOrNull()?.msgId, isRunActive) {
        if (isRunActive) emptyList()
        else {
            val tailSteps = allMessages.asReversed()
                .takeWhile { it.role != com.bit.models.messages.Role.User }
                .flatMap { it.toolChainSteps.orEmpty() }
            com.bit.agent.harness.coding.SessionChangesTracker.extractTurnFileChanges(tailSteps)
                .filter { !it.isDirectory }
        }
    }
    val latestAnswerText = remember(allMessages.size, allMessages.lastOrNull()?.msgId) {
        allMessages.lastOrNull { it.role == com.bit.models.messages.Role.Assistant }?.content?.content.orEmpty()
    }
    val afterRunViewable = remember(latestTurnChanges, latestAnswerText, isRunActive) {
        if (isRunActive) null
        else com.bit.ui.run.RunStreamMapper.detectPrimaryViewable(latestTurnChanges, latestAnswerText)
    }
    val openBrowser = com.bit.ui.components.LocalOpenBrowser.current
    val openEditor = com.bit.ui.screen.workspace.LocalOpenEditor.current
    val density = LocalDensity.current
    val isImeVisible = WindowInsets.ime.getBottom(density) > 0
    val reduceMotionComposer = com.bit.ui.motion.LocalBitMotionPolicy.current.reduceMotion

    LaunchedEffect(config.showDynamicWindow) {
        if (config.showDynamicWindow && composerState != com.bit.ui.composer.ComposerState.Collapsed) {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
            composerState = com.bit.ui.composer.ComposerState.Collapsed
        }
    }

    val composerHandoffProgress by animateFloatAsState(
        targetValue = if (config.showDynamicWindow) 1f else 0f,
        animationSpec = if (reduceMotionComposer) snap() else com.bit.ui.theme.Motion.content(),
        label = "composer_model_sheet_handoff"
    )
    val handoffSlidePx = with(density) { 48.dp.toPx() }

    openAfterRunFilesDialog?.let { files ->
        com.bit.ui.run.FilesChangedDialog(
            files = files,
            workspaceRoot = chatViewModel.getActiveProjectRoot(),
            onOpenFile = { path -> openEditor(path) },
            onUndoAll = { chatViewModel.undoLastAgentTurn() },
            onDismiss = { openAfterRunFilesDialog = null }
        )
    }

    com.bit.ui.composer.BitComposerOverlay(
        composerState = composerState,
        onExpand = { composerState = com.bit.ui.composer.ComposerState.Expanded },
        onCollapse = { composerState = com.bit.ui.composer.ComposerState.Collapsed },
        value = value,
        onValueChange = { next ->
            val insertedDelta = next.length - value.length
            suppressSlashAfterPaste = if (insertedDelta >= 3 && next.contains('/')) {
                true
            } else if (next.isEmpty() || (insertedDelta in 0..2 && next.endsWith("/"))) {
                false
            } else {
                suppressSlashAfterPaste
            }
            updateValue(next)
            chatViewModel.syncDictationManualEdit(next)
        },
        isRunning = isRunActive,
        hasAttachments = pendingImages.isNotEmpty() || pendingFiles.isNotEmpty(),
        attachedSkillName = attachedSkill?.name,
        isImageMode = isImageInputMode,
        isPlanMode = isPlanMode,
        isWaitingForQuestion = isWaitingForQuestion,
        isModelLoading = isOfflineModelLoading,
        loadingModelName = loadingModelName,
        onClearPlanMode = { chatViewModel.setPlanMode(false) },
        onFocusStateChanged = { isComposerFocused = it },
        focusRequester = composerFocusRequester,
        liquidState = liquidState,
        backdrop = backdrop,
        ignoreImeInsets = config.showDynamicWindow,
        modifier = Modifier.graphicsLayer {
            alpha = (1f - composerHandoffProgress * 1.35f).coerceIn(0f, 1f)
            translationY = composerHandoffProgress * handoffSlidePx
        },
        workspaceLabel = projectName ?: "No workspace",
        onWorkspaceClick = onOpenProjectPicker,
        modelLabel = displayModelLabel,
        onModelClick = {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
            composerState = com.bit.ui.composer.ComposerState.Collapsed
            chatViewModel.showDynamicWindow()
        },
        approvalModeLabel = approvalMode.shortLabel,
        isTurboApproval = approvalMode == com.bit.agent.approval.ApprovalMode.TURBO,
        onPermissionClick = { showPermissionPicker = true },
        isOfflineOnly = isOfflineOnly,
        onToggleOperatingMode = null,
        onAttachClick = { showAttachmentSheet = true },
        onMicClick = {
            if (isSttRecording) {
                chatViewModel.stopSttRecording { }
            } else {
                val hasPermission = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                if (hasPermission) {
                    val requiresCactus = isOfflineOnly ||
                        sttEngineMode == com.bit.data.AppSettingsDataStore.SttEngineMode.CACTUS_WHISTLE
                    val hasCactus = com.bit.stt.CactusSttEngine.hasModelFiles(context)
                    val hasPlatform = !requiresCactus && android.speech.SpeechRecognizer.isRecognitionAvailable(context)
                    if ((requiresCactus && !hasCactus) || (!requiresCactus && !hasPlatform && !hasCactus)) {
                        showSttDownloadDialog = true
                    } else {
                        chatViewModel.startSttRecording(initialDraft = value, offlineOnly = isOfflineOnly)
                    }
                } else {
                    val prefs = context.getSharedPreferences("bit_ui_prefs", android.content.Context.MODE_PRIVATE)
                    if (!prefs.getBoolean("mic_explainer_shown", false)) {
                        showMicPermissionExplainer = true
                    } else {
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }
            }
        },
        onLiveVoiceClick = launchLiveVoice,
        onSendClick = handleSendMessage,
        onStopClick = { chatViewModel.stop() },
        onClearAttachedSkill = { attachedSkill = null },
        visualTransformation = slashVisualTransformation,
        topBanners = {
            val reduceMotionBanners = com.bit.ui.motion.LocalBitMotionPolicy.current.reduceMotion
            val isGeneratingImageBanner = chatState.isGenerating &&
                (chatState.generationType == ModelType.IMAGE_GENERATION || isImageInputMode)

            AnimatedVisibility(
                visible = isGeneratingImageBanner,
                enter = if (reduceMotionBanners) EnterTransition.None else fadeIn(tween(150)) + expandVertically(),
                exit = if (reduceMotionBanners) ExitTransition.None else fadeOut(tween(120)) + shrinkVertically()
            ) {
                val streamingState by chatViewModel.streamingState.collectAsStateWithLifecycle()
                var bannerElapsedSec by remember { mutableLongStateOf(0L) }
                LaunchedEffect(isGeneratingImageBanner) {
                    if (!isGeneratingImageBanner) return@LaunchedEffect
                    val t0 = System.currentTimeMillis()
                    while (true) {
                        bannerElapsedSec = ((System.currentTimeMillis() - t0) / 1000L).coerceAtLeast(0L)
                        kotlinx.coroutines.delay(500L)
                    }
                }
                val pctSuffix = if (streamingState.imageProgress > 0.02f && streamingState.imageProgress < 1f) {
                    " · ${(streamingState.imageProgress * 100).toInt()}%"
                } else ""
                val scheme = MaterialTheme.colorScheme
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = scheme.surfaceContainerHigh.copy(alpha = 0.88f),
                    border = androidx.compose.foundation.BorderStroke(0.75.dp, scheme.outlineVariant.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        androidx.compose.material3.CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 1.8.dp,
                            color = scheme.primary
                        )
                        Text(
                            text = "Generating image$pctSuffix",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "${bannerElapsedSec}s",
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = scheme.onSurfaceVariant
                        )
                        TextButton(
                            onClick = { chatViewModel.stop() },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.heightIn(min = 28.dp)
                        ) {
                            Text("Stop", color = scheme.error, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = showOfflineNoticeBanner && isOfflineOnly,
                enter = if (reduceMotionBanners) EnterTransition.None else fadeIn(tween(150)) + expandVertically(),
                exit = if (reduceMotionBanners) ExitTransition.None else fadeOut(tween(120)) + shrinkVertically()
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = androidx.compose.foundation.BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Offline mode blocks web & remote providers",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = {
                                chatViewModel.setAppMode(com.bit.data.AppMode.BOTH)
                                showOfflineNoticeBanner = false
                            }
                        ) {
                            Text("Switch", color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = otherActiveRuns.isNotEmpty() &&
                    !isImeVisible &&
                    composerState == com.bit.ui.composer.ComposerState.Collapsed,
                enter = if (reduceMotionBanners) EnterTransition.None else fadeIn(tween(180)) + expandVertically(com.bit.ui.composer.ComposerMotion.ExpandSpringIntSize),
                exit = if (reduceMotionBanners) ExitTransition.None else fadeOut(tween(120)) + shrinkVertically(com.bit.ui.composer.ComposerMotion.CollapseSpringIntSize)
            ) {
                val activeRun = otherActiveRuns.firstOrNull()
                if (activeRun != null) {
                    val isWaiting = activeRun.status == com.bit.agent.run.ChatRunStatus.WAITING_APPROVAL
                    val ext = MaterialTheme.extendedColors
                    val scheme = MaterialTheme.colorScheme
                    Surface(
                        onClick = { chatViewModel.loadChat(activeRun.chatId) },
                        shape = RoundedCornerShape(16.dp),
                        color = if (isWaiting) scheme.surfaceContainerHigh else scheme.surfaceContainer,
                        border = androidx.compose.foundation.BorderStroke(
                            0.5.dp,
                            if (isWaiting) ext.warning.copy(alpha = 0.45f) else scheme.outlineVariant
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (isWaiting) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(ext.warning)
                                )
                            } else {
                                androidx.compose.material3.CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = scheme.primary
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = activeRun.title.ifBlank { "Background task" },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (isWaiting) "Needs your approval · Tap to review" else activeRun.statusLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isWaiting) ext.warning else scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = "Switch",
                                style = MaterialTheme.typography.labelMedium,
                                color = scheme.primary
                            )
                        }
                    }
                }
            }

            // Plan Ready Card: floats directly above composer; hides while keyboard/expanded card is up or in Offline Chatbot mode
            AnimatedVisibility(
                visible = !isOfflineOnly &&
                    activePlan?.isPlanReady == true &&
                    !isRunActive &&
                    !isImeVisible &&
                    composerState == com.bit.ui.composer.ComposerState.Collapsed,
                enter = if (reduceMotionBanners) EnterTransition.None else fadeIn(tween(180)) + expandVertically(com.bit.ui.composer.ComposerMotion.ExpandSpringIntSize),
                exit = if (reduceMotionBanners) ExitTransition.None else fadeOut(tween(120)) + shrinkVertically(com.bit.ui.composer.ComposerMotion.CollapseSpringIntSize)
            ) {
                activePlan?.let { plan ->
                    com.bit.ui.run.PlanReadyCard(
                        plan = plan,
                        onOpenPlan = { chatViewModel.openPlanPage() },
                        onBuildClick = { chatViewModel.buildActivePlan() },
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }
            }

            AnimatedVisibility(config.showModelList && installedModels.isNotEmpty()) {
                ModelList(
                    installedModels = installedModels,
                    currentModelID = currentModelID,
                    onClickListener = { selectedModel ->
                        if (currentModelID == selectedModel.id) {
                            llmModelViewModel.unloadModel()
                            chatViewModel.hideModelList()
                        } else {
                            llmModelViewModel.loadModel(selectedModel)
                            onModelSelectedNavigate(selectedModel)
                            chatViewModel.hideModelList()
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = Standards.SpacingSm)
                        .background(
                            MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(16.dp)
                        )
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant,
                            RoundedCornerShape(16.dp)
                        ),
                    maxHeight = 200.dp
                )
            }

            if (queuedMessages.isNotEmpty()) {
                com.bit.ui.components.MessageQueueCard(
                    queue = queuedMessages,
                    onRemove = { chatViewModel.removeQueuedMessage(it) },
                    onSendNow = { chatViewModel.sendQueuedMessageNow(it) },
                    onEdit = { item ->
                        chatViewModel.removeQueuedMessage(item.id)
                        updateValue(if (value.isBlank()) item.text else "$value\n${item.text}")
                    },
                    modifier = Modifier.padding(bottom = Standards.SpacingSm)
                )
            }

            AnimatedVisibility(
                visible = activeQuestionBatch != null && !isQuestionPanelCollapsed,
                enter = fadeIn(tween(180)) + expandVertically(tween(200)),
                exit = fadeOut(tween(140)) + shrinkVertically(tween(180))
            ) {
                activeQuestionBatch?.let { batch ->
                    com.bit.ui.components.AskUserDockedPanel(
                        batch = batch,
                        onSubmit = { answers, skipped ->
                            chatViewModel.submitQuestionBatch(answers, skipped)
                        },
                        onCollapse = { chatViewModel.collapseQuestionPanel() },
                        modifier = Modifier.padding(bottom = Standards.SpacingSm)
                    )
                }
            }

            if (composerState == com.bit.ui.composer.ComposerState.Expanded && showMentionSuggestions && activeMention != null) {
                com.bit.ui.components.MentionSuggestionsSheet(
                    files = workspaceMentionFiles,
                    query = activeMention.second,
                    visible = true,
                    onPick = { pickedPath ->
                        val start = activeMention.first.coerceIn(0, value.length)
                        val prefix = value.substring(0, start)
                        updateValue("$prefix@$pickedPath ")
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            } else if (composerState == com.bit.ui.composer.ComposerState.Expanded && showSlashSuggestions && !suppressSlashAfterPaste) {
                com.bit.ui.components.SlashSuggestionsSheet(
                    menu = activeMenuQuery,
                    skills = allSkills,
                    workspaceSkills = workspaceSkills,
                    expanded = true,
                    onPick = { entry ->
                        val typing = activeMenuQuery as? com.bit.skills.SlashCommandResolver.MenuQuery.Typing
                        val rest = if (typing != null) {
                            com.bit.skills.SlashCommandResolver.textAround(value, typing.start, typing.end)
                        } else {
                            ""
                        }
                        when (val decision = com.bit.skills.SlashCommandResolver.pick(entry.command, rest, entry.kind)) {
                            is com.bit.skills.SlashCommandResolver.Pick.Send -> {
                                updateValue(decision.keep)
                                focusManager.clearFocus(force = true)
                                keyboardController?.hide()
                                composerState = com.bit.ui.composer.ComposerState.Collapsed
                                chatViewModel.sendChat(decision.text)
                            }
                            is com.bit.skills.SlashCommandResolver.Pick.AttachSkill -> {
                                val backing = entry.backingSkill
                                if (backing != null) {
                                    attachedSkill = backing
                                    updateValue(decision.leftover)
                                } else {
                                    updateValue(
                                        if (decision.leftover.isNotBlank()) "/${decision.slug} ${decision.leftover}" else "/${decision.slug} "
                                    )
                                }
                            }
                            is com.bit.skills.SlashCommandResolver.Pick.Insert -> {
                                updateValue(decision.text)
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            openInProjectSuggestion?.let { suggestion ->
                OpenInProjectSuggestionCard(
                    suggestion = suggestion,
                    onConfirm = { chatViewModel.confirmOpenInProject() },
                    onDismiss = { chatViewModel.dismissOpenInProjectSuggestion() },
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }
        },
        expandedAttachments = {
            if (pendingImages.isNotEmpty() || pendingFiles.isNotEmpty() || isRagProcessing || isAttachmentImporting) {
                Box(modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp)) {
                    AttachmentRow(
                        attachedImages = pendingImages,
                        attachedFiles = pendingFiles,
                        isProcessing = isRagProcessing || isAttachmentImporting,
                        onRemoveImage = { chatViewModel.removePendingImage(it) },
                        onRemoveFile = { chatViewModel.removePendingFile(it) }
                    )
                }
            }
            if (attachedSkill != null) {
                AttachedSkillChip(
                    skill = attachedSkill!!,
                    onRemove = { attachedSkill = null },
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                )
            }
        },
        sttActiveContent = if (isSttRecording || isSttTranscribing || !liveDictation.errorMessage.isNullOrBlank()) {
            {
                val reduceMotionStt = com.bit.ui.motion.LocalBitMotionPolicy.current.reduceMotion
                val dictationErr = liveDictation.errorMessage
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (dictationErr != null) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    border = androidx.compose.foundation.BorderStroke(
                        0.5.dp,
                        if (dictationErr != null) {
                            MaterialTheme.colorScheme.error.copy(alpha = 0.4f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                        }
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (dictationErr != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = dictationErr,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                            TextButton(
                                onClick = {
                                    chatViewModel.dismissDictationError()
                                    chatViewModel.startSttRecording(initialDraft = value, offlineOnly = isOfflineOnly)
                                }
                            ) {
                                Text("Retry", color = MaterialTheme.colorScheme.onErrorContainer)
                            }
                            IconButton(
                                onClick = { chatViewModel.dismissDictationError() },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = TnIcons.X,
                                    contentDescription = "Dismiss error",
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            ActionButton(
                                onClickListener = { chatViewModel.cancelSttRecording() },
                                icon = TnIcons.X,
                                contentDescription = "Cancel dictation",
                                modifier = Modifier.size(34.dp),
                                colors = IconButtonDefaults.filledIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.errorContainer,
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                                )
                            )

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 12.dp)
                            ) {
                                if (isSttTranscribing) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "Finishing...",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1
                                    )
                                } else {
                                    if (reduceMotionStt) {
                                        val infiniteTransition = androidx.compose.animation.core.rememberInfiniteTransition(label = "stt_dot")
                                        val dotAlpha by infiniteTransition.animateFloat(
                                            initialValue = 0.45f,
                                            targetValue = 1f,
                                            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                                                animation = tween(900),
                                                repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
                                            ),
                                            label = "stt_dot_alpha"
                                        )
                                        Box(
                                            modifier = Modifier
                                                .size(9.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.primary.copy(alpha = dotAlpha))
                                        )
                                    } else {
                                        EqualizerBars(
                                            amplitude = sttAmplitude,
                                            modifier = Modifier.width(26.dp).height(18.dp),
                                            activeColor = MaterialTheme.colorScheme.primary,
                                            barCount = 4,
                                            barWindowMs = 75L
                                        )
                                    }
                                    Text(
                                        text = if (isOfflineOnly) "Listening offline" else "Listening",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1
                                    )
                                }
                            }

                            ActionButton(
                                onClickListener = { chatViewModel.stopSttRecording { } },
                                icon = TnIcons.Check,
                                contentDescription = "Finish dictation",
                                modifier = Modifier.size(34.dp),
                                colors = IconButtonDefaults.filledIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                enabled = !isSttTranscribing
                            )
                        }
                    }
                }
            }
        } else null
    )

    if (showMicPermissionExplainer) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showMicPermissionExplainer = false },
            title = { Text("Voice dictation") },
            text = { Text("BIT uses your microphone to stream your voice directly into the message box so you can edit before sending.") },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        showMicPermissionExplainer = false
                        context.getSharedPreferences("bit_ui_prefs", android.content.Context.MODE_PRIVATE)
                            .edit()
                            .putBoolean("mic_explainer_shown", true)
                            .apply()
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                ) {
                    Text("Continue")
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { showMicPermissionExplainer = false }) {
                    Text("Not now")
                }
            }
        )
    }
}

@Composable
private fun ComposerIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit
) {
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun AttachedSkillChip(
    skill: com.bit.models.Skill,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier
) {
    val slug = remember(skill) { com.bit.skills.SkillManager.getSkillSlug(skill) }
    val iconVector = remember(skill.icon) {
        when (skill.icon) {
            "mcp" -> TnIcons.Mcp
            "search" -> TnIcons.Search
            "storage" -> TnIcons.Database
            "terminal" -> TnIcons.Terminal
            "code" -> TnIcons.Code
            else -> TnIcons.Code
        }
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .border(
                1.dp,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                RoundedCornerShape(8.dp)
            )
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .background(
                    MaterialTheme.colorScheme.surfaceContainerHigh,
                    RoundedCornerShape(4.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = iconVector,
                contentDescription = null,
                modifier = Modifier.size(12.dp),
                tint = MaterialTheme.colorScheme.primary
            )
        }

        Text(
            text = slug,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.SemiBold
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(CircleShape)
                .clickable { onRemove() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = TnIcons.X,
                contentDescription = "Remove skill",
                modifier = Modifier.size(12.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun EqualizerBars(
    amplitude: Float,
    modifier: Modifier = Modifier,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    barCount: Int = 20,
    barWindowMs: Long = 80L
) {
    val bars = remember { mutableStateOf(FloatArray(barCount)) }
    val currentAmplitude by rememberUpdatedState(amplitude)
    LaunchedEffect(Unit) {
        while (true) {
            val current = bars.value
            val next = FloatArray(barCount)
            for (i in 0 until barCount - 1) {
                next[i] = current[i + 1]
            }
            next[barCount - 1] = currentAmplitude.coerceIn(0f, 1f)
            bars.value = next
            delay(barWindowMs)
        }
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
    ) {
        val currentBars = bars.value
        for (i in currentBars.indices) {
            val raw = currentBars[i]
            val target = (0.1f + raw * 0.9f).coerceIn(0.1f, 1f)
            val animated by animateFloatAsState(
                targetValue = target,
                animationSpec = tween(durationMillis = 100),
                label = "bar_$i",
            )
            Spacer(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight(animated)
                    .background(
                        color = activeColor.copy(alpha = 0.3f + animated * 0.7f),
                        shape = RoundedCornerShape(1.5.dp),
                    ),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AfterRunFloatingActionsBar(
    changes: List<com.bit.agent.harness.coding.SessionFileChange>,
    viewable: com.bit.ui.run.ViewableArtifact?,
    onViewChanges: () -> Unit,
    onUndo: () -> Unit,
    onOpenArtifact: (com.bit.ui.run.ViewableArtifact) -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val totalAdded = remember(changes) { changes.sumOf { it.added } }
    val totalRemoved = remember(changes) { changes.sumOf { it.removed } }

    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.Start),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (changes.isNotEmpty()) {
            Surface(
                onClick = onViewChanges,
                shape = CircleShape,
                color = scheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, scheme.outlineVariant),
                shadowElevation = 3.dp,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "View changes",
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onSurface
                    )
                    if (totalAdded > 0) {
                        Text(
                            text = "+$totalAdded",
                            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                            color = ext.positive,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (totalRemoved > 0) {
                        Text(
                            text = "-$totalRemoved",
                            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                            color = scheme.error,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            Surface(
                onClick = onUndo,
                shape = CircleShape,
                color = scheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, scheme.outlineVariant),
                shadowElevation = 3.dp,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Undo",
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onSurface
                    )
                }
            }
        }

        viewable?.let { artifact ->
            Surface(
                onClick = { onOpenArtifact(artifact) },
                shape = CircleShape,
                color = scheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, scheme.outlineVariant),
                shadowElevation = 3.dp,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (artifact.isWebPreview) "Preview" else artifact.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.primary
                    )
                }
            }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun AddAttachmentBottomSheet(
    show: Boolean,
    onDismiss: () -> Unit,
    isPlanMode: Boolean = false,
    onSelectPlanMode: (Boolean) -> Unit = {},
    onLiveVoiceClick: () -> Unit = {},
    onModelClick: () -> Unit,
    onGalleryClick: () -> Unit,
    onFilesClick: () -> Unit,
    canAttachImages: Boolean = true,
    imagesDisabledReason: String? = null,
    canAttachDocuments: Boolean = true,
    documentsDisabledReason: String? = null,
    toolCallingEnabled: Boolean,
    isWebSearchEnabled: Boolean,
    onWebSearchToggle: (Boolean) -> Unit,
    isMemoryEnabled: Boolean,
    onMemoryClick: () -> Unit,
    isRagEnabled: Boolean,
    onRagClick: () -> Unit,
    activePluginCount: Int,
    onPluginClick: () -> Unit,
    activeSkillCount: Int = 0,
    onSkillsClick: () -> Unit = {},
    isThinkingEnabled: Boolean,
    onThinkingToggle: (Boolean) -> Unit,
    isDualPlanning: Boolean = false,
    onDualPlanningToggle: () -> Unit = {},
    isIncognito: Boolean = false,
    onIncognitoToggle: () -> Unit = {},
    approvalModeLabel: String = "Ask",
    onPermissionClick: () -> Unit = {},
    isOfflineOnly: Boolean = false,
    onOperatingModeChange: (com.bit.data.AppMode) -> Unit = {},
    onOfflineNetworkAttempt: () -> Unit = {}
) {
    if (show) {
        val context = LocalContext.current
        val haptics = com.bit.ui.theme.LocalBitHaptics.current
        val tiles = com.bit.ui.components.defaultTiles(
            photos = {
                if (canAttachImages) {
                    onGalleryClick()
                } else {
                    haptics.action()
                    imagesDisabledReason?.let {
                        com.bit.ui.components.BitToastManager.showInfo(it)
                    }
                }
            },
            files = {
                if (canAttachDocuments) {
                    onFilesClick()
                } else {
                    haptics.action()
                    documentsDisabledReason?.let {
                        com.bit.ui.components.BitToastManager.showInfo(it)
                    }
                }
            },
            models = null,
            voice = null,
            photosEnabled = canAttachImages,
            filesEnabled = canAttachDocuments
        )
        val toggles = buildList {
            if (!isOfflineOnly && toolCallingEnabled) {
                add(com.bit.ui.components.ToggleItem("Web search", isWebSearchEnabled, onWebSearchToggle))
            }
            add(com.bit.ui.components.ToggleItem("Workspace docs & RAG", isRagEnabled) { onRagClick() })
            add(com.bit.ui.components.ToggleItem("Extended thinking", isThinkingEnabled, onThinkingToggle))
            if (!isOfflineOnly) {
                add(com.bit.ui.components.ToggleItem("Double-check plan", isDualPlanning) { onDualPlanningToggle() })
            }
            add(com.bit.ui.components.ToggleItem("Private chat (don't save memory)", isIncognito) { onIncognitoToggle() })
        }
        val links = buildList {
            if (!isOfflineOnly && toolCallingEnabled) {
                add(
                    com.bit.ui.components.LinkItem(
                        title = "Installed skills",
                        value = if (activeSkillCount > 0) "$activeSkillCount enabled" else "None",
                        onClick = onSkillsClick
                    )
                )
                add(
                    com.bit.ui.components.LinkItem(
                        title = "Tool access",
                        value = if (activePluginCount > 0) "$activePluginCount active" else "Automatic",
                        onClick = onPluginClick
                    )
                )
            }
            add(
                com.bit.ui.components.LinkItem(
                    title = "Saved memory",
                    value = if (isMemoryEnabled) "On" else "Off",
                    onClick = onMemoryClick
                )
            )
            if (!isOfflineOnly) {
                add(
                    com.bit.ui.components.LinkItem(
                        title = "Permissions",
                        value = approvalModeLabel,
                        onClick = onPermissionClick
                    )
                )
            }
        }
        com.bit.ui.components.AddToChatSheet(
            planMode = isPlanMode,
            onPlanMode = { enabled ->
                onSelectPlanMode(enabled)
                onDismiss()
            },
            tiles = tiles,
            toggles = toggles,
            links = links,
            onDismiss = onDismiss,
            isOfflineOnly = isOfflineOnly
        )
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun ChatSkillsBottomSheet(
    show: Boolean,
    skills: List<com.bit.models.Skill>,
    onDismiss: () -> Unit,
    onPickSkill: (com.bit.models.Skill) -> Unit,
    onManageSkills: () -> Unit
) {
    if (!show) return
    val scheme = MaterialTheme.colorScheme
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = scheme.surfaceContainerHigh
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Installed Skills (${skills.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface
                )
                TextButton(onClick = onManageSkills) {
                    Text("Manage")
                }
            }
            Spacer(Modifier.height(6.dp))
            if (skills.isEmpty()) {
                Text(
                    text = "No enabled skills found. Add skills in Settings > Skills or place SKILL.md inside .agent/skills.",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 18.dp)
                )
            } else {
                androidx.compose.foundation.lazy.LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(
                        items = skills,
                        key = { "${it.id}_${com.bit.skills.SkillManager.getSkillSlug(it)}" }
                    ) { skill ->
                        val slug = com.bit.skills.SkillManager.getSkillSlug(skill)
                        val originLabel = when {
                            skill.id.startsWith("workspace-") || skill.id.startsWith("ws-skill-") -> "Workspace"
                            !skill.isBuiltIn -> "Installed"
                            else -> "Built-in"
                        }
                        Surface(
                            onClick = { onPickSkill(skill) },
                            shape = RoundedCornerShape(14.dp),
                            color = scheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            if (originLabel == "Built-in") scheme.tertiaryContainer
                                            else scheme.primaryContainer
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = TnIcons.Code,
                                        contentDescription = null,
                                        tint = if (originLabel == "Built-in") scheme.onTertiaryContainer else scheme.onPrimaryContainer,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "/$slug",
                                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
                                            color = scheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Surface(
                                            shape = CircleShape,
                                            color = scheme.surfaceContainerHighest
                                        ) {
                                            Text(
                                                text = originLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = scheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    if (skill.description.isNotBlank()) {
                                        Text(
                                            text = skill.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = scheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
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

@Composable
private fun AttachmentRow(
    attachedImages: List<com.bit.util.FileAttachments.ImageAttachment>,
    attachedFiles: List<com.bit.util.FileAttachments.FileAttachment>,
    isProcessing: Boolean,
    onRemoveImage: (String) -> Unit,
    onRemoveFile: (String) -> Unit
) {
    if (attachedImages.isNotEmpty() || attachedFiles.isNotEmpty() || isProcessing) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 4.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            attachedImages.forEach { img ->
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                ) {
                    val bitmap = remember(img.storedFilePath) {
                        runCatching {
                            val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = 4 }
                            android.graphics.BitmapFactory.decodeFile(img.storedFilePath, opts)
                        }.getOrNull()
                    }
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = img.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Icon(
                        imageVector = TnIcons.X,
                        contentDescription = "Remove",
                        modifier = Modifier
                            .size(16.dp)
                            .align(Alignment.TopEnd)
                            .clickable { onRemoveImage(img.id) }
                            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.7f), CircleShape)
                            .padding(2.dp),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            attachedFiles.forEach { file ->
                Row(
                    modifier = Modifier
                        .height(32.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = if (file.workspacePath != null) TnIcons.Folder else TnIcons.FileText,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = file.name,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 120.dp)
                    )
                    Text(
                        text = file.sizeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                    Icon(
                        imageVector = TnIcons.X,
                        contentDescription = "Remove",
                        modifier = Modifier
                            .size(14.dp)
                            .clickable { onRemoveFile(file.id) },
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (isProcessing) {
                Row(
                    modifier = Modifier
                        .height(32.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Reading…",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun OpenInProjectSuggestionCard(
    suggestion: com.bit.viewmodel.ChatViewModel.OpenInProjectSuggestion,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = TnIcons.Folder,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = "Project tool requested: ${suggestion.toolName}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Text(
                text = "Workspace tools (file editing, shell execution, subagents) require an Agent project. Would you like to open this in a project?",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) {
                    Text("Dismiss")
                }
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(onClick = onConfirm) {
                    Text("Open in a project")
                }
            }
        }
    }
}

@Composable
fun ActivityStatusLine(
    activityState: com.bit.viewmodel.AgentActivityState,
    onSwitchModel: () -> Unit,
    onRetry: () -> Unit = {},
    isWaitingApproval: Boolean = false,
    onStop: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val reduceMotion = com.bit.ui.motion.LocalBitMotionPolicy.current.reduceMotion
    val transitionSpec: ContentTransform = if (reduceMotion) {
        fadeIn(animationSpec = snap()) togetherWith fadeOut(animationSpec = snap())
    } else {
        fadeIn(animationSpec = tween(200)) togetherWith fadeOut(animationSpec = tween(200))
    }

    val labelColor = if (isWaitingApproval) {
        com.bit.ui.theme.AppleTokens.warning
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (isWaitingApproval) {
            Icon(
                imageVector = TnIcons.Shield,
                contentDescription = "Waiting for approval",
                tint = com.bit.ui.theme.AppleTokens.warning,
                modifier = Modifier.size(16.dp)
            )
        } else {
            if (reduceMotion) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                )
            } else {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 1.75.dp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        val displayStatus = if (isWaitingApproval) "Waiting for approval" else activityState.statusText
        AnimatedContent(
            targetState = displayStatus,
            transitionSpec = { transitionSpec },
            label = "activity_status_crossfade",
            modifier = Modifier.weight(1f)
        ) { targetText ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = targetText,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isWaitingApproval) FontWeight.SemiBold else FontWeight.Medium,
                    color = labelColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (activityState.elapsedSec > 0 && !isWaitingApproval) {
                    Text(
                        text = "${activityState.elapsedSec}s",
                        style = com.bit.ui.theme.AppleTokens.Typography.tabularCounter,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun ProjectPickerBottomSheet(
    currentProjectId: String?,
    isGenerating: Boolean,
    onSelectProject: (com.bit.models.project.ProjectEntity) -> Unit,
    onClearProject: () -> Unit,
    onOpenWorkspaces: () -> Unit,
    onDismiss: () -> Unit
) {
    var projects by remember { mutableStateOf<List<com.bit.models.project.ProjectEntity>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        projects = withContext(Dispatchers.IO) {
            runCatching { com.bit.data.VaultManager.chatRepo?.getAllProjects().orEmpty() }.getOrDefault(emptyList())
        }
        isLoading = false
    }

    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "Active Project",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Choose which workspace folder the agent edits",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(
                    onClick = onOpenWorkspaces,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Workspaces")
                }
            }

            if (isGenerating) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Text(
                        text = "Project switching is locked while the agent run is active.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            // Unbind option ("No project")
            val noProjectSelected = currentProjectId.isNullOrBlank()
            Surface(
                onClick = { if (!isGenerating) onClearProject() },
                enabled = !isGenerating,
                shape = RoundedCornerShape(12.dp),
                color = if (noProjectSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                else MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = TnIcons.Message,
                        contentDescription = null,
                        tint = if (noProjectSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "No project (Chat only)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (noProjectSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "General conversation without folder binding",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (noProjectSelected) {
                        Icon(
                            imageVector = TnIcons.Check,
                            contentDescription = "Selected",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            if (isLoading) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                }
            } else if (projects.isEmpty()) {
                Text(
                    text = "No projects yet. Open Workspaces to create or clone one.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(projects, key = { it.id }) { proj ->
                        val isSelected = proj.id == currentProjectId
                        Surface(
                            onClick = { if (!isGenerating) onSelectProject(proj) },
                            enabled = !isGenerating,
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            else MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 52.dp)
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = TnIcons.Folder,
                                    contentDescription = null,
                                    tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = proj.name.ifBlank { proj.relativePath },
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (proj.relativePath.isNotBlank()) {
                                        Text(
                                            text = proj.relativePath,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = TnIcons.Check,
                                        contentDescription = "Active",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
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
