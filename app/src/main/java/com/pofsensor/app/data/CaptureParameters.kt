package com.pofsensor.app.data

import kotlinx.serialization.Serializable

/**
 * Session mode — Calibration vs Detection (v2.1 §3.4 / §5.1).
 *
 * CAL produces the regression line used by mustafa.m style analysis.
 * DET uses the stored calibration to classify unknown samples.
 */
enum class SessionMode(val code: String) {
    CAL("CAL"),
    DET("DET");

    companion object {
        fun fromCode(code: String): SessionMode =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: CAL
    }
}

/**
 * Default color channel chosen on the capture form.
 *
 * Per our design decision (and matching calib_app.m / mustafa.m), JPEGs
 * are stored with ALL channels intact. This value is only a HINT recorded
 * into session_config.json so the analysis screen can pre-select a sensible
 * default — the researcher can still re-analyze the same session with a
 * different channel later (same pattern as the `_r`, `_g`, `_b` suffixed
 * .mat files in the MATLAB workflow).
 */
enum class ColorChannel(val code: String) {
    R("R"), G("G"), B("B");

    companion object {
        fun fromCode(code: String): ColorChannel =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: G
    }
}

/**
 * Form-level capture parameters — everything MakePhotoScreen collects from
 * the researcher before handing off to BurstCaptureService.
 *
 * Scientific defaults match calib_app.m (`photos_per_min = 18` → 3 photos
 * every 10 s): interval=10s, framesPerBurst=3.
 */
@Serializable
data class CaptureParameters(
    val mode: SessionMode,
    val userLabel: String,
    val durationMinutes: Int,
    val intervalSeconds: Int,
    val framesPerBurst: Int,
    val iso: Int,
    val exposureUs: Long,
    val darkBoxUsed: Boolean,
    val notes: String,
    val defaultChannel: ColorChannel
) {
    /** Total number of photos the service will attempt to capture. */
    val plannedTotalImages: Int
        get() {
            if (intervalSeconds <= 0 || framesPerBurst <= 0 || durationMinutes <= 0) return 0
            val bursts = (durationMinutes * 60) / intervalSeconds
            return bursts * framesPerBurst
        }

    companion object {
        fun defaults(): CaptureParameters = CaptureParameters(
            mode = SessionMode.CAL,
            userLabel = "",
            durationMinutes = 5,
            intervalSeconds = 10,
            framesPerBurst = 3,
            iso = 800,
            exposureUs = 20_000L, // 20 ms
            darkBoxUsed = true,
            notes = "",
            defaultChannel = ColorChannel.G
        )
    }
}
