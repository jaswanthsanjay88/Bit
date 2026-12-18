package com.bit.ui.screen.memory

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.bit.ui.components.BitHeaderDefaults
import com.bit.ui.components.BitHeaderRow
import com.bit.ui.components.LargePageTitle
import com.bit.ui.components.LocalBackdrop
import com.bit.ui.icons.TnIcons
import com.bit.viewmodel.ImportStep
import com.bit.viewmodel.MemoryImportViewModel
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop

/**
 * Full-screen Apple Liquid Glass Memory Import screen (replaces popup sheets).
 * Supports copying the export prompt, pasting any Markdown/bullet/JSON text,
 * or loading `.md` / `.txt` / `.json` files via Android's document picker,
 * then reviewing/re-typing entries into `user`, `feedback`, `project`, or `reference`.
 */
@Composable
fun MemoryImportScreen(
    onBackClick: () -> Unit,
    onImportFinished: () -> Unit,
    viewModel: MemoryImportViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val step by viewModel.currentStep.collectAsState()
    val pastedText by viewModel.pastedText.collectAsState()
    val parsedEntries by viewModel.parsedEntries.collectAsState()
    val errorMsg by viewModel.errorMessage.collectAsState()
    val importSummary by viewModel.importSummary.collectAsState()

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.onSuccess { text ->
                if (!text.isNullOrBlank()) {
                    viewModel.updatePastedText(text)
                    viewModel.parsePastedText()
                } else {
                    Toast.makeText(context, "Selected file is empty", Toast.LENGTH_SHORT).show()
                }
            }.onFailure {
                Toast.makeText(context, "Could not read file: ${it.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    LaunchedEffect(step) {
        if (step == ImportStep.SUCCESS) {
            importSummary?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
            viewModel.reset()
            onImportFinished()
        }
    }

    val pageBg = scheme.background
    val backdrop = rememberLayerBackdrop {
        drawRect(pageBg)
        drawContent()
    }
    val topBarInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() +
        BitHeaderDefaults.TopExtraPadding +
        BitHeaderDefaults.RowHeight + 6.dp
    val navBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(pageBg)
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize()
                .align(Alignment.TopCenter)
                .layerBackdrop(backdrop)
                .imePadding()
                .padding(
                    start = 20.dp,
                    end = 20.dp,
                    top = topBarInset,
                    bottom = navBottomPadding + 20.dp
                ),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            LargePageTitle(
                title = "Import memories",
                collapseProgress = 0f
            )

            when (step) {
                ImportStep.PROMPT -> {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text(
                            text = "Bring memories from ChatGPT, Claude, or any Markdown / JSON export directly into BIT's Global memory folder.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = { viewModel.setStep(ImportStep.PASTE) },
                                shape = CircleShape,
                                modifier = Modifier.weight(1f)
                            ) { Text("Paste text") }
                            OutlinedButton(
                                onClick = { filePicker.launch(arrayOf("text/*", "application/json")) },
                                shape = CircleShape,
                                modifier = Modifier.weight(1f)
                            ) { Text("Pick file (.md/.json)") }
                        }
                        Text(
                            text = "Export prompt for another AI",
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant
                        )
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = scheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = IMPORT_PROMPT_TEXT,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                    color = scheme.onSurfaceVariant
                                )
                                Button(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("Memory Export Prompt", IMPORT_PROMPT_TEXT))
                                        Toast.makeText(context, "Prompt copied", Toast.LENGTH_SHORT).show()
                                        viewModel.setStep(ImportStep.PASTE)
                                    },
                                    shape = CircleShape,
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("Copy prompt & continue") }
                            }
                        }
                    }
                }

                ImportStep.PASTE, ImportStep.ERROR -> {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (!errorMsg.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = scheme.errorContainer
                            ) {
                                Text(
                                    text = errorMsg!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onErrorContainer,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                        OutlinedTextField(
                            value = pastedText,
                            onValueChange = { viewModel.updatePastedText(it) },
                            label = { Text("Paste Markdown, JSON, or bullet notes") },
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            shape = RoundedCornerShape(16.dp)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = { filePicker.launch(arrayOf("text/*", "application/json")) },
                                shape = CircleShape
                            ) { Text("Load file") }
                            Button(
                                onClick = { viewModel.parsePastedText() },
                                enabled = pastedText.isNotBlank(),
                                shape = CircleShape,
                                modifier = Modifier.weight(1f)
                            ) { Text("Preview entries") }
                        }
                    }
                }

                ImportStep.PREVIEW -> {
                    val selectedCount = parsedEntries.count { it.isSelected }
                    Text(
                        text = "$selectedCount of ${parsedEntries.size} memories selected. Tap category pills to change file type.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(parsedEntries, key = { it.id }) { entry ->
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = scheme.surfaceContainerLow,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable { viewModel.toggleEntrySelection(entry.id) }
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(
                                            checked = entry.isSelected,
                                            onCheckedChange = { viewModel.toggleEntrySelection(entry.id) }
                                        )
                                        Text(
                                            text = entry.content,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = scheme.onSurface,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        listOf("user", "feedback", "project", "reference").forEach { t ->
                                            FilterChip(
                                                selected = entry.category == t,
                                                onClick = { viewModel.updateEntryCategory(entry.id, t) },
                                                label = { Text(t, style = MaterialTheme.typography.labelSmall) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TextButton(onClick = { viewModel.setStep(ImportStep.PASTE) }) { Text("Back") }
                        Button(
                            onClick = { viewModel.importSelectedMemories() },
                            enabled = selectedCount > 0,
                            shape = CircleShape,
                            modifier = Modifier.weight(1f)
                        ) { Text("Import $selectedCount memory item(s)") }
                    }
                }

                ImportStep.SUCCESS -> Unit
            }
        }

        CompositionLocalProvider(LocalBackdrop provides backdrop) {
            BitHeaderRow(
                title = "Import memories",
                titleAlpha = 0f,
                onBack = onBackClick,
                backIcon = TnIcons.ArrowLeft,
                backdrop = backdrop
            )
        }
    }
}
