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
import kotlin.math.round

// ─────────────────────────────────────────────────────────────────────────────
// Module 5 — Core Scientific Components (Step 2)
// ─────────────────────────────────────────────────────────────────────────────

object SessionImageLoader {
    fun loadImages(sessionDir: File): List<File> {
        return sessionDir.listFiles { f ->
            val name = f.name.lowercase()
            f.isFile && (name.endsWith(".jpg") || name.endsWith(".jpeg"))
        }?.sortedBy { it.name } ?: emptyList()
    }
}

object ChannelExtractor {
    fun extract(pixel: Int, channel: ColorChannel): Int = when (channel) {
        ColorChannel.R -> Color.red(pixel)
        ColorChannel.G -> Color.green(pixel)
        ColorChannel.B -> Color.blue(pixel)
    }
}

object RoiIntensityExtractor {
    suspend fun extractMean(file: File, roi: RoiRect, channel: ColorChannel): Double = withContext(Dispatchers.IO) {
        val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val bitmap = BitmapFactory.decodeFile(file.absolutePath, options) ?: return@withContext 0.0
        
        val x = roi.x.coerceIn(0, bitmap.width - 1)
        val y = roi.y.coerceIn(0, bitmap.height - 1)
        val w = roi.width.coerceAtMost(bitmap.width - x)
        val h = roi.height.coerceAtMost(bitmap.height - y)

        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, x, y, w, h)
        bitmap.recycle()

        var sum = 0.0
        for (px in pixels) {
            sum += ChannelExtractor.extract(px, channel)
        }
        sum / pixels.size
    }
}

object SignalFilterEngine {
    /** 4th-order Butterworth Low-pass. */
    fun applyButterworth(signal: List<Double>): List<Double> {
        if (signal.size < 9) return signal
        // b, a from butter(4, 0.1) where Wn=0.1 (0.05/(1/2))
        val b = doubleArrayOf(0.00041659, 0.00166636, 0.00249955, 0.00166636, 0.00041659)
        val a = doubleArrayOf(1.0, -3.18063855, 3.86119435, -2.11215536, 0.43826501)
        
        // Zero-phase filtering (filtfilt equivalent): forward then backward
        val forward = DoubleArray(signal.size)
        for (i in signal.indices) {
            var res = b[0] * signal[i]
            for (j in 1..4) {
                if (i - j >= 0) res += b[j] * signal[i - j] - a[j] * forward[i - j]
            }
            forward[i] = res
        }
        
        val backward = DoubleArray(signal.size)
        for (i in signal.indices.reversed()) {
            var res = b[0] * forward[i]
            for (j in 1..4) {
                if (i + j < signal.size) res += b[j] * forward[i + j] - a[j] * backward[i + j]
            }
            backward[i] = res
        }
        
        return backward.toList()
    }

    fun applyMedian(signal: List<Double>, window: Int = 5): List<Double> {
        if (signal.isEmpty()) return emptyList()
        val half = window / 2
        return signal.mapIndexed { i, _ ->
            val sub = signal.subList(maxOf(0, i - half), minOf(signal.size, i + half + 1))
            sub.sorted()[sub.size / 2]
        }
    }

    /** Savitzky-Golay sgolayfilt(y, 3, 11). Coeffs for order 3, frame 11. */
    fun applySavitzkyGolay(signal: List<Double>): List<Double> {
        if (signal.size < 11) return signal
        val coeffs = doubleArrayOf(
            -0.083916, 0.020979, 0.102564, 0.160839, 0.195804, 0.207459, 
            0.195804, 0.160839, 0.102564, 0.020979, -0.083916
        )
        val out = signal.toDoubleArray()
        for (i in 5 until signal.size - 5) {
            var sum = 0.0
            for (j in -5..5) sum += signal[i + j] * coeffs[j + 5]
            out[i] = sum
        }
        return out.toList()
    }

    fun applyMovingAverage(signal: List<Double>, window: Int): List<Double> {
        if (signal.isEmpty()) return emptyList()
        return List(signal.size) { i ->
            val lo = maxOf(0, i - (window - 1) / 2)
            val hi = minOf(signal.size - 1, i + window / 2)
            signal.subList(lo, hi + 1).average()
        }
    }
}

object ModeFlatteningEngine {
    fun flatten(signal: List<Double>, numModes: Int, alpha: Double, roundDigits: Int = 2): List<Double> {
        if (signal.isEmpty()) return signal
        val factor = 10.0.pow(roundDigits)
        val rounded = signal.map { round(it * factor) / factor }
        val frequencies = rounded.groupingBy { it }.eachCount()
        val topModes = frequencies.entries.sortedByDescending { it.value }
            .take(numModes).map { it.key }
        val modeSignal = signal.map { valP ->
            topModes.minByOrNull { abs(valP - it) } ?: valP
        }
        return signal.zip(modeSignal).map { (orig, mode) ->
            alpha * mode + (1.0 - alpha) * orig
        }
    }
}

object NormalizationEngine {
    /** (I - I_air) / I_air * 100 */
    fun normalizeCalibration(signal: List<Double>, airMean: Double): List<Double> {
        if (airMean == 0.0) return signal.map { 0.0 }
        return signal.map { ((it - airMean) / airMean) * 100.0 }
    }

    /** (I_blank - I) / I_blank * 100 */
    fun normalizeDetection(signal: List<Double>, blankMean: Double): List<Double> {
        if (blankMean == 0.0) return signal.map { 0.0 }
        return signal.map { ((blankMean - it) / blankMean) * 100.0 }
    }
}

object RegressionEngine {
    data class Result(
        val slope: Double,
        val intercept: Double,
        val rSquared: Double,
        val fittedY: List<Double>,
        val xValues: List<Double>,
        val yValues: List<Double>
    )

    fun calculateLinearFit(x: List<Double>, y: List<Double>): Result {
        if (x.size < 2 || x.size != y.size) return Result(0.0, 0.0, 0.0, emptyList(), x, y)
        val n = x.size
        val sumX = x.sum()
        val sumY = y.sum()
        val sumXY = x.zip(y).sumOf { it.first * it.second }
        val sumX2 = x.sumOf { it * it }

        val denom = (n * sumX2 - sumX * sumX)
        if (abs(denom) < 1e-12) return Result(0.0, 0.0, 0.0, emptyList(), x, y)
        
        val slope = (n * sumXY - sumX * sumY) / denom
        val intercept = (sumY - slope * sumX) / n
        val fittedY = x.map { slope * it + intercept }

        val yMean = y.average()
        val ssTot = y.sumOf { (it - yMean).pow(2) }
        val ssRes = y.zip(fittedY).sumOf { (it.first - it.second).pow(2) }
        val r2 = if (ssTot != 0.0) 1.0 - (ssRes / ssTot) else 1.0

        return Result(slope, intercept, r2, fittedY, x, y)
    }

    fun calculateLod(blankMeanResponse: Double, allStds: List<Double>, regression: Result): Double {
        val sigmaMax = allStds.maxOrNull() ?: 0.0
        val threshold = blankMeanResponse + 3.0 * sigmaMax
        if (abs(regression.slope) < 1e-12) return Double.NaN
        return (threshold - regression.intercept) / regression.slope
    }
}
