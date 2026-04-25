package com.pofsensor.app.data

import kotlinx.serialization.Serializable

/**
 * Exactly matches the on-disk `session_config.json` schema from v2.1 §4.6,
 * extended with `default_channel` per the user brief.
 *
 * Written once, at the start of every session, into:
 *   Documents/POFSensorApp/[Mode]_[UserLabel]_[Timestamp]/session_config.json
 *
 * After the session ends, `total_images` is updated to the final count.
 *
 * Keys use snake_case because the MATLAB analysis scripts (calib_app.m and
 * mustafa.m) prefer that convention and future Python/R re-analysis likely
 * will too.
 */
@Serializable
data class SessionConfig(
    val mode: String,
    val user_label: String,
    val timestamp: String,            // ISO 8601 UTC
    val folder_name: String,
    val iso: Int,
    val exposure_us: Long,
    val interval_sec: Int,
    val frames_per_burst: Int,
    val duration_min: Int,
    val dark_box: Boolean,
    val notes: String,
    val roi: RoiRect,
    val default_channel: String,      // "R" | "G" | "B"
    val total_images: Int,
    val schema_version: Int = 1
)
