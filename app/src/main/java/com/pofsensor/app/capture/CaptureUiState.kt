package com.pofsensor.app.capture

/**
 * Live state streamed from [BurstCaptureService] to the UI via StateFlow
 * (v2.1 §3.4 / user brief).
 *
 * `currentBurst` and `currentFrameInBurst` are both 1-based while capture is
 * actively running; they reset to 0 between runs.
 *
 * `elapsedMillis` is driven by a 1 Hz coroutine tick — precise enough for the
 * countdown display but never relied upon for scheduling (scheduling uses
 * monotonic deadlines, not this field).
 */
data class CaptureUiState(
    val isRunning: Boolean = false,
    val statusText: String = "Idle",
    val currentBurst: Int = 0,
    val currentFrameInBurst: Int = 0,
    val totalImagesSaved: Int = 0,
    val elapsedMillis: Long = 0L,
    val targetFolderName: String = "",
    val errorMessage: String? = null
)
