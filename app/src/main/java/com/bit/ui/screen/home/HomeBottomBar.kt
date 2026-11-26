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
    if (afterSlash.contains(" ") || afterSlash.contains("\n")) return null

    return SlashMatch(
        slashIndex = lastSlash,
        query = afterSlash.trim(),
        range = lastSlash until text.length
    )
}

internal class SlashCommandVisualTransformation(
    private val badgeBackground: Color,
    private val badgeContentColor: Color
) : VisualTransformation {
    private val commandRegex = Regex("""(?<=^|\s)/(?:[a-zA-Z0-9_-]*)""")

    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        if (!raw.contains("/")) {
            return TransformedText(text, OffsetMapping.Identity)
        }

        val builder = AnnotatedString.Builder(raw)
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
    liquidState: LiquidState? = null
) {
    val context = LocalContext.current
    var showSttDownloadDialog by remember { mutableStateOf(false) }
    var showProjectPickerSheet by remember { mutableStateOf(false) }
    var value by remember { mutableStateOf("") }
    var attachedSkill by remember { mutableStateOf<com.bit.models.Skill?>(null) }
    var isInputExpanded by remember { mutableStateOf(false) }

    val allSkills by remember { com.bit.skills.SkillManager.getInstance(context).skills }.collectAsStateWithLifecycle(emptyList())
    val activeSlash = remember(value) { findActiveSlash(value) }
    val showSlashSuggestions = remember(activeSlash, attachedSkill) {
        attachedSkill == null && activeSlash != null
    }
    val slashQuery = remember(activeSlash) { activeSlash?.query ?: "" }
    val filteredBuiltins = remember(slashQuery) {
        val builtins = com.bit.skills.SlashCommandResolver.BUILTIN_COMMANDS
        if (slashQuery.isBlank()) builtins
        else builtins.filter {
            it.command.removePrefix("/").contains(slashQuery, ignoreCase = true) ||
                it.description.contains(slashQuery, ignoreCase = true)
        }
    }
    val filteredSkills = remember(allSkills, slashQuery) {
        val active = allSkills.filter { it.enabled }.distinctBy { it.id }
        if (slashQuery.isBlank()) {
            active.take(8)
        } else {
            active.filter { skill ->
                com.bit.skills.SkillManager.getSkillSlug(skill).contains(slashQuery, ignoreCase = true) ||
                skill.id.removePrefix("skill-").contains(slashQuery, ignoreCase = true) ||
                skill.name.contains(slashQuery, ignoreCase = true) ||
                skill.description.contains(slashQuery, ignoreCase = true)
            }.take(8)
        }
    }

    val badgeBg = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f)
    val badgeFg = MaterialTheme.colorScheme.primary
    val slashVisualTransformation = remember(badgeBg, badgeFg) {
        SlashCommandVisualTransformation(badgeBg, badgeFg)
    }
    val isSttRecording by chatViewModel.isSttRecording.collectAsStateWithLifecycle()
    val isSttTranscribing by chatViewModel.isSttTranscribing.collectAsStateWithLifecycle()
    val sttAmplitude by chatViewModel.sttAmplitude.collectAsStateWithLifecycle()

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            chatViewModel.startSttRecording()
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
    val approvalMode by chatViewModel.approvalMode.collectAsStateWithLifecycle()
    val steeringMode by chatViewModel.currentSteeringMode.collectAsStateWithLifecycle()

    val currentModelName = remember(currentModelID, installedModels) {
        val id = currentModelID
        if (id.isBlank() || id.contains("auto", ignoreCase = true)) "Auto"
        else installedModels.firstOrNull { it.id == id }?.modelName ?: id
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
    var attachedImages by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var attachedFiles by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var lastSendTime by remember { mutableLongStateOf(0L) }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let {
            attachedImages = attachedImages + it
            showAttachmentSheet = false
        }
    }

    val isRagProcessing by chatViewModel.isRagProcessing.collectAsStateWithLifecycle()
    
    val documentMimeTypes = remember {
        arrayOf(
            "application/pdf",
            "text/plain",
            "text/markdown",
            "text/csv",
            "text/html",
            "application/json",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        )
    }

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
            val fileName = com.bit.util.DocumentParser.getFileName(context, selectedUri)
            val mimeType = context.contentResolver.getType(selectedUri)
            if (com.bit.util.DocumentParser.isBlockedMediaOrBinary(fileName, mimeType)) {
                android.widget.Toast.makeText(
                    context,
                    "Media files (images/videos) cannot be imported as documents. Use Gallery for images.",
                    android.widget.Toast.LENGTH_LONG
                ).show()
                return@rememberLauncherForActivityResult
            }
            attachedFiles = attachedFiles + selectedUri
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
        onUploadDocument = { fileLauncher.launch(documentMimeTypes) },
        onDeleteNote = { memoryViewModel.deleteNote(it) },
        onRefreshStats = { memoryViewModel.refreshStats() }
    )

    // Model attachment capabilities
    val hasAnyModel = isTextModelLoaded || isImageModelLoaded || isVlmLoaded

    val canAttachImages = when {
        !hasAnyModel -> false
        isVlmLoaded || isImageModelLoaded -> true
        else -> false
    }

    val imagesDisabledReason = when {
        !hasAnyModel -> "Please load a model first"
        !canAttachImages -> "Vision model or projector required for image input"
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

    // Add Attachment Sheet
    AddAttachmentBottomSheet(
        show = showAttachmentSheet,
        onDismiss = { showAttachmentSheet = false },
        onModelClick = {
            if (config.showModelList) chatViewModel.hideModelList() else chatViewModel.showModelList()
            showAttachmentSheet = false
        },
        onGalleryClick = {
            galleryLauncher.launch("image/*")
            showAttachmentSheet = false
        },
        onFilesClick = {
            fileLauncher.launch(documentMimeTypes)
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
        isThinkingEnabled = chatState.thinkingEnabled,
        onThinkingToggle = { chatViewModel.setThinkingMode(it) }
    )

    Column(
        modifier = Modifier.then(if (liquidState != null) Modifier.liquid(liquidState) else Modifier)
    ) {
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
                    .padding(Standards.SpacingSm)
                    .background(Glass.Surface, shape = RoundedCornerShape(Standards.RadiusMd))
                    .border(1.dp, Glass.BorderSubtle, RoundedCornerShape(Standards.RadiusMd)),
                maxHeight = 200.dp
            )
        }

        // ── Main bottom bar container (Transparent floating gradient scrim matching theme) ──
        val scrimColor = MaterialTheme.colorScheme.background
        val bottomScrim = androidx.compose.ui.graphics.Brush.verticalGradient(
            colors = listOf(
                Color.Transparent,
                scrimColor.copy(alpha = 0.45f),
                scrimColor.copy(alpha = 0.85f),
                scrimColor
            )
        )
        Box(
            Modifier
                .fillMaxWidth()
                .background(brush = bottomScrim)
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = Standards.SpacingMd)
                    .padding(top = Standards.SpacingSm, bottom = Standards.SpacingMd)
            ) {

                // Message Queue card (shows when user queues mid-task follow-ups)
                val queuedMessages by chatViewModel.queuedMessages.collectAsStateWithLifecycle()
                if (queuedMessages.isNotEmpty()) {
                    com.bit.ui.components.MessageQueueCard(
                        queue = queuedMessages,
                        onRemove = { chatViewModel.removeQueuedMessage(it) },
                        onSendNow = { chatViewModel.sendQueuedMessageNow(it) },
                        modifier = Modifier.padding(bottom = Standards.SpacingSm)
                    )
                }

                // Floating Task List (Agent chats only - read-only, agent-only)
                if (isAgentMode && currentTodos.isNotEmpty()) {
                    com.bit.ui.components.TodoChecklistCard(
                        todos = currentTodos,
                        modifier = Modifier.padding(bottom = Standards.SpacingSm)
                    )
                }



                AnimatedVisibility(visible = isSttTranscribing) {
                    Row(
                        modifier = Modifier
                            .padding(bottom = Standards.SpacingSm)
                            .background(Glass.Surface, shape = RoundedCornerShape(Standards.RadiusMd))
                            .border(1.dp, Glass.BorderSubtle, RoundedCornerShape(Standards.RadiusMd))
                            .padding(horizontal = Standards.SpacingSm, vertical = Standards.SpacingXs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Standards.SpacingXs),
                            modifier = Modifier.weight(1f)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(12.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(Standards.SpacingXs))
                            Text(
                                text = "Transcribing...",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // ── Send Handler & Capabilities ──
                val canSend = value.isNotBlank() || attachedSkill != null || attachedImages.isNotEmpty() || attachedFiles.isNotEmpty()
                val handleSendMessage: () -> Unit = handleSendMessage@{
                    val now = System.currentTimeMillis()
                    if (now - lastSendTime >= 1000L) {
                        if (attachedImages.isNotEmpty() && !canAttachImages) {
                            haptics.action()
                            android.widget.Toast.makeText(
                                context,
                                imagesDisabledReason ?: "Current model does not support image input",
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                        } else if (attachedFiles.isNotEmpty() && !canAttachDocuments) {
                            haptics.action()
                            android.widget.Toast.makeText(
                                context,
                                documentsDisabledReason ?: "Current model does not support document input",
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            lastSendTime = now
                            haptics.action()
                            val trimmedValue = value.trim()
                            if (chatState.isGenerating) {
                                if (trimmedValue.isNotBlank()) {
                                    if (steeringMode == com.bit.data.SteeringMode.AH_AUTO) {
                                        chatViewModel.sendTextMessage(trimmedValue)
                                    } else {
                                        chatViewModel.enqueueMessage(trimmedValue)
                                    }
                                    value = ""
                                    attachedSkill = null
                                    attachedImages = emptyList()
                                    attachedFiles = emptyList()
                                    isInputExpanded = false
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

                                var inputImagePath: String? = null
                                if (attachedImages.isNotEmpty()) {
                                    try {
                                        val uri = attachedImages.first()
                                        val tempFile = java.io.File(context.cacheDir, "sd_input_${System.currentTimeMillis()}.png")
                                        context.contentResolver.openInputStream(uri)?.use { input ->
                                            tempFile.outputStream().use { output ->
                                                input.copyTo(output)
                                            }
                                        }
                                        if (tempFile.exists() && tempFile.length() > 0) {
                                            inputImagePath = tempFile.absolutePath
                                        }
                                    } catch (e: Exception) {
                                        android.util.Log.e("HomeBottomBar", "Failed to cache attached image for SD: ${e.message}")
                                    }
                                }

                                chatViewModel.sendImageRequest(cleanPrompt, inputImage = inputImagePath)
                                value = ""
                                attachedSkill = null
                                attachedImages = emptyList()
                                attachedFiles = emptyList()
                                isInputExpanded = false
                            } else {
                                val finalPrompt = effectivePrompt
                                val hasPackages = loadedRags.isNotEmpty() && isRagEnabledForChat
                                val hasActiveKnowledge = unifiedSources.any { it.isEnabled }
                                val hasRags = (loadedRags.isNotEmpty() || hasActiveKnowledge) && isRagEnabledForChat
                                val hasAttachedDoc = attachedFiles.isNotEmpty() || chatViewModel.attachedFileName.value != null

                                // 1. Instant UI update: clear text field, dismiss expanded input immediately (0ms UI latency)
                                val promptToSend = finalPrompt
                                android.util.Log.i("PERF_TRACE", "send_tapped t=${System.currentTimeMillis()} prompt=\"$promptToSend\"")
                                val imagesToProcess = attachedImages
                                value = ""
                                attachedSkill = null
                                attachedImages = emptyList()
                                attachedFiles = emptyList()
                                isInputExpanded = false

                                if (imagesToProcess.isNotEmpty()) {
                                    scope.launch(Dispatchers.IO) {
                                        val imageBytesList = imagesToProcess.mapNotNull { uri ->
                                            try {
                                                context.contentResolver.openInputStream(uri)?.use { stream ->
                                                    stream.readBytes()
                                                }
                                            } catch (e: Exception) {
                                                null
                                            }
                                        }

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
                                        // Send immediately on the main thread so user bubble renders instantaneously (0ms frame drop)
                                        chatViewModel.sendTextMessage(promptToSend)
                                    }
                                }
                            }
                        }
                    }
                }

                // ── Slash Skills Suggestions Popup ──
                AnimatedVisibility(
                    visible = showSlashSuggestions && filteredSkills.isNotEmpty(),
                    enter = fadeIn(tween(180)) + slideInVertically(tween(180)) { it / 2 },
                    exit = fadeOut(tween(120)) + slideOutVertically(tween(120)) { it / 2 }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                            .background(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = RoundedCornerShape(16.dp)
                            )
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                            .clip(RoundedCornerShape(16.dp))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f))
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = TnIcons.Terminal,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "Agent Skills & Commands",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Text(
                                text = "${filteredBuiltins.size + filteredSkills.size} available",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 220.dp)
                        ) {
                            items(filteredBuiltins, key = { "cmd_${it.command}" }) { spec ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            val currentSlash = findActiveSlash(value)
                                            value = if (currentSlash != null) {
                                                val before = value.substring(0, currentSlash.slashIndex)
                                                val after = value.substring((currentSlash.range.last + 1).coerceAtMost(value.length))
                                                "$before${spec.command} $after"
                                            } else {
                                                if (value.isNotBlank()) "$value ${spec.command} " else "${spec.command} "
                                            }
                                        }
                                        .padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(8.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = TnIcons.Terminal,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = spec.command,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            Text(
                                                text = "command",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Text(
                                            text = spec.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            items(filteredSkills, key = { it.id }) { skill ->
                                val slug = com.bit.skills.SkillManager.getSkillSlug(skill)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            val currentSlash = findActiveSlash(value)
                                            if (currentSlash != null) {
                                                val before = value.substring(0, currentSlash.slashIndex)
                                                val after = value.substring((currentSlash.range.last + 1).coerceAtMost(value.length))
                                                value = "$before/$slug $after"
                                            } else {
                                                value = if (value.isNotBlank()) "$value /$slug " else "/$slug "
                                            }
                                        }
                                        .padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(8.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        val iconVector = when (skill.icon) {
                                            "mcp" -> TnIcons.Mcp
                                            "search" -> TnIcons.Search
                                            "storage" -> TnIcons.Database
                                            "terminal" -> TnIcons.Terminal
                                            else -> TnIcons.Sparkles
                                        }
                                        Icon(
                                            imageVector = iconVector,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }

                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = skill.name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "/$slug",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                        if (skill.description.isNotBlank()) {
                                            Text(
                                                text = skill.description,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // ── Open-in-Project Suggestion Card ──
                val openInProjectSuggestion by chatViewModel.openInProjectSuggestion.collectAsStateWithLifecycle()
                openInProjectSuggestion?.let { suggestion ->
                    OpenInProjectSuggestionCard(
                        suggestion = suggestion,
                        onConfirm = { chatViewModel.confirmOpenInProject() },
                        onDismiss = { chatViewModel.dismissOpenInProjectSuggestion() },
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                    )
                }

                // ── Status belongs exclusively to the inline Run Card in BodyContent ──
                val activityState by chatViewModel.activityState.collectAsStateWithLifecycle()
                val pendingApprovalState by chatViewModel.pendingApproval.collectAsStateWithLifecycle()
                val harnessState by chatViewModel.harnessState.collectAsStateWithLifecycle()
                val isWaitingForUser = pendingApprovalState != null ||
                    harnessState is com.bit.agent.harness.state.AgentHarnessState.AwaitingApproval
                val isRunActive = chatState.isGenerating || activityState.isRunning || isWaitingForUser
                val activeProviderType by com.bit.worker.ActiveModelSession.currentModelType.collectAsStateWithLifecycle()
                // No local model and no active remote API provider: the chip sends the user to the store.
                val noModelsInstalled = installedModels.isEmpty() &&
                    activeProviderType != com.bit.models.enums.ProviderType.API &&
                    activityState.modelName.isBlank() &&
                    (currentModelID.isBlank() || currentModelID.contains("auto", ignoreCase = true))

                // ── M3 Composer (Expanded vs Collapsed Pill) ──
                if (isSttRecording || isSttTranscribing) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .padding(horizontal = Spacing.sm, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            ActionButton(
                                onClickListener = { chatViewModel.cancelSttRecording() },
                                icon = TnIcons.X,
                                contentDescription = "Cancel recording",
                                modifier = Modifier.size(32.dp),
                                colors = IconButtonDefaults.filledIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.errorContainer,
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                                )
                            )

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f).padding(horizontal = 12.dp)
                            ) {
                                if (isSttTranscribing) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Transcribing…",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1
                                    )
                                } else {
                                    Text(
                                        text = "Listening",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1
                                    )
                                    EqualizerBars(
                                        amplitude = sttAmplitude,
                                        modifier = Modifier.weight(1f).height(24.dp),
                                        activeColor = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }

                            ActionButton(
                                onClickListener = {
                                    chatViewModel.stopSttRecording { transcribedText ->
                                        value = (value + " " + transcribedText).trim()
                                    }
                                },
                                icon = TnIcons.Check,
                                contentDescription = "Stop and transcribe",
                                modifier = Modifier.size(32.dp),
                                colors = IconButtonDefaults.filledIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                enabled = !isSttTranscribing
                            )
                        }
                    }
                } else if (isInputExpanded) {
                    // Expanded composer: same warm field, more room.
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                shape = RoundedCornerShape(22.dp)
                            )
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(22.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (value.isNotEmpty() || attachedSkill != null) {
                                    FilledTonalIconButton(
                                        onClick = {
                                            value = ""
                                            attachedSkill = null
                                        },
                                        modifier = Modifier.size(28.dp),
                                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    ) {
                                        Icon(
                                            imageVector = TnIcons.Eraser,
                                            contentDescription = "Clear",
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                                FilledTonalIconButton(
                                    onClick = { isInputExpanded = false },
                                    modifier = Modifier.size(28.dp),
                                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                ) {
                                    Icon(
                                        imageVector = TnIcons.Minimize,
                                        contentDescription = "Collapse",
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }

                        AttachmentRow(
                            context = context,
                            attachedImages = attachedImages,
                            attachedFiles = attachedFiles,
                            isRagProcessing = isRagProcessing,
                            onRemoveImage = { attachedImages = attachedImages - it },
                            onRemoveFile = {
                                attachedFiles = attachedFiles - it
                                chatViewModel.clearAttachedDocument()
                            }
                        )

                        if (attachedSkill != null) {
                            AttachedSkillChip(
                                skill = attachedSkill!!,
                                onRemove = { attachedSkill = null },
                                modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 120.dp, max = 220.dp)
                                .verticalScroll(rememberScrollState())
                        ) {
                            BasicTextField(
                                value = value,
                                onValueChange = { value = it },
                                visualTransformation = slashVisualTransformation,
                                enabled = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 2.dp)
                                    .onPreviewKeyEvent { event ->
                                        if (event.type == KeyEventType.KeyDown && event.key == Key.Backspace) {
                                            if (value.isEmpty() && attachedSkill != null) {
                                                attachedSkill = null
                                                true
                                            } else {
                                                false
                                            }
                                        } else {
                                            false
                                        }
                                    },
                                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                                cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                                decorationBox = { innerTextField ->
                                    Box(contentAlignment = Alignment.TopStart) {
                                        if (value.isEmpty()) {
                                            val expandedPlaceholder = when {
                                                isRunActive -> "Queue a follow-up..."
                                                attachedSkill != null -> "Enter instructions for ${attachedSkill!!.name}..."
                                                else -> "Instruct agent or enter / for skills..."
                                            }
                                            Text(
                                                text = expandedPlaceholder,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                style = MaterialTheme.typography.bodyLarge
                                            )
                                        }
                                        innerTextField()
                                    }
                                }
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = { showAttachmentSheet = true },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = TnIcons.Plus,
                                    contentDescription = "Add attachment",
                                    modifier = Modifier.size(20.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            FilledIconButton(
                                onClick = handleSendMessage,
                                enabled = canSend,
                                modifier = Modifier.size(48.dp),
                                colors = IconButtonDefaults.filledIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.secondary,
                                    contentColor = MaterialTheme.colorScheme.onSecondary
                                )
                            ) {
                                Icon(
                                    imageVector = TnIcons.ArrowUp,
                                    contentDescription = if (isRunActive) "Queue follow-up" else "Send message",
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                } else {
                    var showPermissionPicker by remember { mutableStateOf(false) }
                    if (showPermissionPicker) {
                        com.bit.ui.components.ApprovalModePickerDialog(
                            currentMode = approvalMode,
                            onSelectMode = { chatViewModel.setApprovalMode(it) },
                            onDismiss = { showPermissionPicker = false }
                        )
                    }

                    // OpenCode-style tall composer: field on top, quiet action row, project/model row.
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(26.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                RoundedCornerShape(26.dp)
                            )
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        AttachmentRow(
                            context = context,
                            attachedImages = attachedImages,
                            attachedFiles = attachedFiles,
                            isRagProcessing = isRagProcessing,
                            onRemoveImage = { attachedImages = attachedImages - it },
                            onRemoveFile = {
                                attachedFiles = attachedFiles - it
                                chatViewModel.clearAttachedDocument()
                            }
                        )

                        if (attachedSkill != null) {
                            AttachedSkillChip(
                                skill = attachedSkill!!,
                                onRemove = { attachedSkill = null },
                                modifier = Modifier.padding(top = 2.dp, bottom = 4.dp)
                            )
                        }

                        BasicTextField(
                            value = value,
                            onValueChange = { value = it },
                            visualTransformation = slashVisualTransformation,
                            enabled = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp, max = 180.dp)
                                .padding(top = 4.dp, bottom = 2.dp)
                                .onPreviewKeyEvent { event ->
                                    if (event.type == KeyEventType.KeyDown && event.key == Key.Backspace) {
                                        if (value.isEmpty() && attachedSkill != null) {
                                            attachedSkill = null
                                            true
                                        } else {
                                            false
                                        }
                                    } else {
                                        false
                                    }
                                },
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                color = MaterialTheme.colorScheme.onSurface,
                                lineHeight = 22.sp
                            ),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                            decorationBox = { innerTextField ->
                                Box(contentAlignment = Alignment.TopStart) {
                                    if (value.isEmpty()) {
                                        val placeholder = when {
                                            isRunActive -> "Queue a follow-up..."
                                            attachedSkill != null -> "Instructions for ${attachedSkill!!.name}"
                                            isImageModelLoaded && !isTextModelLoaded -> "Describe the image"
                                            isImageModelLoaded && chatState.generationType == ModelType.IMAGE_GENERATION -> "Describe the image"
                                            else -> "Use @ / ! # for helpers"
                                        }
                                        Text(
                                            text = placeholder,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp)
                                        )
                                    }
                                    innerTextField()
                                }
                            }
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            ComposerIconButton(TnIcons.Plus, "Add attachment") { showAttachmentSheet = true }
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { showPermissionPicker = true }
                                    .padding(vertical = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (approvalMode == com.bit.agent.approval.ApprovalMode.TURBO)
                                                MaterialTheme.colorScheme.errorContainer
                                            else MaterialTheme.colorScheme.surfaceContainerHighest
                                        )
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = TnIcons.Shield,
                                        contentDescription = "Approval mode: ${approvalMode.shortLabel}",
                                        modifier = Modifier.size(14.dp),
                                        tint = if (approvalMode == com.bit.agent.approval.ApprovalMode.TURBO)
                                            MaterialTheme.colorScheme.error
                                        else MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = approvalMode.shortLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = if (approvalMode == com.bit.agent.approval.ApprovalMode.TURBO)
                                            MaterialTheme.colorScheme.onErrorContainer
                                        else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1
                                    )
                                }
                            }
                            ComposerIconButton(TnIcons.Sparkles, "Skills and tools") { showAttachmentSheet = true }
                            if (value.lines().size > 1 || value.length > 50) {
                                ComposerIconButton(TnIcons.Maximize, "Expand composer") { isInputExpanded = true }
                            }

                            Spacer(modifier = Modifier.weight(1f))

                            val roundActionMode = when {
                                canSend -> "send"
                                isRunActive -> "stop"
                                else -> "voice"
                            }
                            AnimatedContent(
                                targetState = roundActionMode,
                                transitionSpec = {
                                    (scaleIn(initialScale = 0.75f, animationSpec = androidx.compose.animation.core.spring(dampingRatio = androidx.compose.animation.core.Spring.DampingRatioMediumBouncy, stiffness = androidx.compose.animation.core.Spring.StiffnessMedium)) + fadeIn(androidx.compose.animation.core.tween(200, easing = androidx.compose.animation.core.FastOutSlowInEasing))) togetherWith
                                    (scaleOut(targetScale = 0.75f, animationSpec = androidx.compose.animation.core.tween(150, easing = androidx.compose.animation.core.FastOutSlowInEasing)) + fadeOut(androidx.compose.animation.core.tween(120)))
                                },
                                label = "trailing_buttons_motion"
                            ) { mode ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    when (mode) {
                                        "send" -> {
                                            FilledIconButton(
                                                onClick = handleSendMessage,
                                                modifier = Modifier.size(48.dp),
                                                colors = IconButtonDefaults.filledIconButtonColors(
                                                    containerColor = MaterialTheme.colorScheme.primary,
                                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                                )
                                            ) {
                                                Icon(
                                                    imageVector = TnIcons.ArrowUp,
                                                    contentDescription = if (isRunActive) "Queue follow-up" else "Send message",
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }
                                        "stop" -> {
                                            FilledIconButton(
                                                onClick = { chatViewModel.stop() },
                                                modifier = Modifier.size(48.dp),
                                                colors = IconButtonDefaults.filledIconButtonColors(
                                                    containerColor = MaterialTheme.colorScheme.errorContainer,
                                                    contentColor = MaterialTheme.colorScheme.error
                                                )
                                            ) {
                                                Icon(
                                                    imageVector = TnIcons.PlayerStop,
                                                    contentDescription = "Stop run",
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }
                                        else -> {
                                            IconButton(
                                                onClick = {
                                                    val hasPermission = ContextCompat.checkSelfPermission(
                                                        context,
                                                        Manifest.permission.RECORD_AUDIO
                                                    ) == PackageManager.PERMISSION_GRANTED
                                                    if (hasPermission) {
                                                        if (!com.bit.stt.SherpaSTTEngine.hasModelFiles(context)) {
                                                            showSttDownloadDialog = true
                                                        } else {
                                                            chatViewModel.startSttRecording()
                                                        }
                                                    } else {
                                                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                                    }
                                                },
                                                modifier = Modifier.size(48.dp)
                                            ) {
                                                Icon(
                                                    imageVector = TnIcons.Microphone,
                                                    contentDescription = "Voice typing",
                                                    modifier = Modifier.size(20.dp),
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }

                                            IconButton(
                                                onClick = {
                                                    val hasPermission = ContextCompat.checkSelfPermission(
                                                        context,
                                                        Manifest.permission.RECORD_AUDIO
                                                    ) == PackageManager.PERMISSION_GRANTED
                                                    if (hasPermission) {
                                                        if (!com.bit.stt.SherpaSTTEngine.hasModelFiles(context) && !android.speech.SpeechRecognizer.isRecognitionAvailable(context)) {
                                                            showSttDownloadDialog = true
                                                        } else {
                                                            onLiveVoiceClick()
                                                        }
                                                    } else {
                                                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                                    }
                                                },
                                                modifier = Modifier.size(48.dp)
                                            ) {
                                                Icon(
                                                    imageVector = TnIcons.LiveWaveform,
                                                    contentDescription = "Live Voice Mode",
                                                    modifier = Modifier.size(20.dp),
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        // Bottom meta row: interactive project switcher on the left, model chip on the right.
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { showProjectPickerSheet = true }
                                    .padding(vertical = 4.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = TnIcons.Folder,
                                        contentDescription = "Switch project",
                                        tint = if (projectName != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = projectName ?: "No project",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.widthIn(max = 140.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(
                                        imageVector = TnIcons.ChevronDown,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.weight(1f))

                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        if (noModelsInstalled) onOpenModelStore() else chatViewModel.showModelList()
                                    }
                                    .padding(vertical = 4.dp),
                                contentAlignment = Alignment.CenterEnd
                            ) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (noModelsInstalled) MaterialTheme.colorScheme.surfaceContainerHighest
                                            else MaterialTheme.colorScheme.secondaryContainer
                                        )
                                        .padding(start = 10.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (noModelsInstalled) "Add model" else currentModelName,
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                                        color = if (noModelsInstalled) MaterialTheme.colorScheme.onSurface
                                        else MaterialTheme.colorScheme.onSecondaryContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.widthIn(max = 130.dp)
                                    )
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Icon(
                                        imageVector = if (noModelsInstalled) TnIcons.Plus else TnIcons.ChevronDown,
                                        contentDescription = if (noModelsInstalled) "Add model" else "Choose model",
                                        tint = if (noModelsInstalled) MaterialTheme.colorScheme.onSurfaceVariant
                                        else MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                if (showProjectPickerSheet) {
                    ProjectPickerBottomSheet(
                        currentProjectId = currentProjectId,
                        isGenerating = chatState.isGenerating,
                        onSelectProject = { proj ->
                            chatViewModel.selectProject(proj.id, proj.workspaceId)
                            showProjectPickerSheet = false
                        },
                        onClearProject = {
                            chatViewModel.clearActiveProject()
                            showProjectPickerSheet = false
                        },
                        onOpenWorkspaces = {
                            showProjectPickerSheet = false
                            onWorkspaceClick()
                        },
                        onDismiss = { showProjectPickerSheet = false }
                    )
                }

                if (showSttDownloadDialog) {
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { showSttDownloadDialog = false },
                        title = { Text("Speech Model Required") },
                        text = { Text("To use voice features, please download the speech model first. You can find it under Speech Settings.") },
                        confirmButton = {
                            androidx.compose.material3.TextButton(
                                onClick = {
                                    showSttDownloadDialog = false
                                    onSettingsClick()
                                }
                            ) {
                                Text("Go to Settings")
                            }
                        },
                        dismissButton = {
                            androidx.compose.material3.TextButton(
                                onClick = { showSttDownloadDialog = false }
                            ) {
                                Text("Cancel")
                            }
                        }
                    )
                }
            }
        }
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

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun AddAttachmentBottomSheet(
    show: Boolean,
    onDismiss: () -> Unit,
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
    isThinkingEnabled: Boolean,
    onThinkingToggle: (Boolean) -> Unit
) {
    if (show) {
        androidx.compose.material3.ModalBottomSheet(
            onDismissRequest = onDismiss,
            containerColor = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).padding(bottom = 32.dp)) {
                // Header row: X + centered title
                Box(Modifier.fillMaxWidth()) {
                    androidx.compose.material3.IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp).align(Alignment.CenterStart)) {
                        Icon(TnIcons.X, "Close attachments sheet", tint = androidx.compose.material3.MaterialTheme.colorScheme.onSurface)
                    }
                    Text("Add to chat", modifier = Modifier.align(Alignment.Center), style = androidx.compose.material3.MaterialTheme.typography.titleMedium, color = androidx.compose.material3.MaterialTheme.colorScheme.onSurface)
                }

                Spacer(Modifier.height(20.dp))

                // Zone 1: instant-action grid
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    GridActionButton(
                        icon = TnIcons.Photo,
                        label = "Photos",
                        onClick = onGalleryClick,
                        enabled = canAttachImages,
                        disabledReason = imagesDisabledReason
                    )
                    GridActionButton(
                        icon = TnIcons.Folder,
                        label = "Files",
                        onClick = onFilesClick,
                        enabled = canAttachDocuments,
                        disabledReason = documentsDisabledReason
                    )
                    GridActionButton(icon = TnIcons.BrainCircuit, label = "Models", onClick = onModelClick)
                }

                Spacer(Modifier.height(16.dp))
                androidx.compose.material3.HorizontalDivider(color = androidx.compose.material3.MaterialTheme.colorScheme.outlineVariant)
                Spacer(Modifier.height(8.dp))

                // Zone 2: persistent toggles
                if (toolCallingEnabled) {
                    ToggleRow(icon = TnIcons.World, title = "Web search", checked = isWebSearchEnabled, onCheckedChange = onWebSearchToggle)
                }
                if (toolCallingEnabled) {
                    ToggleRow(icon = TnIcons.Wrench, title = "Tool access", subtitle = if (activePluginCount > 0) "$activePluginCount active" else "Auto", onClick = onPluginClick)
                }
                ToggleRow(icon = TnIcons.Brain, title = "Memory", subtitle = if (isMemoryEnabled) "On" else "Off", onClick = onMemoryClick)
                ToggleRow(icon = TnIcons.Database, title = "Knowledge & RAG", subtitle = if (isRagEnabled) "Active" else "Off", checked = isRagEnabled, onCheckedChange = { onRagClick() })
                ToggleRow(icon = TnIcons.BulbFilled, title = "Reasoning", checked = isThinkingEnabled, onCheckedChange = onThinkingToggle)
            }
        }
    }
}

@Composable
private fun GridActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    disabledReason: String? = null
) {
    val context = LocalContext.current
    val haptics = com.bit.ui.theme.LocalBitHaptics.current
    val alpha = if (enabled) 1f else 0.38f

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.alpha(alpha)
    ) {
        androidx.compose.material3.Surface(
            onClick = {
                if (enabled) {
                    onClick()
                } else {
                    haptics.action()
                    disabledReason?.let {
                        android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            },
            shape = androidx.compose.foundation.shape.CircleShape,
            color = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerHighest,
            modifier = Modifier.size(48.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(imageVector = icon, contentDescription = label, modifier = Modifier.size(24.dp), tint = androidx.compose.material3.MaterialTheme.colorScheme.onSurface)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(text = label, style = androidx.compose.material3.MaterialTheme.typography.labelMedium, color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ToggleRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    checked: Boolean? = null,
    onCheckedChange: ((Boolean) -> Unit)? = null,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null
) {
    androidx.compose.material3.ListItem(
        modifier = if (onClick != null) Modifier.clickable { onClick() } else Modifier,
        leadingContent = {
            Icon(imageVector = icon, contentDescription = title, tint = androidx.compose.material3.MaterialTheme.colorScheme.onSurface)
        },
        headlineContent = {
            Text(text = title, style = androidx.compose.material3.MaterialTheme.typography.bodyLarge, color = androidx.compose.material3.MaterialTheme.colorScheme.onSurface)
        },
        trailingContent = {
            if (checked != null && onCheckedChange != null) {
                androidx.compose.material3.Switch(checked = checked, onCheckedChange = onCheckedChange)
            } else if (subtitle != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(text = subtitle, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium, color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant)
                    Icon(imageVector = TnIcons.ChevronRight, contentDescription = null, tint = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                }
            }
        },
        colors = androidx.compose.material3.ListItemDefaults.colors(
            containerColor = Color.Transparent
        )
    )
}

@Composable
private fun AttachmentRow(
    context: android.content.Context,
    attachedImages: List<Uri>,
    attachedFiles: List<Uri>,
    isRagProcessing: Boolean,
    onRemoveImage: (Uri) -> Unit,
    onRemoveFile: (Uri) -> Unit
) {
    if (attachedImages.isNotEmpty() || attachedFiles.isNotEmpty()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 4.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            attachedImages.forEach { uri ->
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                ) {
                    val resolver = context.contentResolver
                    val bitmap = remember(uri) {
                        try {
                            resolver.openInputStream(uri)?.use { stream ->
                                android.graphics.BitmapFactory.decodeStream(stream)
                            }
                        } catch (e: Exception) {
                            null
                        }
                    }
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = "Attachment",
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
                            .clickable { onRemoveImage(uri) }
                            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.7f), CircleShape)
                            .padding(2.dp),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            attachedFiles.forEach { uri ->
                val fileName = remember(uri) {
                    val cursor = context.contentResolver.query(uri, null, null, null, null)
                    cursor?.use {
                        val nameIndex = it.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        if (nameIndex != -1 && it.moveToFirst()) it.getString(nameIndex) else "File"
                    } ?: "File"
                }
                Row(
                    modifier = Modifier
                        .height(32.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = TnIcons.FileText,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = fileName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 100.dp)
                    )
                    if (isRagProcessing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Icon(
                            imageVector = TnIcons.X,
                            contentDescription = "Remove",
                            modifier = Modifier
                                .size(14.dp)
                                .clickable { onRemoveFile(uri) },
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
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

    val delayedStatus = activityState.runStatus as? com.bit.viewmodel.AgentRunStatus.Delayed
    val isStalled = activityState.showSwitchModel || (delayedStatus != null && delayedStatus.waitSec >= 18L)
    val labelColor = when {
        isWaitingApproval -> com.bit.ui.theme.AppleTokens.warning
        isStalled -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        when {
            isWaitingApproval -> {
                Icon(
                    imageVector = TnIcons.Shield,
                    contentDescription = "Waiting for approval",
                    tint = com.bit.ui.theme.AppleTokens.warning,
                    modifier = Modifier.size(16.dp)
                )
            }
            isStalled -> {
                Icon(
                    imageVector = TnIcons.AlertTriangle,
                    contentDescription = "Response stalled",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(16.dp)
                )
            }
            else -> {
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
                    fontWeight = if (isStalled || isWaitingApproval) FontWeight.SemiBold else FontWeight.Medium,
                    color = labelColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (activityState.elapsedSec > 0 && !isWaitingApproval) {
                    Text(
                        text = "${activityState.elapsedSec}s",
                        style = com.bit.ui.theme.AppleTokens.Typography.tabularCounter,
                        color = if (isStalled) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (activityState.showSwitchModel && !isWaitingApproval) {
            TextButton(
                onClick = onSwitchModel,
                modifier = Modifier.heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "Switch",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.primary
                )
            }
            TextButton(
                onClick = onRetry,
                modifier = Modifier.heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "Retry",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.primary
                )
            }
            if (onStop != null) {
                TextButton(
                    onClick = onStop,
                    modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "Stop",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun ProjectPickerBottomSheet(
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
