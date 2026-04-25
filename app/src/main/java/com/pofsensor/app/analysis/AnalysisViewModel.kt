package com.pofsensor.app.analysis

import android.content.ContentResolver
import android.content.Intent
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pofsensor.app.data.ColorChannel
import com.pofsensor.app.data.RoiRect
import com.pofsensor.app.storage.StorageLocations
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

// ─────────────────────────────────────────────────────────────────────────────
// Task 5: Analysis Mode Definition
// ─────────────────────────────────────────────────────────────────────────────

enum class AnalysisMode {
    CALIBRATION, // X = RI, Units = %/RIU
    DETECTION    // X = log10(C), Units = %/step
}

data class AnalysisUiState(
    val sessions: List<SessionEntry> = emptyList(),
    val isScanning: Boolean = false,
    val isAnalyzing: Boolean = false,
    val analysisProgress: String = "",
    val selectedChannel: ColorChannel = ColorChannel.G,
    val baselineIndex: Int = -1,
    val mode: AnalysisMode = AnalysisMode.DETECTION,
    
    val sessionResults: List<SessionAnalysisResult> = emptyList(),
    val normalizedResults: List<NormalizedResult> = emptyList(),
    val regressionResult: RegressionResult? = null,
    val lodResult: LodResult? = null,

    val isImporting: Boolean = false,
    val importProgress: String = "",
    val errorMessage: String? = null,
    val analysisComplete: Boolean = false
)

class AnalysisViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(AnalysisUiState())
    val uiState: StateFlow<AnalysisUiState> = _uiState.asStateFlow()

    private val _navigationEvents = MutableSharedFlow<AnalysisNavEvent>()
    val navigationEvents: SharedFlow<AnalysisNavEvent> = _navigationEvents.asSharedFlow()

    sealed class AnalysisNavEvent {
        object NavigateToGraphs : AnalysisNavEvent()
    }

    init {
        scanSessions()
    }

    fun scanSessions() {
        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true, errorMessage = null, baselineIndex = -1) }
            try {
                val rootDir = StorageLocations.rootDir()
                val entries = SessionEntry.scanSessionFolders(rootDir)
                _uiState.update {
                    it.copy(
                        sessions = entries,
                        isScanning = false,
                        analysisComplete = false,
                        sessionResults = emptyList(),
                        normalizedResults = emptyList(),
                        regressionResult = null,
                        lodResult = null
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isScanning = false, errorMessage = "Scan failed: ${e.message}") }
            }
        }
    }

    fun toggleSelection(index: Int) {
        _uiState.update { state ->
            val updated = state.sessions.toMutableList()
            val current = updated[index]
            updated[index] = current.copy(isSelected = !current.isSelected)
            state.copy(sessions = updated, analysisComplete = false)
        }
    }

    fun selectOnly(session: SessionEntry) {
        _uiState.update { state ->
            val updated = state.sessions.map {
                it.copy(isSelected = it.folderName == session.folderName)
            }
            state.copy(sessions = updated, analysisComplete = false)
        }
    }

    fun setBaseline(index: Int) {
        _uiState.update { state ->
            val isCurrentlyBaseline = state.baselineIndex == index
            val newBaselineIndex = if (isCurrentlyBaseline) -1 else index
            val updated = state.sessions.mapIndexed { i, entry ->
                entry.copy(
                    isBaseline = (i == newBaselineIndex),
                    isSelected = if (i == newBaselineIndex) true else entry.isSelected
                )
            }
            state.copy(sessions = updated, baselineIndex = newBaselineIndex, analysisComplete = false)
        }
    }

    fun setChannel(channel: ColorChannel) {
        _uiState.update { it.copy(selectedChannel = channel, analysisComplete = false) }
    }

    fun setMode(mode: AnalysisMode) {
        _uiState.update { it.copy(mode = mode, analysisComplete = false) }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun runAnalysis(roi: RoiRect, xValues: List<Double>? = null, isCalibrationMode: Boolean = false) {
        val state = _uiState.value
        val baselineIdx = state.baselineIndex
        val selected = state.sessions.filter { it.isSelected }

        if (selected.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Please select at least one session.") }
            return
        }

        val isSingleSessionMode = selected.size == 1 && baselineIdx == -1
        if (!isSingleSessionMode && baselineIdx == -1) {
            _uiState.update { it.copy(errorMessage = "Please mark a baseline session (I₀) or select only one folder.") }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isAnalyzing = true,
                    analysisProgress = "Initializing pipeline...",
                    errorMessage = null,
                    analysisComplete = false,
                    sessionResults = emptyList(),
                    normalizedResults = emptyList(),
                    regressionResult = null,
                    lodResult = null,
                    mode = if (isCalibrationMode) AnalysisMode.CALIBRATION else AnalysisMode.DETECTION
                )
            }

            try {
                // 1. Analyze sessions (Task 1: Dominant Modes happens inside)
                val results = mutableListOf<SessionAnalysisResult>()
                val orderedSelected = selected.sortedBy { it.folderName }
                for ((idx, entry) in orderedSelected.withIndex()) {
                    _uiState.update { it.copy(analysisProgress = "Analyzing ${entry.folderName} (${idx + 1}/${orderedSelected.size})...") }
                    results.add(AnalysisEngine.analyzeSession(entry.folderPath, roi, state.selectedChannel))
                }

                // 2. Normalize (Task 2: Precise Formula)
                val baselineResult: SessionAnalysisResult
                val signalResults: List<SessionAnalysisResult>

                if (isSingleSessionMode) {
                    val single = results.first()
                    // In single mode, baseline is avg of first 5 frames (raw)
                    val baseRawMean = single.rawIntensities.take(5).let { if (it.isNotEmpty()) it.average() else 0.0 }
                    // Create a dummy result with this mean as the "flattenedValue" for normalization reference
                    baselineResult = single.copy(flattenedValue = baseRawMean)
                    signalResults = results
                } else {
                    val baselineEntryLocal = state.sessions[baselineIdx]
                    baselineResult = results.find { it.folderName == baselineEntryLocal.folderName }
                        ?: throw IllegalStateException("Baseline not found")
                    signalResults = results.filter { it.folderName != baselineEntryLocal.folderName }
                }

                val normalized = AnalysisEngine.normalizeMultiple(baselineResult, signalResults)

                // 3. Regression & LOD (Task 3)
                var regression: RegressionResult? = null
                var lod: LodResult? = null

                if (signalResults.size >= 2) {
                    val yVals = normalized.map { it.meanPercentResponse }
                    val xVals = xValues ?: List(yVals.size) { it.toDouble() }

                    if (xVals.size == yVals.size) {
                        regression = AnalysisEngine.linearRegression(xVals, yVals)

                        // For LOD, blank std comes from baseline's internal fluctuations (normalized to its own mean)
                        val blankNorm = baselineResult.smoothedIntensities.map { 
                            AnalysisEngine.calculateResponse(it, baselineResult.flattenedValue)
                        }
                        val allStds = mutableListOf(AnalysisEngine.stdDev(blankNorm))
                        allStds.addAll(normalized.map { it.stdPercentResponse })

                        lod = AnalysisEngine.calculateLod(
                            blankMeanResponse = 0.0, // Baseline normalized to self
                            allSessionStdResponses = allStds,
                            regression = regression,
                            isLogConcentration = (state.mode == AnalysisMode.DETECTION)
                        )
                    }
                }

                _uiState.update {
                    it.copy(
                        isAnalyzing = false,
                        sessionResults = results,
                        normalizedResults = normalized,
                        regressionResult = regression,
                        lodResult = lod,
                        analysisComplete = true
                    )
                }
                _navigationEvents.emit(AnalysisNavEvent.NavigateToGraphs)

            } catch (e: Exception) {
                _uiState.update { it.copy(isAnalyzing = false, errorMessage = "Analysis failed: ${e.message}") }
            }
        }
    }

    // --- Import/Delete methods (omitted for brevity in refactor but kept in real file) ---
    // Note: I will keep them to ensure the file remains functional.
    fun importFromDocument(source: DocumentFile, contentResolver: ContentResolver) {
        viewModelScope.launch(Dispatchers.IO) {
            val folderName = source.name ?: "Imported_${System.currentTimeMillis()}"
            val targetDir = File(StorageLocations.rootDir(), folderName)
            if (targetDir.exists()) {
                _uiState.update { it.copy(errorMessage = "Folder '$folderName' already exists.") }
                return@launch
            }
            _uiState.update { it.copy(isImporting = true, importProgress = "Counting files...") }
            try {
                targetDir.mkdirs()
                var copied = 0
                source.listFiles().forEach { file ->
                    if (file.isFile) {
                        contentResolver.openInputStream(file.uri)?.use { input ->
                            FileOutputStream(File(targetDir, file.name!!)).use { output -> input.copyTo(output) }
                        }
                        copied++
                        _uiState.update { it.copy(importProgress = "Copying $copied") }
                    }
                }
                _uiState.update { it.copy(isImporting = false) }
                scanSessions()
            } catch (e: Exception) {
                _uiState.update { it.copy(isImporting = false, errorMessage = "Import failed: ${e.message}") }
            }
        }
    }

    fun deleteSession(index: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            val session = _uiState.value.sessions.getOrNull(index) ?: return@launch
            session.folderPath.deleteRecursively()
            scanSessions()
        }
    }
}
