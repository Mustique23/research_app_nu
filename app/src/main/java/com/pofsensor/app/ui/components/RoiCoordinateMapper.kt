package com.pofsensor.app.ui.components

import androidx.compose.ui.geometry.Rect
import com.pofsensor.app.data.RoiRect
import kotlin.math.roundToInt

/**
 * Maps between the VIEW-space Rect the user draws with RoiOverlay and the
 * SENSOR-space RoiRect persisted to disk.
 *
 * The frozen reference frame is displayed in a ContentScale.Fit box that
 * preserves aspect ratio — so the bitmap may be centered with letterbox
 * padding in either axis. This mapper reverses that fit transform.
 */
object RoiCoordinateMapper {

    data class FitResult(
        val scale: Float,
        val offsetX: Float,
        val offsetY: Float,
        val drawnWidth: Float,
        val drawnHeight: Float
    )

    /**
     * Compute how a bitmap of [bitmapWidth x bitmapHeight] is placed inside a
     * container of [containerWidth x containerHeight] using ContentScale.Fit.
     */
    fun computeFit(
        bitmapWidth: Int, bitmapHeight: Int,
        containerWidth: Float, containerHeight: Float
    ): FitResult {
        if (bitmapWidth <= 0 || bitmapHeight <= 0 ||
            containerWidth <= 0f || containerHeight <= 0f
        ) return FitResult(1f, 0f, 0f, containerWidth, containerHeight)

        val scale = minOf(
            containerWidth / bitmapWidth,
            containerHeight / bitmapHeight
        )
        val drawnW = bitmapWidth * scale
        val drawnH = bitmapHeight * scale
        val offX = (containerWidth - drawnW) / 2f
        val offY = (containerHeight - drawnH) / 2f
        return FitResult(scale, offX, offY, drawnW, drawnH)
    }

    /**
     * Convert a VIEW-space Rect (coordinates inside the ROI canvas, same
     * container as the bitmap) into a sensor-pixel RoiRect.
     *
     * Out-of-bitmap drag (if the user dragged into letterbox) is clamped
     * to the bitmap bounds before returning.
     */
    fun viewRectToSensor(
        view: Rect,
        bitmapWidth: Int,
        bitmapHeight: Int,
        fit: FitResult
    ): RoiRect {
        val xInBitmap = ((view.left - fit.offsetX) / fit.scale).coerceIn(0f, bitmapWidth.toFloat())
        val yInBitmap = ((view.top - fit.offsetY) / fit.scale).coerceIn(0f, bitmapHeight.toFloat())
        val rightInBitmap =
            ((view.right - fit.offsetX) / fit.scale).coerceIn(0f, bitmapWidth.toFloat())
        val bottomInBitmap =
            ((view.bottom - fit.offsetY) / fit.scale).coerceIn(0f, bitmapHeight.toFloat())

        val x = xInBitmap.roundToInt()
        val y = yInBitmap.roundToInt()
        val w = (rightInBitmap - xInBitmap).roundToInt().coerceAtLeast(1)
        val h = (bottomInBitmap - yInBitmap).roundToInt().coerceAtLeast(1)
        return RoiRect(
            x = x.coerceIn(0, bitmapWidth - 1),
            y = y.coerceIn(0, bitmapHeight - 1),
            width = w.coerceAtMost(bitmapWidth - x),
            height = h.coerceAtMost(bitmapHeight - y)
        )
    }

    /**
     * Convert a sensor RoiRect back into VIEW space. Used when restoring
     * a previously-saved ROI into the overlay on screen open.
     */
    fun sensorRectToView(
        sensor: RoiRect,
        fit: FitResult
    ): Rect {
        val l = fit.offsetX + sensor.x * fit.scale
        val t = fit.offsetY + sensor.y * fit.scale
        val r = l + sensor.width * fit.scale
        val b = t + sensor.height * fit.scale
        return Rect(l, t, r, b)
    }
}
