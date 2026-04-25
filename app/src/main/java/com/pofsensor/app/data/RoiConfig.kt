package com.pofsensor.app.data

import kotlinx.serialization.Serializable

/**
 * On-disk ROI baseline descriptor. Written to
 * Documents/POFSensorApp/config/roi_config.json alongside the reference frame
 * (reference_frame.jpg).
 *
 * This file is the single source of truth the researcher can inspect/edit
 * manually. The in-app SharedPreferences / DataStore copy is a cache mirror
 * of this JSON. On future session starts, BurstCaptureService will read this
 * object and embed `roi` into every new session_config.json (v2.1 §4.6).
 */
@Serializable
data class RoiConfig(
    /** Pixel ROI on the original sensor frame. */
    val roi: RoiRect,

    /** Filename (not path) of the captured reference frame next to this JSON. */
    val referenceFrameFileName: String,

    /** Captured frame dimensions in pixels; used for validation / rescaling. */
    val frameWidth: Int,
    val frameHeight: Int,

    /** ISO 8601 timestamp, UTC, of the baseline capture. */
    val capturedAt: String,

    /** Camera characteristics snapshot. Useful for debugging cross-device issues. */
    val cameraId: String,
    val sensorOrientationDegrees: Int,
    val lensFacing: String,

    /** Scientific parameters actually applied to the reference frame. */
    val iso: Int,
    val exposureUs: Long,

    /** Schema version for forward compatibility. Bump on breaking changes. */
    val schemaVersion: Int = 1
)
