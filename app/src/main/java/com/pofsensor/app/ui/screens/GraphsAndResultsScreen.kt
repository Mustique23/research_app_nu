package com.pofsensor.app.ui.screens

import android.graphics.Color as AndroidColor
import android.view.ViewGroup
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.mikephil.charting.charts.LineChart
import com.github.mikephil.charting.components.Legend
import com.github.mikephil.charting.components.XAxis
import com.github.mikephil.charting.data.Entry
import com.github.mikephil.charting.data.LineData
import com.github.mikephil.charting.data.LineDataSet
import com.pofsensor.app.analysis.AnalysisMode
import com.pofsensor.app.analysis.AnalysisViewModel
import com.pofsensor.app.analysis.LodResult
import com.pofsensor.app.analysis.NormalizedResult
import com.pofsensor.app.analysis.RegressionResult
import com.pofsensor.app.analysis.SessionAnalysisResult
import com.pofsensor.app.ui.theme.AccentCyan

// ─────────────────────────────────────────────────────────────────────────────
// Module 8 — Graphs & Results Screen
// ─────────────────────────────────────────────────────────────────────────────

private val CHART_COLORS = listOf(
    AndroidColor.rgb(79, 195, 247),   // cyan
    AndroidColor.rgb(239, 83, 80),    // red
    AndroidColor.rgb(102, 187, 106),  // green
    AndroidColor.rgb(171, 71, 188),   // purple
    AndroidColor.rgb(255, 183, 77),   // amber
)

private val CHART_BG = AndroidColor.rgb(22, 27, 31)
private val AXIS_COLOR = AndroidColor.rgb(166, 176, 184)
private val GRID_COLOR = AndroidColor.argb(50, 166, 176, 184)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GraphsAndResultsScreen(
    onBack: () -> Unit,
    analysisViewModel: AnalysisViewModel = viewModel()
) {
    val state by analysisViewModel.uiState.collectAsState()
    var selectedTab by remember { mutableIntStateOf(0) }

    val tabs = listOf(
        TabItem("Raw", Icons.Default.ShowChart),
        TabItem("Flattened", Icons.Default.Timeline),
        TabItem("Regression", Icons.Default.BarChart),
        TabItem("Summary", Icons.Default.Info)
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Scientific Dashboard") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = AccentCyan,
                indicator = { tabPositions ->
                    TabRowDefaults.SecondaryIndicator(
                        modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTab]),
                        color = AccentCyan
                    )
                }
            ) {
                tabs.forEachIndexed { index, tab ->
                    Tab(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        text = { Text(tab.title, fontSize = 12.sp) },
                        icon = { Icon(tab.icon, contentDescription = null, modifier = Modifier.size(18.dp)) }
                    )
                }
            }

            AnimatedVisibility(visible = true, enter = fadeIn()) {
                when (selectedTab) {
                    0 -> RawIntensityTab(state.sessionResults)
                    1 -> FlattenedTab(state.sessionResults)
                    2 -> RegressionTab(
                        normalizedResults = state.normalizedResults,
                        regressionResult = state.regressionResult,
                        lodResult = state.lodResult,
                        mode = state.mode
                    )
                    3 -> SummaryTab(
                        sessionResults = state.sessionResults,
                        normalizedResults = state.normalizedResults,
                        regressionResult = state.regressionResult,
                        lodResult = state.lodResult,
                        mode = state.mode
                    )
                }
            }
        }
    }
}

@Composable
private fun RawIntensityTab(results: List<SessionAnalysisResult>) {
    if (results.isEmpty()) {
        EmptyChartPlaceholder("Run analysis first.")
        return
    }
    Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
        Text("Raw Intensity (pixels) vs Time (s)", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(8.dp))
        LineChartView(
            modifier = Modifier.fillMaxWidth().height(360.dp),
            dataSets = results.mapIndexed { i, r ->
                ChartDataSpec(
                    label = r.folderName,
                    xValues = List(r.rawIntensities.size) { (it * r.captureIntervalSeconds).toFloat() },
                    yValues = r.rawIntensities.map { it.toFloat() },
                    color = CHART_COLORS[i % CHART_COLORS.size]
                )
            }
        )
    }
}

@Composable
private fun FlattenedTab(results: List<SessionAnalysisResult>) {
    if (results.isEmpty()) {
        EmptyChartPlaceholder("Run analysis first.")
        return
    }
    Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
        Text("Stabilized Intensity (Dominant Modes)", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(8.dp))
        LineChartView(
            modifier = Modifier.fillMaxWidth().height(360.dp),
            dataSets = results.flatMapIndexed { i, r ->
                listOf(
                    ChartDataSpec(
                        label = "${r.folderName} (Smoothed)",
                        xValues = List(r.smoothedIntensities.size) { (it * r.captureIntervalSeconds).toFloat() },
                        yValues = r.smoothedIntensities.map { it.toFloat() },
                        color = CHART_COLORS[i % CHART_COLORS.size],
                        lineWidth = 1f
                    ),
                    ChartDataSpec(
                        label = "${r.folderName} (Flattened)",
                        xValues = listOf(0f, (r.frameCount * r.captureIntervalSeconds).toFloat()),
                        yValues = listOf(r.flattenedValue.toFloat(), r.flattenedValue.toFloat()),
                        color = CHART_COLORS[i % CHART_COLORS.size],
                        lineWidth = 3f,
                        dashed = true
                    )
                )
            }
        )
    }
}

@Composable
private fun RegressionTab(
    normalizedResults: List<NormalizedResult>,
    regressionResult: RegressionResult?,
    lodResult: LodResult?,
    mode: AnalysisMode
) {
    if (regressionResult == null) {
        EmptyChartPlaceholder("Need ≥ 2 signal sessions for regression.")
        return
    }

    val xLabel = if (mode == AnalysisMode.CALIBRATION) "Refractive Index (RI)" else "log₁₀[Concentration]"

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Regression Analysis", style = MaterialTheme.typography.titleSmall)
        }
        item {
            LineChartView(
                modifier = Modifier.fillMaxWidth().height(320.dp),
                dataSets = listOf(
                    ChartDataSpec(
                        label = "Data Points",
                        xValues = regressionResult.xValues.map { it.toFloat() },
                        yValues = regressionResult.yValues.map { it.toFloat() },
                        color = AccentCyan.toAndroidColor(),
                        drawCircles = true,
                        lineWidth = 0f
                    ),
                    ChartDataSpec(
                        label = "Linear Fit",
                        xValues = regressionResult.xValues.map { it.toFloat() },
                        yValues = regressionResult.fittedY.map { it.toFloat() },
                        color = AndroidColor.RED,
                        lineWidth = 2f,
                        dashed = true
                    )
                )
            )
        }
        item {
            StatCard(
                title = "Regression Equation",
                value = "y = %.4f·x + %.4f".format(regressionResult.slope, regressionResult.intercept),
                subtitle = "R² = %.6f".format(regressionResult.rSquared),
                icon = Icons.Default.ShowChart,
                accentColor = AccentCyan
            )
        }
        if (lodResult != null) {
            item {
                StatCard(
                    title = "Limit of Detection (LOD)",
                    value = lodResult.lodDisplayText,
                    subtitle = "Threshold = %.4f%% (blank + 3σ)".format(lodResult.threshold),
                    icon = Icons.Default.Timeline,
                    accentColor = Color(0xFFFFB74D)
                )
            }
        }
    }
}

@Composable
private fun SummaryTab(
    sessionResults: List<SessionAnalysisResult>,
    normalizedResults: List<NormalizedResult>,
    regressionResult: RegressionResult?,
    lodResult: LodResult?,
    mode: AnalysisMode
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Scientific Summary Report", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }

        items(sessionResults.size) { i ->
            val sr = sessionResults[i]
            val nr = normalizedResults.find { it.folderName == sr.folderName }
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1C2228))
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(sr.folderName, fontWeight = FontWeight.Bold, color = AccentCyan)
                    Spacer(Modifier.height(8.dp))
                    MonoRow("Mean (raw)", "%.4f px".format(sr.sessionMean))
                    MonoRow("Mean (flat)", "%.4f px".format(sr.flattenedValue))
                    MonoRow("Dominant Modes", sr.dominantModes.joinToString(", ") { "%.2f".format(it) })
                    if (nr != null) {
                        MonoRow("Response (%)", "%.4f %%".format(nr.meanPercentResponse))
                    }
                }
            }
        }

        if (regressionResult != null) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF162030))
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Analysis Metrics", fontWeight = FontWeight.Bold, color = AccentCyan)
                        Spacer(Modifier.height(8.dp))
                        MonoRow("Slope", "%.6f".format(regressionResult.slope))
                        MonoRow("R²", "%.6f".format(regressionResult.rSquared))
                        if (lodResult != null) {
                            MonoRow("LOD", lodResult.lodDisplayText)
                        }
                    }
                }
            }
        }
    }
}

private data class ChartDataSpec(
    val label: String,
    val yValues: List<Float>,
    val xValues: List<Float>? = null,
    val color: Int = AndroidColor.CYAN,
    val drawCircles: Boolean = false,
    val lineWidth: Float = 1.8f,
    val dashed: Boolean = false
)

private data class TabItem(val title: String, val icon: ImageVector)

@Composable
private fun LineChartView(
    modifier: Modifier = Modifier,
    dataSets: List<ChartDataSpec>
) {
    val context = LocalContext.current
    AndroidView(
        modifier = modifier.clip(RoundedCornerShape(12.dp)),
        factory = {
            LineChart(context).apply {
                layoutParams = ViewGroup.LayoutParams(-1, -1)
                setBackgroundColor(CHART_BG)
                description.isEnabled = false
                xAxis.apply {
                    position = XAxis.XAxisPosition.BOTTOM
                    textColor = AXIS_COLOR
                    gridColor = GRID_COLOR
                }
                axisLeft.apply {
                    textColor = AXIS_COLOR
                    gridColor = GRID_COLOR
                }
                axisRight.isEnabled = false
                legend.textColor = AXIS_COLOR
            }
        },
        update = { chart ->
            val sets = dataSets.map { spec ->
                val entries = spec.xValues?.zip(spec.yValues)?.map { Entry(it.first, it.second) }
                    ?: spec.yValues.mapIndexed { i, y -> Entry(i.toFloat(), y) }
                LineDataSet(entries, spec.label).apply {
                    color = spec.color
                    lineWidth = spec.lineWidth
                    setDrawCircles(spec.drawCircles)
                    setCircleColor(spec.color)
                    setDrawValues(false)
                    if (spec.dashed) enableDashedLine(10f, 5f, 0f)
                }
            }
            chart.data = LineData(sets)
            chart.invalidate()
        }
    )
}

@Composable
private fun MonoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
        Text(value, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), color = Color.White)
    }
}

@Composable
private fun StatCard(title: String, value: String, subtitle: String, icon: ImageVector, accentColor: Color) {
    Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFF1C2228))) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = accentColor)
            Spacer(Modifier.width(16.dp))
            Column {
                Text(title, style = MaterialTheme.typography.labelMedium, color = Color.Gray)
                Text(value, style = MaterialTheme.typography.titleMedium, color = accentColor, fontWeight = FontWeight.Bold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
            }
        }
    }
}

@Composable
private fun EmptyChartPlaceholder(message: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(message, color = Color.Gray)
    }
}

fun Color.toAndroidColor(): Int = AndroidColor.argb((alpha * 255).toInt(), (red * 255).toInt(), (green * 255).toInt(), (blue * 255).toInt())
