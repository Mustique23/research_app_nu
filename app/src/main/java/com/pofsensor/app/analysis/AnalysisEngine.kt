package com.pofsensor.app.analysis

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import com.pofsensor.app.data.ColorChannel
import com.pofsensor.app.data.RoiRect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt
import com.pofsensor.app.data.SessionConfig
import kotlinx.serialization.json.Json
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.roundToLong

// ─────────────────────────────────────────────────────────────────────────────
// Data classes — results produced by the engine
// ─────────────────────────────────────────────────────────────────────────────

data class FrameIntensity(
    val index: Int,
    val rawMean: Double
)

data class SessionAnalysisResult(
    val folderName: String,
    val channel: ColorChannel,
    val rawIntensities: List<Double>,
    val smoothedIntensities: List<Double>,
    val sessionMean: Double,      // Mean of raw data
    val sessionStd: Double,       // Std of raw data
    val flattenedValue: Double,   // Average of dominant modes (Task 1)
    val dominantModes: List<Double>,
    val frameCount: Int,
    val captureIntervalSeconds: Double = 1.0
)

data class NormalizedResult(
    val folderName: String,
    val percentResponse: List<Double>,
    val meanPercentResponse: Double,
    val stdPercentResponse: Double
)

data class RegressionResult(
    val slope: Double,
    val intercept: Double,
    val rSquared: Double,
    val fittedY: List<Double>,
    val xValues: List<Double>,
    val yValues: List<Double>
)

data class LodResult(
    val yBlank: Double,
    val sigmaMax: Double,
    val threshold: Double,
    val lodValue: Double,
    val lodLog10: Double,
    val lodDisplayText: String
)

// ─────────────────────────────────────────────────────────────────────────────
// AnalysisEngine — stateless, pure-function approach
// ─────────────────────────────────────────────────────────────────────────────

object AnalysisEngine {

    // ── 1. ROI Mean Extraction ──────────────────────────────────────────────

    fun extractRoiMean(jpegFile: File, roi: RoiRect, channel: ColorChannel): Double {
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = BitmapFactory.decodeFile(jpegFile.absolutePath, options)
            ?: throw IllegalStateException("Cannot decode ${jpegFile.name}")

        val x = roi.x.coerceIn(0, bitmap.width - 1)
        val y = roi.y.coerceIn(0, bitmap.height - 1)
        val w = roi.width.coerceAtMost(bitmap.width - x)
        val h = roi.height.coerceAtMost(bitmap.height - y)

        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, x, y, w, h)
        bitmap.recycle()

        var sum = 0.0
        for (px in pixels) {
            sum += when (channel) {
                ColorChannel.R -> Color.red(px).toDouble()
                ColorChannel.G -> Color.green(px).toDouble()
                ColorChannel.B -> Color.blue(px).toDouble()
            }
        }
        return sum / pixels.size
    }

    suspend fun extractAllFrames(
        sessionDir: File,
        roi: RoiRect,
        channel: ColorChannel
    ): List<FrameIntensity> = withContext(Dispatchers.IO) {
        val imageFiles = sessionDir.listFiles { f ->
            if (!f.isFile) return@listFiles false
            val name = f.name.lowercase()
            name.endsWith(".jpg") || name.endsWith(".jpeg")
        }?.sortedBy { it.name } ?: emptyList()

        imageFiles.mapIndexed { idx, file ->
            FrameIntensity(
                index = idx + 1,
                rawMean = extractRoiMean(file, roi, channel)
            )
        }
    }


    // ── 2. Smoothing: 20-point Moving Average ──────────────────────────────

    fun movingAverage(signal: List<Double>, windowSize: Int = 20): List<Double> {
        if (signal.isEmpty()) return emptyList()
        val n = signal.size
        val left = (windowSize - 1) / 2
        val right = windowSize / 2
        return List(n) { i ->
            val lo = (i - left).coerceAtLeast(0)
            val hi = (i + right).coerceAtMost(n - 1)
            var s = 0.0
            for (j in lo..hi) s += signal[j]
            s / (hi - lo + 1)
        }
    }

    // ── 3. Task 1: Dominant Mode Finder ───────────────────────────────────

    /**
     * Identifies the top N most frequent intensity values (modes).
     * Uses a histogram-like binning by rounding to 3 decimal places.
     */
    fun findDominantModes(signal: List<Double>, topN: Int = 5): List<Double> {
        if (signal.isEmpty()) return emptyList()
        
        // Use a frequency map with rounded values (precision 0.001)
        val freqMap = mutableMapOf<Long, Int>()
        signal.forEach { val key = (it * 1000).roundToLong(); freqMap[key] = (freqMap[key] ?: 0) + 1 }
        
        return freqMap.entries
            .sortedByDescending { it.value }
            .take(topN)
            .map { it.key / 1000.0 }
    }


    // ── 4. Task 2: Precise Response Formula ──────────────────────────────

    /**
     * Response (%) = ((Mean_Blank - Mean_Sample) / Mean_Blank) * 100
     */
    fun calculateResponse(sampleMean: Double, blankMean: Double): Double {
        if (blankMean == 0.0) return 0.0
        return ((blankMean - sampleMean) / blankMean) * 100.0
    }


    // ── 5. Full single-session analysis pipeline ───────────────────────────

    suspend fun analyzeSession(
        sessionDir: File,
        roi: RoiRect,
        channel: ColorChannel,
        smoothingWindow: Int = 20
    ): SessionAnalysisResult {
        val frames = extractAllFrames(sessionDir, roi, channel)
        val rawValues = frames.map { it.rawMean }
        val smoothed = movingAverage(rawValues, smoothingWindow)

        // Task 1: Dominant Modes & Flattened Value
        val modes = findDominantModes(smoothed, 5)
        val flattenedValue = if (modes.isNotEmpty()) modes.average() else 0.0

        val sessionMean = if (rawValues.isNotEmpty()) rawValues.average() else 0.0
        val sessionStd = stdDev(rawValues)

        val interval = try {
            val configFile = File(sessionDir, "session_config.json")
            if (configFile.exists()) {
                val json = Json { ignoreUnknownKeys = true }
                val config = json.decodeFromString<SessionConfig>(configFile.readText())
                config.interval_sec.toDouble()
            } else 1.0
        } catch (e: Exception) {
            1.0
        }

        return SessionAnalysisResult(
            folderName = sessionDir.name,
            channel = channel,
            rawIntensities = rawValues,
            smoothedIntensities = smoothed,
            sessionMean = sessionMean,
            sessionStd = sessionStd,
            flattenedValue = flattenedValue,
            dominantModes = modes,
            frameCount = frames.size,
            captureIntervalSeconds = interval
        )
    }


    // ── 6. Multi-session normalization ─────────────────────────────────────

    fun normalizeMultiple(
        baseline: SessionAnalysisResult,
        sessions: List<SessionAnalysisResult>
    ): List<NormalizedResult> {
        val blankMean = baseline.flattenedValue // Use flattened value for baseline reference

        return sessions.map { session ->
            // Apply Task 2 formula frame-by-frame for the graph
            val pctResponseCurve = session.smoothedIntensities.map { 
                calculateResponse(it, blankMean)
            }
            
            // The result response for this session uses its flattened value
            val meanPct = calculateResponse(session.flattenedValue, blankMean)
            val stdPct = stdDev(pctResponseCurve)

            NormalizedResult(
                folderName = session.folderName,
                percentResponse = pctResponseCurve,
                meanPercentResponse = meanPct,
                stdPercentResponse = stdPct
            )
        }
    }


    // ── 7. Linear Regression ───────────────────────────────────────────────

    fun linearRegression(xValues: List<Double>, yValues: List<Double>): RegressionResult {
        require(xValues.size == yValues.size && xValues.size >= 2) {
            "Need at least 2 matched data points for regression."
        }

        val n = xValues.size.toDouble()
        val sumX = xValues.sum()
        val sumY = yValues.sum()
        val sumXY = xValues.zip(yValues).sumOf { (x, y) -> x * y }
        val sumX2 = xValues.sumOf { it * it }

        val denom = n * sumX2 - sumX * sumX
        val slope = if (denom != 0.0) (n * sumXY - sumX * sumY) / denom else 0.0
        val intercept = (sumY - slope * sumX) / n

        val fittedY = xValues.map { slope * it + intercept }

        val meanY = sumY / n
        val ssTot = yValues.sumOf { (it - meanY).pow(2) }
        val ssRes = yValues.zip(fittedY).sumOf { (actual, pred) -> (actual - pred).pow(2) }
        val rSquared = if (ssTot != 0.0) 1.0 - ssRes / ssTot else 1.0

        return RegressionResult(
            slope = slope,
            intercept = intercept,
            rSquared = rSquared,
            fittedY = fittedY,
            xValues = xValues,
            yValues = yValues
        )
    }


    // ── 8. Task 3: Scientific LOD Calculation ─────────────────────────────

    /**
     * y_blank: mean response of baseline (should be ~0 if normalized to itself)
     * sigma_max: max std dev found across all sessions
     * threshold: y_blank + 3 * sigma_max
     * LOD: x-value where y = threshold
     */
    fun calculateLod(
        blankMeanResponse: Double,
        allSessionStdResponses: List<Double>,
        regression: RegressionResult,
        isLogConcentration: Boolean = true
    ): LodResult {
        val sigmaMax = allSessionStdResponses.maxOrNull() ?: 0.0
        val threshold = blankMeanResponse + 3.0 * sigmaMax

        // Inverse regression: threshold = m*x + b -> x = (threshold - b) / m
        val logLod = if (abs(regression.slope) > 1e-12) {
            (threshold - regression.intercept) / regression.slope
        } else {
            Double.NaN
        }

        val lodValue = if (isLogConcentration) {
            10.0.pow(logLod)
        } else {
            logLod
        }

        val lodText = if (lodValue.isNaN() || lodValue.isInfinite()) {
            "N/A"
        } else if (isLogConcentration) {
            formatMolarConcentration(lodValue)
        } else {
            "%.6f RIU".format(lodValue)
        }

        return LodResult(
            yBlank = blankMeanResponse,
            sigmaMax = sigmaMax,
            threshold = threshold,
            lodValue = lodValue,
            lodLog10 = logLod,
            lodDisplayText = lodText
        )
    }


    // ── Utility functions ──────────────────────────────────────────────────

    fun stdDev(values: List<Double>): Double {
        if (values.size < 2) return 0.0
        val mean = values.average()
        val variance = values.sumOf { (it - mean).pow(2) } / (values.size - 1)
        return sqrt(variance)
    }

    private fun formatMolarConcentration(molar: Double): String = when {
        molar.isNaN() || molar.isInfinite() -> "N/A"
        molar < 1e-15 -> "%.3g aM".format(molar * 1e18)
        molar < 1e-12 -> "%.3g fM".format(molar * 1e15)
        molar < 1e-9  -> "%.3g pM".format(molar * 1e12)
        molar < 1e-6  -> "%.3g nM".format(molar * 1e9)
        else          -> "%.3g M".format(molar)
    }
}
