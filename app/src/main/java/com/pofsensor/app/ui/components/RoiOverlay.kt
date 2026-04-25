package com.pofsensor.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import com.pofsensor.app.ui.theme.RoiHandle
import com.pofsensor.app.ui.theme.RoiOverlayFill
import com.pofsensor.app.ui.theme.RoiOverlayStroke
import kotlin.math.max
import kotlin.math.min

/**
 * Which region of the ROI rectangle was grabbed on touch-down.
 * Dragging BODY translates the whole rectangle; dragging a corner resizes.
 */
internal enum class DragHandle { NONE, BODY, TL, TR, BL, BR }

/**
 * Draggable / resizable rectangular ROI overlay rendered on top of a Composable
 * (typically the frozen reference frame).
 *
 * Coordinates used by this composable are in VIEW/pixel space (the dp-scaled
 * px of the canvas it draws into). The caller is responsible for mapping
 * these to sensor pixels using RoiCoordinateMapper before persistence.
 *
 * Contract:
 *   - rect:        current ROI in VIEW pixel coordinates
 *   - canvasSize:  the size of the parent view in pixels (used for clamping)
 *   - onRectChange: called with updated Rect whenever the user drags
 *
 * Design notes:
 *   - Corner handles have a generous hit radius (~24 dp → ~72 px on hi-dpi)
 *     so they remain usable on a Samsung A16 with a fiber holder in the way.
 *   - Minimum ROI size is enforced so the user can't collapse it to zero.
 */
@Composable
fun RoiOverlay(
    rect: Rect,
    canvasSize: Size,
    onRectChange: (Rect) -> Unit,
    modifier: Modifier = Modifier,
    handleTouchRadiusPx: Float = 64f,
    minSidePx: Float = 60f
) {
    // Track which handle (if any) is currently being dragged across gesture events.
    var activeHandle by remember { mutableStateOf(DragHandle.NONE) }

    // pointerInput's lambda only re-runs when its keys change, so we keep
    // *live* references to the latest rect / size / callback via
    // rememberUpdatedState. Without this, the gesture handler would read
    // stale values captured at modifier creation time.
    val currentRect = rememberUpdatedState(rect)
    val currentCanvas = rememberUpdatedState(canvasSize)
    val currentOnChange = rememberUpdatedState(onRectChange)

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(minSidePx, handleTouchRadiusPx) {
                detectDragGestures(
                    onDragStart = { pos ->
                        activeHandle = hitTest(currentRect.value, pos, handleTouchRadiusPx)
                    },
                    onDragEnd = { activeHandle = DragHandle.NONE },
                    onDragCancel = { activeHandle = DragHandle.NONE },
                    onDrag = { change, drag ->
                        if (activeHandle == DragHandle.NONE) return@detectDragGestures
                        change.consume()
                        val updated = applyDrag(
                            source = currentRect.value,
                            handle = activeHandle,
                            delta = drag,
                            bounds = currentCanvas.value,
                            minSide = minSidePx
                        )
                        currentOnChange.value(updated)
                    }
                )
            }
    ) {
        // Dim the area outside the ROI for visual focus (optional — light tint)
        drawScrim(canvasSize, rect, Color(0x66000000))

        // ROI fill + stroke
        drawRect(
            color = RoiOverlayFill,
            topLeft = Offset(rect.left, rect.top),
            size = Size(rect.width, rect.height)
        )
        drawRect(
            color = RoiOverlayStroke,
            topLeft = Offset(rect.left, rect.top),
            size = Size(rect.width, rect.height),
            style = Stroke(width = 4f)
        )

        // Center crosshair (helps align the fiber light spot visually)
        val cx = rect.left + rect.width / 2f
        val cy = rect.top + rect.height / 2f
        val crossLen = 14f
        drawLine(
            color = RoiOverlayStroke,
            start = Offset(cx - crossLen, cy),
            end = Offset(cx + crossLen, cy),
            strokeWidth = 2f
        )
        drawLine(
            color = RoiOverlayStroke,
            start = Offset(cx, cy - crossLen),
            end = Offset(cx, cy + crossLen),
            strokeWidth = 2f
        )

        // Corner handles
        drawHandle(Offset(rect.left, rect.top))
        drawHandle(Offset(rect.right, rect.top))
        drawHandle(Offset(rect.left, rect.bottom))
        drawHandle(Offset(rect.right, rect.bottom))
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawScrim(
    canvas: Size, rect: Rect, color: Color
) {
    // Top strip
    drawRect(color, topLeft = Offset(0f, 0f), size = Size(canvas.width, rect.top))
    // Bottom strip
    drawRect(
        color,
        topLeft = Offset(0f, rect.bottom),
        size = Size(canvas.width, canvas.height - rect.bottom)
    )
    // Left strip (between top & bottom)
    drawRect(
        color,
        topLeft = Offset(0f, rect.top),
        size = Size(rect.left, rect.height)
    )
    // Right strip
    drawRect(
        color,
        topLeft = Offset(rect.right, rect.top),
        size = Size(canvas.width - rect.right, rect.height)
    )
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawHandle(center: Offset) {
    val r = 12f
    drawCircle(color = RoiHandle, radius = r, center = center)
    drawCircle(color = RoiOverlayStroke, radius = r, center = center, style = Stroke(width = 2f))
}

/** Determine which handle (if any) was hit at `pos`. */
internal fun hitTest(r: Rect, pos: Offset, radius: Float): DragHandle {
    val tl = Offset(r.left, r.top)
    val tr = Offset(r.right, r.top)
    val bl = Offset(r.left, r.bottom)
    val br = Offset(r.right, r.bottom)
    if ((pos - tl).getDistance() <= radius) return DragHandle.TL
    if ((pos - tr).getDistance() <= radius) return DragHandle.TR
    if ((pos - bl).getDistance() <= radius) return DragHandle.BL
    if ((pos - br).getDistance() <= radius) return DragHandle.BR
    return if (r.contains(pos)) DragHandle.BODY else DragHandle.NONE
}

/**
 * Apply a pointer delta to `source` according to which handle is active,
 * clamping the result to `bounds` and enforcing a minimum side length.
 */
internal fun applyDrag(
    source: Rect,
    handle: DragHandle,
    delta: Offset,
    bounds: Size,
    minSide: Float
): Rect = when (handle) {
    DragHandle.BODY -> {
        val dx = delta.x.coerceIn(-source.left, bounds.width - source.right)
        val dy = delta.y.coerceIn(-source.top, bounds.height - source.bottom)
        source.translate(dx, dy)
    }
    DragHandle.TL -> {
        val newLeft = clamp(source.left + delta.x, 0f, source.right - minSide)
        val newTop = clamp(source.top + delta.y, 0f, source.bottom - minSide)
        Rect(newLeft, newTop, source.right, source.bottom)
    }
    DragHandle.TR -> {
        val newRight = clamp(source.right + delta.x, source.left + minSide, bounds.width)
        val newTop = clamp(source.top + delta.y, 0f, source.bottom - minSide)
        Rect(source.left, newTop, newRight, source.bottom)
    }
    DragHandle.BL -> {
        val newLeft = clamp(source.left + delta.x, 0f, source.right - minSide)
        val newBottom = clamp(source.bottom + delta.y, source.top + minSide, bounds.height)
        Rect(newLeft, source.top, source.right, newBottom)
    }
    DragHandle.BR -> {
        val newRight = clamp(source.right + delta.x, source.left + minSide, bounds.width)
        val newBottom = clamp(source.bottom + delta.y, source.top + minSide, bounds.height)
        Rect(source.left, source.top, newRight, newBottom)
    }
    DragHandle.NONE -> source
}

private fun clamp(v: Float, lo: Float, hi: Float): Float = max(lo, min(hi, v))
