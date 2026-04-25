package com.pofsensor.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PendingActions
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.ui.platform.LocalContext
import androidx.documentfile.provider.DocumentFile
import java.io.File
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pofsensor.app.analysis.AnalysisViewModel
import com.pofsensor.app.analysis.SessionEntry
import com.pofsensor.app.data.ColorChannel
import com.pofsensor.app.data.RoiRect
import com.pofsensor.app.ui.theme.AccentCyan
import com.pofsensor.app.ui.theme.AccentWarn

// ─────────────────────────────────────────────────────────────────────────────
// Module 6 — Session Selector Screen
// ─────────────────────────────────────────────────────────────────────────────

private val BaselineGold = Color(0xFFFFD54F)
private val BaselineGoldDim = Color(0x33FFD54F)
private val SelectedCyan = Color(0x224FC3F7)
private val SurfaceCardDark = Color(0xFF1C2228)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionSelectorScreen(
    onBack: () -> Unit,
    onNavigateToGraphs: () -> Unit,
    analysisViewModel: AnalysisViewModel = viewModel()
) {
    val state by analysisViewModel.uiState.collectAsState()
    val context = LocalContext.current

    // Navigation trigger
    LaunchedEffect(Unit) {
        analysisViewModel.navigationEvents.collect { event ->
            when (event) {
                is AnalysisViewModel.AnalysisNavEvent.NavigateToGraphs -> onNavigateToGraphs()
            }
        }
    }

    // Folder picker for import
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        uri?.let {
            val docFile = DocumentFile.fromTreeUri(context, it)
            if (docFile?.isDirectory == true) {
                analysisViewModel.importFromDocument(docFile, context.contentResolver)
            }
        }
    }

    // Import Progress Dialog
    if (state.isImporting) {
        AlertDialog(
            onDismissRequest = { },
            confirmButton = { },
            title = { Text("Importing Data...") },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = AccentCyan)
                    Spacer(Modifier.height(16.dp))
                    Text(state.importProgress)
                }
            }
        )
    }

    // Error dialog
    if (state.errorMessage != null) {
        AlertDialog(
            onDismissRequest = { analysisViewModel.clearError() },
            confirmButton = {
                TextButton(onClick = { analysisViewModel.clearError() }) {
                    Text("OK")
                }
            },
            title = { Text("Error") },
            text = { Text(state.errorMessage ?: "") }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Session Selector") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { analysisViewModel.scanSessions() }) {
                        Icon(Icons.Default.Refresh, "Refresh")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        floatingActionButton = {
            val selectedCount = state.sessions.count { it.isSelected }
            val baselineIdx = state.baselineIndex
            
            // Selection Logic (Paths A, B, C)
            val pathA = selectedCount == 1 && baselineIdx == -1 // Single Selection
            val pathB = selectedCount >= 2 && baselineIdx != -1 // Multi + Baseline
            val pathC = selectedCount >= 2 && baselineIdx == -1 // Multi NO Baseline

            Box {
                if (pathA || pathB) {
                    ExtendedFloatingActionButton(
                        onClick = {
                            val selectedEntries = state.sessions.filter { it.isSelected }
                            val isCal = selectedEntries.any { it.mode == "CAL" }
                            val baselineEntry = if (baselineIdx != -1) state.sessions[baselineIdx] else null
                            val roi = baselineEntry?.sessionConfig?.roi ?: RoiRect(0, 0, 100, 100)

                            analysisViewModel.runAnalysis(roi = roi, isCalibrationMode = isCal)
                        },
                        icon = { Icon(Icons.Default.PlayArrow, "Analyze") },
                        text = { 
                            Text(if (pathA) "Analyze Single" else "Analyze Batch") 
                        },
                        containerColor = AccentCyan,
                        contentColor = Color.Black
                    )
                } else if (pathC) {
                    ExtendedFloatingActionButton(
                        onClick = { /* Button is disabled but shows warning */ },
                        icon = { Icon(Icons.Default.Warning, "Wait") },
                        text = { Text("Mark one as Baseline I₀") },
                        containerColor = Color.Gray,
                        contentColor = Color.White
                    )
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Prominent Channel Selector
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "PRIMARY COLOR CHANNEL",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = AccentCyan
                )
                ChannelChipRow(
                    selected = state.selectedChannel,
                    onSelect = { analysisViewModel.setChannel(it) }
                )
            }

            // Top Actions Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Sessions List",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                
                TextButton(
                    onClick = { importLauncher.launch(null) },
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Import External Folder")
                }
            }

            // Analysis progress
            AnimatedVisibility(visible = state.isAnalyzing) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = AccentCyan
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        state.analysisProgress,
                        style = MaterialTheme.typography.bodySmall,
                        color = AccentCyan
                    )
                }
            }

            // Navigate to graphs after analysis completes
            AnimatedVisibility(visible = state.analysisComplete) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .clickable { onNavigateToGraphs() },
                    colors = CardDefaults.cardColors(
                        containerColor = Color(0xFF1B3A2F)
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = Color(0xFF66BB6A),
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Analysis Complete",
                                style = MaterialTheme.typography.titleSmall,
                                color = Color(0xFF66BB6A)
                            )
                            Text(
                                "Tap to view graphs & results →",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Session list
            when {
                state.isScanning -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = AccentCyan)
                            Spacer(Modifier.height(12.dp))
                            Text(
                                "Scanning sessions...",
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                state.sessions.isEmpty() -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                Icons.Default.Folder,
                                contentDescription = null,
                                modifier = Modifier.size(64.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(
                                "No sessions found",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                "Capture some data first via Make Photo",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                            )
                        }
                    }
                }

                else -> {
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        itemsIndexed(
                            items = state.sessions,
                            key = { _, entry -> entry.folderName }
                        ) { index, entry ->
                            SessionCard(
                                entry = entry,
                                index = index,
                                onToggleSelection = { analysisViewModel.toggleSelection(index) },
                                onSetBaseline = { analysisViewModel.setBaseline(index) },
                                onDelete = { analysisViewModel.deleteSession(index) }
                            )
                        }
                    }
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Sub-components
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun ChannelChipRow(
    selected: ColorChannel,
    onSelect: (ColorChannel) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ColorChannel.entries.forEach { ch ->
            val chipColor = when (ch) {
                ColorChannel.R -> Color(0xFFEF5350)
                ColorChannel.G -> Color(0xFF66BB6A)
                ColorChannel.B -> Color(0xFF42A5F5)
            }
            FilterChip(
                selected = selected == ch,
                onClick = { onSelect(ch) },
                label = { Text(ch.code, fontWeight = FontWeight.Bold) },
                leadingIcon = {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(chipColor)
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = chipColor.copy(alpha = 0.2f),
                    selectedLabelColor = chipColor
                )
            )
        }
    }
}

@Composable
private fun SessionCard(
    entry: SessionEntry,
    index: Int,
    onToggleSelection: () -> Unit,
    onSetBaseline: () -> Unit,
    onDelete: () -> Unit
) {
    val scale by animateFloatAsState(
        targetValue = if (entry.isSelected) 1f else 0.98f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "cardScale"
    )

    val borderColor = when {
        entry.isBaseline -> BaselineGold
        entry.isSelected -> AccentCyan.copy(alpha = 0.5f)
        else -> Color.Transparent
    }

    val cardBg = when {
        entry.isBaseline -> BaselineGoldDim
        entry.isSelected -> SelectedCyan
        else -> SurfaceCardDark
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .scale(scale)
            .border(1.dp, borderColor, RoundedCornerShape(14.dp)),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = cardBg),
        onClick = onToggleSelection
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Checkbox
            Checkbox(
                checked = entry.isSelected,
                onCheckedChange = { onToggleSelection() },
                colors = CheckboxDefaults.colors(
                    checkedColor = AccentCyan,
                    checkmarkColor = Color.Black
                )
            )

            // Info column
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (entry.mode == "CAL") Icons.Default.Science else Icons.Default.PendingActions,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = if (entry.mode == "CAL") AccentCyan else AccentWarn
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        entry.displayLabel,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(Modifier.height(4.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.PhotoLibrary,
                        contentDescription = null,
                        modifier = Modifier.size(13.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "${entry.imageCount} photos  •  ${entry.displayTimestamp}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                    )
                }
            }

            // Baseline badge / button
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (entry.isBaseline) {
                    Box(
                        modifier = Modifier
                            .clickable { onSetBaseline() } // Toggle off
                            .background(
                                Brush.horizontalGradient(
                                    listOf(BaselineGold.copy(alpha = 0.3f), BaselineGold.copy(alpha = 0.1f))
                                ),
                                RoundedCornerShape(8.dp)
                            )
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.Star,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = BaselineGold
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "I₀",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = BaselineGold
                            )
                        }
                    }
                } else {
                    TextButton(onClick = onSetBaseline) {
                        Icon(Icons.Default.StarBorder, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "Set I₀",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                        )
                    }
                }

                // Delete Button (especially for 0 photo folders)
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = "Delete",
                        tint = MaterialTheme.colorScheme.error.copy(alpha = 0.6f),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}
