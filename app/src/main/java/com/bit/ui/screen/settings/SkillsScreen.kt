package com.bit.ui.screen.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bit.global.Standards
import com.bit.models.Skill
import com.bit.models.state.CommandExecutionState
import com.bit.ui.state.ActiveSkillSheet
import com.bit.skills.SkillManager
import com.bit.skills.SkillMarketplaceCatalog
import com.bit.skills.SkillMarketplaceListing
import com.bit.skills.InstallCommands
import com.bit.skills.InstallCommandResult
import com.bit.models.SkillType
import com.bit.ui.components.DesignTokens
import com.bit.ui.components.GetButton
import com.bit.ui.components.GetButtonState
import com.bit.ui.components.ItemPosition
import com.bit.ui.components.PhysicsSwipeToDelete
import com.bit.ui.icons.TnIcons
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.LocalBitHaptics
import com.bit.util.SkillExportImport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

data class SkillInstallStatus(
    val progress: Float? = null,
    val statusText: String = "Connecting…"
)

internal fun resolveSkillActionButtonState(
    isInstalled: Boolean,
    installStatus: SkillInstallStatus?
): GetButtonState = when {
    isInstalled -> GetButtonState.Installed
    installStatus?.progress != null -> GetButtonState.Downloading(installStatus.progress.coerceIn(0f, 1f))
    installStatus != null -> GetButtonState.Processing
    else -> GetButtonState.Available
}




enum class SkillsScreenTab {
    INSTALLED, DISCOVER, ADD
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SkillsScreen(
    skillManager: SkillManager,
    onUseSkillInChat: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val bitHaptics = LocalBitHaptics.current

    val skills by skillManager.skills.collectAsStateWithLifecycle()
    var localOrder by remember(skills) { mutableStateOf(skills.distinctBy { it.id }) }

    val coroutineScope = rememberCoroutineScope()
    var activeSheet by remember { mutableStateOf<ActiveSkillSheet>(ActiveSkillSheet.None) }
    var isReorderMode by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedFilterIndex by remember { mutableIntStateOf(0) } // 0: All, 1: Active, 2: Built-in, 3: Custom

    val filters = listOf("All", "Active", "Built-in", "Custom")

    var currentTab by remember { mutableStateOf(SkillsScreenTab.INSTALLED) }

    // Marketplace state
    var marketplaceQuery by remember { mutableStateOf("") }
    var selectedMarketplaceCategory by remember { mutableStateOf("All") }
    var marketplaceSearchResults by remember { mutableStateOf<List<SkillMarketplaceListing>>(emptyList()) }
    var isLoadingMarketplace by remember { mutableStateOf(false) }
    var selectedMarketplaceListing by remember { mutableStateOf<SkillMarketplaceListing?>(null) }
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    var installingSkills by remember { mutableStateOf<Map<String, SkillInstallStatus>>(emptyMap()) }
    val installJobs = remember { mutableMapOf<String, Job>() }

    fun cancelMarketplaceInstall(listingId: String) {
        installJobs.remove(listingId)?.cancel()
        installingSkills = installingSkills - listingId
    }

    fun startMarketplaceInstall(listing: SkillMarketplaceListing) {
        if (listing.id in installingSkills) return
        val startedAtMs = android.os.SystemClock.elapsedRealtime()
        installingSkills = installingSkills + (listing.id to SkillInstallStatus(progress = null, statusText = "Connecting…"))
        val job = coroutineScope.launch {
            try {
                val res = SkillMarketplaceCatalog.installListing(
                    context = context,
                    listing = listing,
                    skillManager = skillManager,
                    onProgress = { progress, status ->
                        if (!isActive) throw CancellationException()
                        launch(Dispatchers.Main) {
                            if (isActive && listing.id in installJobs) {
                                installingSkills = installingSkills + (listing.id to SkillInstallStatus(progress, status))
                            }
                        }
                    }
                )
                when (res) {
                    is InstallCommandResult.SkillResult -> {
                        val elapsedMs = android.os.SystemClock.elapsedRealtime() - startedAtMs
                        if (!reduceMotion && elapsedMs < 360L) {
                            installingSkills = installingSkills + (listing.id to SkillInstallStatus(0.78f, "Installing…"))
                            delay(160L)
                            installingSkills = installingSkills + (listing.id to SkillInstallStatus(1f, "Installed"))
                            delay(120L)
                        }
                        installingSkills = installingSkills - listing.id
                        installJobs.remove(listing.id)
                        bitHaptics.success()
                        Toast.makeText(context, res.installMessage, Toast.LENGTH_SHORT).show()
                    }
                    is InstallCommandResult.Error -> {
                        installingSkills = installingSkills - listing.id
                        installJobs.remove(listing.id)
                        bitHaptics.thud()
                        Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
                    }
                    else -> {
                        installingSkills = installingSkills - listing.id
                        installJobs.remove(listing.id)
                    }
                }
            } catch (_: CancellationException) {
                installingSkills = installingSkills - listing.id
                installJobs.remove(listing.id)
            }
        }
        installJobs[listing.id] = job
    }

    // Command state (strongly typed explicit state machine)
    var commandInput by remember { mutableStateOf("") }
    var commandExecution by remember { mutableStateOf<CommandExecutionState>(CommandExecutionState.Idle) }

    val archiveImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                val result = InstallCommands.importFromUri(context, uri, skillManager)
                when (result) {
                    is InstallCommandResult.SkillResult -> {
                        bitHaptics.success()
                        commandExecution = CommandExecutionState.Success("", result.installMessage)
                        Toast.makeText(context, result.installMessage, Toast.LENGTH_SHORT).show()
                    }
                    is InstallCommandResult.McpResult -> {
                        bitHaptics.success()
                        commandExecution = CommandExecutionState.Success("", "Registered MCP server ${result.name}")
                        Toast.makeText(context, "Registered MCP server ${result.name}", Toast.LENGTH_SHORT).show()
                    }
                    is InstallCommandResult.Error -> {
                        bitHaptics.thud()
                        commandExecution = CommandExecutionState.Failed("", result.message)
                        Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    LaunchedEffect(marketplaceQuery, selectedMarketplaceCategory, currentTab) {
        if (currentTab == SkillsScreenTab.DISCOVER) {
            isLoadingMarketplace = true
            if (marketplaceQuery.isNotBlank()) {
                kotlinx.coroutines.delay(250L)
            }
            marketplaceSearchResults = SkillMarketplaceCatalog.searchMarketplace(
                context = context,
                query = marketplaceQuery,
                category = selectedMarketplaceCategory
            )
            isLoadingMarketplace = false
        }
    }


    val filteredSkills = remember(localOrder, searchQuery, selectedFilterIndex) {
        localOrder.filter { skill ->
            val matchesSearch = searchQuery.isBlank() ||
                    skill.name.contains(searchQuery, ignoreCase = true) ||
                    skill.description.contains(searchQuery, ignoreCase = true) ||
                    skill.instructions.contains(searchQuery, ignoreCase = true) ||
                    skillManager.getSkillSlug(skill).contains(searchQuery, ignoreCase = true)

            val matchesFilter = when (selectedFilterIndex) {
                1 -> skill.enabled
                2 -> skill.isBuiltIn
                3 -> !skill.isBuiltIn
                else -> true
            }

            matchesSearch && matchesFilter
        }.distinctBy { it.id }
    }

    val lazyListState = rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to ->
        val fromIdx = localOrder.indexOfFirst { it.id == from.key }
        val toIdx = localOrder.indexOfFirst { it.id == to.key }
        if (fromIdx != -1 && toIdx != -1) {
            localOrder = localOrder.toMutableList().apply {
                add(toIdx, removeAt(fromIdx))
            }
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    // File import launcher for SKILL.md / JSON
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val result = SkillExportImport.importFromUri(context, uri)
            when (result) {
                is SkillExportImport.ImportResult.Success -> {
                    bitHaptics.success()
                    skillManager.addSkill(result.skill)
                    Toast.makeText(context, "Imported \"${result.skill.name}\" (${result.format})", Toast.LENGTH_SHORT).show()
                }
                is SkillExportImport.ImportResult.Error -> {
                    bitHaptics.thud()
                    Toast.makeText(context, "Import failed: ${result.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    // First-time notice dialog
    val prefs = remember { context.getSharedPreferences("bit_ui_prefs", Context.MODE_PRIVATE) }
    var showFirstTimeSkillsDialog by remember {
        mutableStateOf(!prefs.getBoolean("has_seen_skills_notice", false))
    }

    if (showFirstTimeSkillsDialog) {
        AlertDialog(
            onDismissRequest = {
                showFirstTimeSkillsDialog = false
                prefs.edit().putBoolean("has_seen_skills_notice", true).apply()
            },
            icon = {
                Icon(
                    Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
            },
            title = {
                Text(
                    "Agent Skills Framework",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Text(
                    "Agent Skills inject specialized behavioral instructions, domain patterns, and capabilities (Anthropic SKILL.md standard) directly into the agent context.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        bitHaptics.pop()
                        showFirstTimeSkillsDialog = false
                        prefs.edit().putBoolean("has_seen_skills_notice", true).apply()
                    }
                ) {
                    Text("Got It")
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 16.dp)
    ) {
        // ── 1. HEADER / TOOLBAR ──
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Agent Skills",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${skills.count { it.enabled }} of ${skills.size} active",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (currentTab == SkillsScreenTab.INSTALLED) {
                    IconButton(
                        onClick = {
                            bitHaptics.selection()
                            isReorderMode = !isReorderMode
                        }
                    ) {
                        Icon(
                            imageVector = if (isReorderMode) Icons.Rounded.Check else Icons.Rounded.SwapVert,
                            contentDescription = if (isReorderMode) "Done reordering" else "Reorder skills",
                            tint = if (isReorderMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Box {
                    IconButton(
                        onClick = {
                            bitHaptics.pop()
                            showMoreMenu = true
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "More options",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    DropdownMenu(
                        expanded = showMoreMenu,
                        onDismissRequest = { showMoreMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Import from file (.zip, .md, .json)") },
                            leadingIcon = { Icon(Icons.Rounded.FileUpload, null) },
                            onClick = {
                                showMoreMenu = false
                                bitHaptics.pop()
                                archiveImportLauncher.launch(arrayOf("*/*", "application/zip", "application/gzip", "text/markdown", "application/json"))
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Import from URL") },
                            leadingIcon = { Icon(Icons.Rounded.CloudDownload, null) },
                            onClick = {
                                showMoreMenu = false
                                bitHaptics.pop()
                                activeSheet = ActiveSkillSheet.ImportUrl
                            }
                        )
                    }
                }
            }
        }

        // ── 2. THREE-TAB SELECTOR (Installed | Discover | Add) ──
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp)
                .background(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(24.dp)
                )
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val installedCount = skills.size
            val discoverCount = if (marketplaceSearchResults.isNotEmpty()) marketplaceSearchResults.size else SkillMarketplaceCatalog.listings.size.takeIf { it > 0 } ?: 317

            // Tab 0: Installed
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        if (currentTab == SkillsScreenTab.INSTALLED) MaterialTheme.colorScheme.surfaceContainerHighest
                        else Color.Transparent
                    )
                    .clickable {
                        bitHaptics.selection()
                        currentTab = SkillsScreenTab.INSTALLED
                    },
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Extension,
                        contentDescription = null,
                        tint = if (currentTab == SkillsScreenTab.INSTALLED) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Installed ($installedCount)",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (currentTab == SkillsScreenTab.INSTALLED) FontWeight.Bold else FontWeight.Medium,
                        color = if (currentTab == SkillsScreenTab.INSTALLED) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Tab 1: Discover
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        if (currentTab == SkillsScreenTab.DISCOVER) MaterialTheme.colorScheme.surfaceContainerHighest
                        else Color.Transparent
                    )
                    .clickable {
                        bitHaptics.selection()
                        currentTab = SkillsScreenTab.DISCOVER
                    },
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Explore,
                        contentDescription = null,
                        tint = if (currentTab == SkillsScreenTab.DISCOVER) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Discover ($discoverCount)",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (currentTab == SkillsScreenTab.DISCOVER) FontWeight.Bold else FontWeight.Medium,
                        color = if (currentTab == SkillsScreenTab.DISCOVER) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Tab 2: Add
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        if (currentTab == SkillsScreenTab.ADD) MaterialTheme.colorScheme.surfaceContainerHighest
                        else Color.Transparent
                    )
                    .clickable {
                        bitHaptics.selection()
                        currentTab = SkillsScreenTab.ADD
                    },
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Terminal,
                        contentDescription = null,
                        tint = if (currentTab == SkillsScreenTab.ADD) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Add",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (currentTab == SkillsScreenTab.ADD) FontWeight.Bold else FontWeight.Medium,
                        color = if (currentTab == SkillsScreenTab.ADD) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // ── 3. TAB BODIES ──
        when (currentTab) {
            SkillsScreenTab.INSTALLED -> {
                Box(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = lazyListState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 88.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Search bar & filters
                        item(key = "search_and_filters") {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(44.dp)
                                        .background(
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            shape = RoundedCornerShape(24.dp)
                                        )
                                        .border(
                                            width = 1.dp,
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                            shape = RoundedCornerShape(24.dp)
                                        )
                                        .padding(horizontal = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = TnIcons.Search,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    BasicTextField(
                                        value = searchQuery,
                                        onValueChange = { searchQuery = it },
                                        singleLine = true,
                                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                                            color = MaterialTheme.colorScheme.onSurface
                                        ),
                                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                        modifier = Modifier.weight(1f),
                                        decorationBox = { innerTextField ->
                                            Box(contentAlignment = Alignment.CenterStart) {
                                                if (searchQuery.isEmpty()) {
                                                    Text(
                                                        text = "Search skills or /commands...",
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                                    )
                                                }
                                                innerTextField()
                                            }
                                        }
                                    )
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(
                                            onClick = { searchQuery = "" },
                                            modifier = Modifier.size(24.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = "Clear",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }

                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    items(filters.size) { index ->
                                        val isSelected = selectedFilterIndex == index
                                        FilterChip(
                                            selected = isSelected,
                                            onClick = {
                                                bitHaptics.selection()
                                                selectedFilterIndex = index
                                            },
                                            label = {
                                                Text(
                                                    text = filters[index],
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                                )
                                            },
                                            shape = RoundedCornerShape(16.dp),
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                                                labelColor = MaterialTheme.colorScheme.onSurfaceVariant
                                            ),
                                            border = FilterChipDefaults.filterChipBorder(
                                                enabled = true,
                                                selected = isSelected,
                                                borderColor = if (isSelected) Color.Transparent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                                            )
                                        )
                                    }
                                }
                            }
                        }

                        // Skills list
                        if (filteredSkills.isEmpty()) {
                            item(key = "empty_state") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 40.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Code,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.outlineVariant,
                                            modifier = Modifier.size(48.dp)
                                        )
                                        Text(
                                            text = if (searchQuery.isNotEmpty()) "No skills match \"$searchQuery\"" else "No skills in this category",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "Explore the Discover tab or install via Command",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        } else {
                            items(
                                items = filteredSkills,
                                key = { it.id }
                            ) { skill ->
                                ReorderableItem(
                                    state = reorderableState,
                                    key = skill.id,
                                    enabled = isReorderMode
                                ) { isDragging ->
                                    val slug = skillManager.getSkillSlug(skill)
                                    if (!skill.isBuiltIn && !isReorderMode) {
                                        PhysicsSwipeToDelete(
                                            onDelete = {
                                                skillManager.removeSkill(skill.id)
                                                Toast.makeText(context, "Removed \"${skill.name}\"", Toast.LENGTH_SHORT).show()
                                            }
                                        ) {
                                            SkillCard(
                                                skill = skill,
                                                slug = slug,
                                                isDragging = isDragging,
                                                isReorderMode = isReorderMode,
                                                onToggle = { enabled -> skillManager.toggleSkill(skill.id, enabled) },
                                                onClick = {
                                                    bitHaptics.pop()
                                                    activeSheet = ActiveSkillSheet.Detail(skill)
                                                }
                                            )
                                        }
                                    } else {
                                        SkillCard(
                                            skill = skill,
                                            slug = slug,
                                            isDragging = isDragging,
                                            isReorderMode = isReorderMode,
                                            dragHandle = {
                                                IconButton(onClick = {}, modifier = Modifier.draggableHandle()) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.DragHandle,
                                                        contentDescription = "Reorder",
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                                        modifier = Modifier.size(22.dp)
                                                    )
                                                }
                                            },
                                            onToggle = { enabled -> skillManager.toggleSkill(skill.id, enabled) },
                                            onClick = {
                                                bitHaptics.pop()
                                                activeSheet = ActiveSkillSheet.Detail(skill)
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        item(key = "bottom_spacer") {
                            Spacer(modifier = Modifier.height(24.dp))
                        }
                    }

                    ExtendedFloatingActionButton(
                        onClick = {
                            bitHaptics.pop()
                            activeSheet = ActiveSkillSheet.Create
                        },
                        icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                        text = { Text("New skill") },
                        shape = RoundedCornerShape(16.dp),
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(16.dp)
                    )
                }
            }

            SkillsScreenTab.DISCOVER -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 88.dp)
                ) {
                    item(key = "discover_search_and_filters") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            // Search bar
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp)
                                    .background(
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        shape = RoundedCornerShape(24.dp)
                                    )
                                    .border(
                                        width = 1.dp,
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                        shape = RoundedCornerShape(24.dp)
                                    )
                                    .padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = TnIcons.Search,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                BasicTextField(
                                    value = marketplaceQuery,
                                    onValueChange = { marketplaceQuery = it },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                                        color = MaterialTheme.colorScheme.onSurface
                                    ),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    modifier = Modifier.weight(1f),
                                    decorationBox = { innerTextField ->
                                        Box(contentAlignment = Alignment.CenterStart) {
                                            if (marketplaceQuery.isEmpty()) {
                                                Text(
                                                    text = "Search skills, plugins, npm tools...",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                                )
                                            }
                                            innerTextField()
                                        }
                                    }
                                )
                                if (marketplaceQuery.isNotEmpty()) {
                                    IconButton(
                                        onClick = { marketplaceQuery = "" },
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Clear",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }

                            // Category chips
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                items(SkillMarketplaceCatalog.categories) { cat ->
                                    val isSelected = selectedMarketplaceCategory == cat
                                    FilterChip(
                                        selected = isSelected,
                                        onClick = {
                                            bitHaptics.selection()
                                            selectedMarketplaceCategory = cat
                                        },
                                        label = {
                                            Text(
                                                text = cat,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                            )
                                        },
                                        shape = RoundedCornerShape(16.dp),
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                                            labelColor = MaterialTheme.colorScheme.onSurfaceVariant
                                        ),
                                        border = FilterChipDefaults.filterChipBorder(
                                            enabled = true,
                                            selected = isSelected,
                                            borderColor = if (isSelected) Color.Transparent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                                        )
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${marketplaceSearchResults.size} skills available",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (marketplaceQuery.isNotEmpty() || selectedMarketplaceCategory != "All") {
                                    TextButton(
                                        onClick = {
                                            marketplaceQuery = ""
                                            selectedMarketplaceCategory = "All"
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Text("Reset Filters", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }

                    if (isLoadingMarketplace) {
                        item(key = "loading_indicator") {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    if (marketplaceSearchResults.isEmpty() && !isLoadingMarketplace) {
                        item(key = "empty_discover") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 40.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Explore,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.outlineVariant,
                                        modifier = Modifier.size(48.dp)
                                    )
                                    Text(
                                        text = "No skills found for \"$marketplaceQuery\"",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Try searching for frontend, security, git, or npm package names",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        items(
                            items = marketplaceSearchResults.distinctBy { it.id },
                            key = { "mkt_${it.id}" }
                        ) { listing ->
                            val isInstalled = skills.any {
                                it.name.equals(listing.name, ignoreCase = true) || it.id.contains(listing.id)
                            }
                            SkillMarketplaceCard(
                                listing = listing,
                                isInstalled = isInstalled,
                                installStatus = installingSkills[listing.id],
                                onInstall = { startMarketplaceInstall(listing) },
                                onCancelInstall = { cancelMarketplaceInstall(listing.id) },
                                onClick = {
                                    bitHaptics.pop()
                                    selectedMarketplaceListing = listing
                                }
                            )
                        }
                    }
                }
            }

            SkillsScreenTab.ADD -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 88.dp)
                ) {
                    // Command Section
                    item(key = "command_install_card") {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primaryContainer),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Terminal,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Column {
                                        Text(
                                            text = "Install by Command",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "npm, npx, git clone, or claude plugin",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                Text(
                                    text = "Paste an installer command, npm package, GitHub repository link, or Claude plugin install command:",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                OutlinedTextField(
                                    value = commandInput,
                                    onValueChange = { commandInput = it },
                                    placeholder = { Text("npm i <pkg>, npx <pkg>, or git clone <url>", fontFamily = FontFamily.Monospace, fontSize = 13.sp) },
                                    singleLine = false,
                                    maxLines = 3,
                                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                )

                                // Suggestions row
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = "Quick Examples:",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    val examples = listOf(
                                        "npx skills add anthropics/skills",
                                        "https://github.com/obra/superpowers",
                                        "claude plugin install superpowers",
                                        "npm i @modelcontextprotocol/server-filesystem"
                                    )
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        items(examples) { ex ->
                                            SuggestionChip(
                                                onClick = {
                                                    bitHaptics.selection()
                                                    commandInput = ex
                                                },
                                                label = {
                                                    Text(ex, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                                                },
                                                shape = RoundedCornerShape(12.dp)
                                            )
                                        }
                                    }
                                }

                                Button(
                                    onClick = {
                                        if (commandInput.isNotBlank() && commandExecution !is CommandExecutionState.Running) {
                                            val cmd = commandInput.trim()
                                            commandExecution = CommandExecutionState.Running(cmd)
                                            coroutineScope.launch {
                                                val res = InstallCommands.processCommand(context, cmd, skillManager)
                                                when (res) {
                                                    is InstallCommandResult.SkillResult -> {
                                                        bitHaptics.success()
                                                        commandExecution = CommandExecutionState.Success(cmd, res.installMessage)
                                                        commandInput = ""
                                                    }
                                                    is InstallCommandResult.McpResult -> {
                                                        bitHaptics.success()
                                                        commandExecution = CommandExecutionState.Success(cmd, "Registered MCP server '${res.name}' at ${res.url}")
                                                        commandInput = ""
                                                    }
                                                    is InstallCommandResult.Error -> {
                                                        bitHaptics.thud()
                                                        commandExecution = CommandExecutionState.Failed(cmd, res.message)
                                                    }
                                                }
                                            }
                                        }
                                    },
                                    enabled = commandInput.isNotBlank() && commandExecution !is CommandExecutionState.Running,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    if (commandExecution is CommandExecutionState.Running) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            strokeWidth = 2.dp
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Installing...")
                                    } else {
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Run & Install")
                                    }
                                }

                                when (val execution = commandExecution) {
                                    is CommandExecutionState.Success -> {
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(12.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.CheckCircle,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                                Text(
                                                    text = execution.outputMessage,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                                )
                                            }
                                        }
                                    }
                                    is CommandExecutionState.Failed -> {
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(12.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Error,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.error,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                                Text(
                                                    text = execution.errorMessage,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onErrorContainer
                                                )
                                            }
                                        }
                                    }
                                    else -> {}
                                }
                            }
                        }
                    }

                    // Local File / Archive Section
                    item(key = "local_archive_import_card") {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.secondaryContainer),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.FolderZip,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Column {
                                        Text(
                                            text = "Import Local Archive / File",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = ".zip, .tar.gz, .tgz, .md, or .json",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                Text(
                                    text = "Select any exported skill bundle or archive from device storage. BIT extracts the bundle safely with path-traversal protection and registers sovereign agent skills.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                OutlinedButton(
                                    onClick = {
                                        bitHaptics.pop()
                                        archiveImportLauncher.launch(
                                            arrayOf("*/*", "application/zip", "application/gzip", "text/markdown", "application/json")
                                        )
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Choose File From Device")
                                }
                            }
                        }
                    }
                }
            }
        }
    }


    // Explicit State Machine Modal Switching (Only one sheet/dialog can be active)
    when (val sheet = activeSheet) {
        is ActiveSkillSheet.None -> {}
        is ActiveSkillSheet.Detail -> {
            SkillDetailSheet(
                skill = sheet.skill,
                slug = skillManager.getSkillSlug(sheet.skill),
                onDismiss = { activeSheet = ActiveSkillSheet.None },
                onToggle = { enabled ->
                    skillManager.toggleSkill(sheet.skill.id, enabled)
                    activeSheet = ActiveSkillSheet.Detail(sheet.skill.copy(enabled = enabled))
                },
                onEdit = {
                    activeSheet = ActiveSkillSheet.Edit(sheet.skill)
                },
                onDelete = {
                    skillManager.removeSkill(sheet.skill.id)
                    activeSheet = ActiveSkillSheet.None
                    Toast.makeText(context, "Deleted \"${sheet.skill.name}\"", Toast.LENGTH_SHORT).show()
                },
                onExportMd = {
                    val text = SkillExportImport.exportToSkillMd(sheet.skill)
                    val sendIntent = android.content.Intent().apply {
                        action = android.content.Intent.ACTION_SEND
                        putExtra(android.content.Intent.EXTRA_TEXT, text)
                        type = "text/plain"
                    }
                    context.startActivity(android.content.Intent.createChooser(sendIntent, "Share ${sheet.skill.name} (SKILL.md)"))
                },
                onExportJson = {
                    val json = SkillExportImport.exportToJson(sheet.skill)
                    val sendIntent = android.content.Intent().apply {
                        action = android.content.Intent.ACTION_SEND
                        putExtra(android.content.Intent.EXTRA_TEXT, json)
                        type = "application/json"
                    }
                    context.startActivity(android.content.Intent.createChooser(sendIntent, "Share ${sheet.skill.name} (JSON)"))
                },
                onUseInChat = onUseSkillInChat
            )
        }
        is ActiveSkillSheet.Create -> {
            SkillEditorSheet(
                skill = Skill(name = "", description = "", instructions = "", icon = "code"),
                isNew = true,
                onDismiss = { activeSheet = ActiveSkillSheet.None },
                onSave = { newSkill ->
                    skillManager.addSkill(newSkill)
                    activeSheet = ActiveSkillSheet.None
                    bitHaptics.success()
                    Toast.makeText(context, "Skill created", Toast.LENGTH_SHORT).show()
                }
            )
        }
        is ActiveSkillSheet.Edit -> {
            SkillEditorSheet(
                skill = sheet.skill,
                isNew = false,
                onDismiss = { activeSheet = ActiveSkillSheet.None },
                onSave = { updated ->
                    skillManager.updateSkill(updated)
                    activeSheet = ActiveSkillSheet.None
                    bitHaptics.success()
                    Toast.makeText(context, "Skill updated", Toast.LENGTH_SHORT).show()
                }
            )
        }
        is ActiveSkillSheet.ImportUrl -> {
            ImportSkillUrlDialog(
                onDismiss = { activeSheet = ActiveSkillSheet.None },
                onConfirm = { url ->
                    coroutineScope.launch {
                        val result = SkillExportImport.importFromUrl(url, context = context, skillManager = skillManager)
                        activeSheet = ActiveSkillSheet.None
                        when (result) {
                            is SkillExportImport.ImportResult.Success -> {
                                bitHaptics.success()
                                skillManager.addSkill(result.skill)
                                Toast.makeText(context, "Imported \"${result.skill.name}\" from ${result.format}", Toast.LENGTH_SHORT).show()
                            }
                            is SkillExportImport.ImportResult.Error -> {
                                bitHaptics.thud()
                                Toast.makeText(context, "Import failed: ${result.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }
            )
        }
    }

    // Marketplace Detail Sheet
    selectedMarketplaceListing?.let { listing ->
        SkillMarketplaceDetailSheet(
            listing = listing,
            isInstalled = skills.any { it.name.equals(listing.name, ignoreCase = true) || it.id.contains(listing.id) },
            installStatus = installingSkills[listing.id],
            onDismiss = { selectedMarketplaceListing = null },
            onInstall = { startMarketplaceInstall(listing) },
            onCancelInstall = { cancelMarketplaceInstall(listing.id) }
        )
    }
}

// ─────────────────────────────────────────────────────────────
// MATERIAL 3 SKILL CARD & CHIPS
// ─────────────────────────────────────────────────────────────
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SkillCard(
    skill: Skill,
    slug: String,
    isDragging: Boolean = false,
    isReorderMode: Boolean = false,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(20.dp),
    dragHandle: @Composable () -> Unit = {},
    onToggle: (Boolean) -> Unit,
    onClick: () -> Unit
) {
    val bitHaptics = LocalBitHaptics.current
    val tint = getSkillCategoryTint(skill)

    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (skill.enabled) 1f else 0.6f)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (isReorderMode) {
                dragHandle()
            }

            Box(
                modifier = Modifier
                    .size(44.dp)
                    .background(tint.container, RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = getSkillIcon(skill.icon),
                    contentDescription = null,
                    tint = tint.onContainer,
                    modifier = Modifier.size(22.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = skill.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    SkillChip("/$slug", mono = true)
                    if (skill.isBuiltIn) SkillChip("Built-in")
                    if (skill.requiresWorkspace) SkillChip("Root", error = true)
                    else if (skill.isExecutable) SkillChip("Exec")
                }

                if (skill.description.isNotBlank()) {
                    Text(
                        text = skill.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            com.bit.ui.components.BitSwitch(
                checked = skill.enabled,
                onCheckedChange = {
                    bitHaptics.selection()
                    onToggle(it)
                }
            )
        }
    }
}

@Composable
fun SkillChip(text: String, mono: Boolean = false, error: Boolean = false) {
    val bg = if (error) MaterialTheme.colorScheme.errorContainer
             else MaterialTheme.colorScheme.surfaceContainerHighest
    val fg = if (error) MaterialTheme.colorScheme.onErrorContainer
             else MaterialTheme.colorScheme.onSurfaceVariant
    Text(
        text = text,
        color = fg,
        softWrap = false,
        maxLines = 1,
        style = MaterialTheme.typography.labelSmall.copy(
            fontFamily = if (mono) FontFamily.Monospace else null
        ),
        modifier = Modifier
            .background(bg, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

data class SkillTint(val container: Color, val onContainer: Color)

@Composable
fun getSkillCategoryTint(skill: Skill): SkillTint {
    val category = when {
        skill.requiresWorkspace || skill.icon?.lowercase() == "terminal" -> "terminal"
        skill.icon?.lowercase() in listOf("storage", "files") -> "storage"
        skill.icon?.lowercase() in listOf("code", "dev") -> "code"
        skill.icon?.lowercase() in listOf("psychology", "memory", "vault") -> "memory"
        skill.icon?.lowercase() in listOf("search", "web") -> "search"
        else -> "planning"
    }
    return when (category) {
        "terminal" -> SkillTint(
            container = MaterialTheme.colorScheme.tertiaryContainer,
            onContainer = MaterialTheme.colorScheme.onTertiaryContainer
        )
        "storage" -> SkillTint(
            container = MaterialTheme.colorScheme.secondaryContainer,
            onContainer = MaterialTheme.colorScheme.onSecondaryContainer
        )
        "code" -> SkillTint(
            container = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f),
            onContainer = MaterialTheme.colorScheme.onPrimaryContainer
        )
        "memory" -> SkillTint(
            container = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f),
            onContainer = MaterialTheme.colorScheme.onSecondaryContainer
        )
        "search" -> SkillTint(
            container = MaterialTheme.colorScheme.primaryContainer,
            onContainer = MaterialTheme.colorScheme.onPrimaryContainer
        )
        else -> SkillTint(
            container = MaterialTheme.colorScheme.surfaceContainerHighest,
            onContainer = MaterialTheme.colorScheme.onSurface
        )
    }
}

// ─────────────────────────────────────────────────────────────
// DETAIL MODAL BOTTOM SHEET
// ─────────────────────────────────────────────────────────────
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SkillDetailSheet(
    skill: Skill,
    slug: String,
    onDismiss: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onExportMd: () -> Unit,
    onExportJson: () -> Unit,
    onUseInChat: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val bitHaptics = LocalBitHaptics.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = Standards.RadiusLg, topEnd = Standards.RadiusLg),
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f)
                .padding(horizontal = 20.dp, vertical = 6.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header Row: Icon + Name + Switch
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(Standards.RadiusSm))
                        .background(
                            if (skill.enabled) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = getSkillIcon(skill.icon),
                        contentDescription = null,
                        tint = if (skill.enabled) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = skill.name,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)
                        ) {
                            Text(
                                text = "/$slug",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = if (skill.isBuiltIn) "BUILT-IN" else "CUSTOM",
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }

                        if (skill.isExecutable) {
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f)
                            ) {
                                Text(
                                    text = if (skill.requiresWorkspace) "PROOT CONTAINER" else "EXECUTABLE",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }

                com.bit.ui.components.BitSwitch(
                    checked = skill.enabled,
                    onCheckedChange = {
                        bitHaptics.selection()
                        onToggle(it)
                    }
                )
            }

            // Description
            if (skill.description.isNotBlank()) {
                Text(
                    text = skill.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Instructions section
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "INSTRUCTIONS",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        letterSpacing = 1.sp
                    )

                    IconButton(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("Skill Instructions", skill.instructions))
                            bitHaptics.pop()
                            Toast.makeText(context, "Instructions copied", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "Copy instructions",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(Standards.RadiusMd),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = skill.instructions.ifBlank { "No behavioral instructions defined." },
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }

            // Action Buttons
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (onUseInChat != null) {
                    Button(
                        onClick = {
                            bitHaptics.pop()
                            onDismiss()
                            onUseInChat("/$slug ")
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(Standards.RadiusMd)
                    ) {
                        Icon(Icons.Rounded.Chat, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Use in Chat")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            bitHaptics.pop()
                            onExportMd()
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(Standards.RadiusMd)
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Share .md")
                    }

                    OutlinedButton(
                        onClick = {
                            bitHaptics.pop()
                            onExportJson()
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(Standards.RadiusMd)
                    ) {
                        Icon(Icons.Rounded.Code, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Share JSON")
                    }
                }

                if (!skill.isBuiltIn) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                bitHaptics.pop()
                                onEdit()
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(Standards.RadiusMd)
                        ) {
                            Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Edit")
                        }

                        OutlinedButton(
                            onClick = {
                                bitHaptics.thud()
                                onDelete()
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(Standards.RadiusMd),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            )
                        ) {
                            Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Delete")
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

// ─────────────────────────────────────────────────────────────
// SKILL EDITOR BOTTOM SHEET (CREATE & EDIT)
// ─────────────────────────────────────────────────────────────
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SkillEditorSheet(
    skill: Skill,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onSave: (Skill) -> Unit
) {
    var name by remember { mutableStateOf(skill.name) }
    var description by remember { mutableStateOf(skill.description) }
    var instructions by remember { mutableStateOf(skill.instructions) }
    var icon by remember { mutableStateOf(skill.icon ?: "terminal") }
    var enabled by remember { mutableStateOf(skill.enabled) }

    val iconOptions = listOf(
        "terminal" to Icons.Rounded.Terminal,
        "code" to Icons.Rounded.Code,
        "mcp" to TnIcons.Mcp,
        "search" to Icons.Rounded.Search,
        "storage" to Icons.Rounded.Storage,
        "security" to Icons.Rounded.Security,
        "auto" to Icons.Rounded.AutoAwesome,
        "translate" to Icons.Rounded.Translate,
        "brush" to Icons.Rounded.Brush,
        "psychology" to Icons.Rounded.Psychology
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = Standards.RadiusLg, topEnd = Standards.RadiusLg),
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.9f)
                .padding(horizontal = 20.dp, vertical = 6.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = if (isNew) "Create Agent Skill" else "Edit Skill",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            // Name
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Skill Name") },
                placeholder = { Text("e.g. Code Reviewer") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(Standards.RadiusMd)
            )

            // Description
            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("Description") },
                placeholder = { Text("What does this skill help with?") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(Standards.RadiusMd)
            )

            // Icon Picker
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "ICON",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(iconOptions) { (key, vector) ->
                        val isSelected = icon == key
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(Standards.RadiusSm))
                                .background(
                                    if (isSelected) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceContainerHigh
                                )
                                .border(
                                    1.dp,
                                    if (isSelected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                    RoundedCornerShape(Standards.RadiusSm)
                                )
                                .clickable { icon = key },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = vector,
                                contentDescription = key,
                                tint = if (isSelected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            // Instructions
            OutlinedTextField(
                value = instructions,
                onValueChange = { instructions = it },
                label = { Text("Behavioral Instructions (Markdown)") },
                placeholder = { Text("Instructions injected into system prompt when this skill is invoked...") },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp),
                shape = RoundedCornerShape(Standards.RadiusMd)
            )

            // Enable switch
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Enable Skill Immediately",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                com.bit.ui.components.BitSwitch(
                    checked = enabled,
                    onCheckedChange = { enabled = it }
                )
            }

            // Save / Cancel Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(Standards.RadiusMd)
                ) {
                    Text("Cancel")
                }

                Button(
                    onClick = {
                        if (name.isNotBlank()) {
                            onSave(
                                skill.copy(
                                    name = name.trim(),
                                    description = description.trim(),
                                    instructions = instructions.trim(),
                                    icon = icon,
                                    enabled = enabled,
                                    isBuiltIn = false
                                )
                            )
                        }
                    },
                    enabled = name.isNotBlank(),
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(Standards.RadiusMd)
                ) {
                    Text(if (isNew) "Create" else "Save")
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

private fun getSkillIcon(icon: String?): ImageVector {
    return when (icon?.lowercase()) {
        "mcp" -> TnIcons.Mcp
        "search" -> Icons.Rounded.Search
        "storage" -> Icons.Rounded.Storage
        "terminal" -> Icons.Rounded.Terminal
        "code" -> Icons.Rounded.Code
        "security" -> Icons.Rounded.Security
        "translate" -> Icons.Rounded.Translate
        "brush" -> Icons.Rounded.Brush
        "psychology" -> Icons.Rounded.Psychology
        "auto" -> Icons.Rounded.AutoAwesome
        else -> Icons.Rounded.Terminal
    }
}

@Composable
private fun ImportSkillUrlDialog(
    onDismiss: () -> Unit,
    onConfirm: (url: String) -> Unit
) {
    var url by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!loading) onDismiss() },
        icon = {
            Icon(
                Icons.Rounded.CloudDownload,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp)
            )
        },
        title = {
            Text(
                "Import From URL / Git",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Paste a GitHub repo (owner/repo or URL), SKILL.md URL, or skill JSON:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    placeholder = { Text("https://github.com/owner/repo or owner/repo") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(Standards.RadiusMd)
                )
                if (loading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (url.isNotBlank()) {
                        loading = true
                        onConfirm(url.trim())
                    }
                },
                enabled = url.isNotBlank() && !loading
            ) {
                Text("Import")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !loading
            ) {
                Text("Cancel")
            }
        }
    )
}


// ─────────────────────────────────────────────────────────────
// MARKETPLACE CARD & DETAIL SHEET
// ─────────────────────────────────────────────────────────────
@Composable
fun SkillMarketplaceCard(
    listing: SkillMarketplaceListing,
    isInstalled: Boolean,
    installStatus: SkillInstallStatus? = null,
    onInstall: () -> Unit,
    onCancelInstall: () -> Unit = {},
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(Standards.RadiusLg),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = when (listing.icon) {
                                "palette" -> Icons.Rounded.Palette
                                "shield" -> Icons.Rounded.Security
                                "search" -> Icons.Rounded.Search
                                "terminal" -> Icons.Rounded.Terminal
                                "sparkles" -> Icons.Rounded.AutoAwesome
                                else -> Icons.Rounded.Code
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = listing.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (listing.isFeatured) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                    modifier = Modifier.padding(start = 2.dp)
                                ) {
                                    Text(
                                        text = "Featured",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }

                        Text(
                            text = "by ${listing.author} • v${listing.version}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                val actionButtonState = resolveSkillActionButtonState(
                    isInstalled = isInstalled,
                    installStatus = installStatus
                )
                GetButton(
                    state = actionButtonState,
                    modelName = listing.name,
                    onGet = onInstall,
                    onCancel = onCancelInstall,
                    availableLabel = "Install",
                    canCancelProcessing = true
                )
            }

            AnimatedVisibility(visible = installStatus != null && !isInstalled) {
                installStatus?.let { status ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = status.statusText,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            status.progress?.let { frac ->
                                Text(
                                    text = "${(frac.coerceIn(0f, 1f) * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        if (status.progress != null) {
                            LinearProgressIndicator(
                                progress = { status.progress.coerceIn(0.03f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(3.dp)
                                    .clip(CircleShape),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(3.dp)
                                    .clip(CircleShape),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                            )
                        }
                    }
                }
            }

            Text(
                text = listing.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest
                ) {
                    Text(
                        text = listing.category,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Star,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "${listing.stars}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (listing.downloads.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = listing.downloads,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SkillMarketplaceDetailSheet(
    listing: SkillMarketplaceListing,
    isInstalled: Boolean,
    installStatus: SkillInstallStatus? = null,
    onDismiss: () -> Unit,
    onInstall: () -> Unit,
    onCancelInstall: () -> Unit = {}
) {
    val isValidManifest = listing.name.isNotBlank() &&
        (listing.instructions.isNotBlank() || !listing.repoUrl.isNullOrBlank() || !listing.npmPackage.isNullOrBlank())
    val validationError = when {
        listing.name.isBlank() -> "Manifest invalid: missing skill name"
        listing.instructions.isBlank() && listing.repoUrl.isNullOrBlank() && listing.npmPackage.isNullOrBlank() ->
            "Manifest invalid: missing instructions or repository source"
        else -> null
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = when (listing.icon) {
                            "palette" -> Icons.Rounded.Palette
                            "shield" -> Icons.Rounded.Security
                            "search" -> Icons.Rounded.Search
                            "terminal" -> Icons.Rounded.Terminal
                            "sparkles" -> Icons.Rounded.AutoAwesome
                            else -> Icons.Rounded.Code
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(24.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = listing.name,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "by ${listing.author} • v${listing.version} • ${listing.category}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Manifest Validation Error Banner (if any)
            if (validationError != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = validationError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            Text(
                text = listing.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            // Permissions & Access Capabilities Section
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "What this skill can access",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )

                    val perms = buildList {
                        if (listing.repoUrl != null || listing.npmPackage != null || listing.tools.any { it.contains("search") || it.contains("fetch") }) {
                            add("Network & Internet" to Icons.Rounded.Wifi)
                        }
                        if (listing.requiresWorkspace || listing.npmPackage != null) {
                            add("Linux PRoot Sandbox" to Icons.Rounded.Terminal)
                            add("Workspace Filesystem" to Icons.Rounded.Folder)
                        }
                        if (listing.tools.isNotEmpty()) {
                            add("Tools: ${listing.tools.joinToString(", ")}" to Icons.Rounded.Build)
                        }
                        if (isEmpty()) {
                            add("Pure Conversational / Prompt Instructions" to Icons.Rounded.Description)
                        }
                    }

                    perms.forEach { (label, icon) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (listing.instructions.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "Instructions / Capability Preview",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = listing.instructions.take(400) + if (listing.instructions.length > 400) "..." else "",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (listing.repoUrl != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Link,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Source: github.com/${listing.repoUrl}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            if (isInstalled) {
                FilledTonalButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                    shape = DesignTokens.CapsuleShape
                ) {
                    Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Installed")
                }
            } else if (installStatus != null) {
                val sheetBtnState = resolveSkillActionButtonState(
                    isInstalled = false,
                    installStatus = installStatus
                )
                Surface(
                    shape = DesignTokens.CapsuleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val pctText = installStatus.progress?.let { " ${(it.coerceIn(0f, 1f) * 100).toInt()}%" }.orEmpty()
                        Text(
                            text = "${installStatus.statusText}$pctText",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum"
                            ),
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        GetButton(
                            state = sheetBtnState,
                            modelName = listing.name,
                            onGet = {},
                            onCancel = onCancelInstall,
                            canCancelProcessing = true
                        )
                    }
                }
            } else {
                Button(
                    onClick = onInstall,
                    enabled = isValidManifest,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                    shape = DesignTokens.CapsuleShape
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Install as Sovereign Skill")
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
