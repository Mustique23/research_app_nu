package com.pofsensor.app.data

import kotlinx.serialization.Serializable

/**
 * Rectangular region-of-interest in image (sensor) pixel coordinates.
 *
 * Matches the v2.1 §6.1 data class exactly. All four values are integer pixel
 * positions on the original captured frame — NOT the preview-view coordinates.
 * See RoiCoordinateMapper for the preview↔sensor transform.
 *
 * In Module 3+ this struct is copied verbatim into each session's
 * session_config.json under the "roi" key, and is used by ImageFrameAnalyzer
 * (Module 5, per calib_app.m logic) to crop each JPEG before channel extraction.
 *
 * Invariants:
 *   - x >= 0, y >= 0
 *   - width > 0, height > 0
 *   - (x + width)  <= source frame width
 *   - (y + height) <= source frame height
 */
@Serializable
data class RoiRect(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int
) {
    val right: Int get() = x + width
    val bottom: Int get() = y + height

    fun isValid(frameWidth: Int, frameHeight: Int): Boolean =
        x >= 0 && y >= 0 &&
            width > 0 && height > 0 &&
            right <= frameWidth && bottom <= frameHeight
}
