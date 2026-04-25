package com.pofsensor.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pofsensor.app.analysis.AnalysisViewModel
import com.pofsensor.app.analysis.SessionEntry
import com.pofsensor.app.data.ColorChannel
import com.pofsensor.app.data.RoiRect
import com.pofsensor.app.ui.theme.AccentCyan

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalibrationFlowScreen(
    onBack: () -> Unit,
    onNavigateToResults: () -> Unit,
    analysisViewModel: AnalysisViewModel = viewModel()
) {
    val state by analysisViewModel.uiState.collectAsState()
    val context = LocalContext.current
    var currentStep by remember { mutableStateOf(1) }
    
    // Step 1: Selected session
    var selectedSession by remember { mutableStateOf<SessionEntry?>(null) }
    // Step 2: Selected channel
    var selectedChannel by remember { mutableStateOf(ColorChannel.G) }
    // Step 3: RI Values
    val defaultRIs = listOf(1.3478, 1.3509, 1.3541, 1.3573, 1.3606, 1.3648)
    var useDefaultRIs by remember { mutableStateOf(true) }
    val customRIs = remember { mutableStateListOf(*defaultRIs.map { it.toString() }.toTypedArray()) }

    // External folder picker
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
            title = { Text("Importing Session...") },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    CircularProgressIndicator(color = AccentCyan)
                    Spacer(Modifier.height(16.dp))
                    Text(state.importProgress)
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Calibration Pipeline") },
                navigationIcon = {
                    IconButton(onClick = {
                        if (currentStep > 1) currentStep-- else onBack()
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { inner ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner)
                .padding(24.dp)
        ) {
            Text(
                "Step $currentStep of 4",
                style = MaterialTheme.typography.labelLarge,
                color = AccentCyan
            )
            
            Spacer(modifier = Modifier.height(16.dp))

            when (currentStep) {
                1 -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Select Session Folder", style = MaterialTheme.typography.titleLarge)
                        TextButton(onClick = { importLauncher.launch(null) }) {
                            Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Import from Phone")
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    LazyColumn(modifier = Modifier.weight(1f)) {
                        items(state.sessions) { session ->
                            Card(
                                onClick = { selectedSession = session },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (selectedSession == session) 
                                        AccentCyan.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceVariant
                                )
                            ) {
                                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Folder, contentDescription = null)
                                    Spacer(Modifier.width(12.dp))
                                    Column {
                                        Text(session.displayLabel, fontWeight = FontWeight.Bold)
                                        Text("${session.imageCount} images", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                    Button(
                        onClick = { currentStep = 2 },
                        enabled = selectedSession != null,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Next")
                    }
                }
                2 -> {
                    Text("Choose Color Channel", style = MaterialTheme.typography.titleLarge)
                    Spacer(modifier = Modifier.height(24.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ColorChannel.entries.forEach { channel ->
                            FilterChip(
                                selected = selectedChannel == channel,
                                onClick = { selectedChannel = channel },
                                label = { Text(channel.name) }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Button(onClick = { currentStep = 3 }, modifier = Modifier.fillMaxWidth()) {
                        Text("Next")
                    }
                }
                3 -> {
                    Text("RI Values Setup", style = MaterialTheme.typography.titleLarge)
                    Spacer(modifier = Modifier.height(16.dp))
                    
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(
                            selected = useDefaultRIs,
                            onClick = { useDefaultRIs = true },
                            label = { Text("Default") }
                        )
                        Spacer(Modifier.width(12.dp))
                        FilterChip(
                            selected = !useDefaultRIs,
                            onClick = { useDefaultRIs = false },
                            label = { Text("Custom") }
                        )
                    }
                    
                    Spacer(modifier = Modifier.height(16.dp))
                    
                    if (useDefaultRIs) {
                        Text("Using defined values: ${defaultRIs.joinToString(", ")}", 
                             style = MaterialTheme.typography.bodyMedium)
                    } else {
                        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                            customRIs.forEachIndexed { index, value ->
                                OutlinedTextField(
                                    value = value,
                                    onValueChange = { customRIs[index] = it },
                                    label = { Text("Value ${index + 1}") },
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                                )
                            }
                        }
                    }
                    
                    Spacer(modifier = Modifier.weight(1f))
                    Button(onClick = { currentStep = 4 }, modifier = Modifier.fillMaxWidth()) {
                        Text("Next")
                    }
                }
                4 -> {
                    Text("Run Analysis", style = MaterialTheme.typography.titleLarge)
                    Spacer(modifier = Modifier.height(16.dp))
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Summary", fontWeight = FontWeight.Bold)
                            Text("Session: ${selectedSession?.displayLabel}")
                            Text("Channel: ${selectedChannel.name}")
                            Text("RI Mode: ${if (useDefaultRIs) "Default" else "Custom"}")
                        }
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Button(
                        onClick = {
                            val session = selectedSession ?: return@Button
                            val riValues = if (useDefaultRIs) defaultRIs else customRIs.mapNotNull { it.toDoubleOrNull() }
                            
                            analysisViewModel.setChannel(selectedChannel)
                            analysisViewModel.selectOnly(session)
                            
                            analysisViewModel.runAnalysis(
                                roi = session.sessionConfig?.roi ?: RoiRect(0, 0, 100, 100),
                                xValues = riValues,
                                isCalibrationMode = true
                            )
                            onNavigateToResults()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentCyan)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Start Scientific Pipeline", color = Color.Black)
                    }
                }
            }
        }
    }
}
