package com.pofsensor.app.ui.screens

import android.app.Application
import android.graphics.Bitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pofsensor.app.camera.CameraController
import com.pofsensor.app.camera.CameraScientificDefaults
import com.pofsensor.app.data.RoiConfig
import com.pofsensor.app.data.RoiRect
import com.pofsensor.app.storage.RoiRepository
import com.pofsensor.app.util.POFLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Drives the ROI Setup screen state machine. Strictly uses StateFlow per
 * v2.1 §2.1 "Service ↔ UI updates: StateFlow/MutableStateFlow".
 *
 * State machine:
 *   IDLE -> LIVE_PREVIEW (on openCamera)
 *   LIVE_PREVIEW -> CAPTURING -> FROZEN (on captureReferenceFrame)
 *   FROZEN -> LIVE_PREVIEW (on retake)
 *   FROZEN -> SAVING -> SAVED (on saveBaseline)
 */
class RoiSetupViewModel(app: Application) : AndroidViewModel(app) {

    enum class Phase { IDLE, LIVE_PREVIEW, CAPTURING, FROZEN, SAVING, SAVED }

    data class UiState(
        val phase: Phase = Phase.IDLE,
        val cameraOpen: Boolean = false,
        val frozenFrame: Bitmap? = null,
        val frameWidth: Int = 0,
        val frameHeight: Int = 0,
        val statusMessage: String = "",
        val errorMessage: String? = null,
        val savedRoi: RoiRect? = null
    )

    private val repo = RoiRepository(app)
    val controller = CameraController(app)

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    // ------------------------------------------------------------------
    // Actions
    // ------------------------------------------------------------------

    fun onSurfaceReady(surface: android.view.Surface) {
        if (!controller.hasCameraPermission()) {
            _state.update { it.copy(errorMessage = "Camera permission required") }
            return
        }
        viewModelScope.launch {
            try {
                controller.openAndStartPreview(surface)
                _state.update {
                    it.copy(
                        phase = Phase.LIVE_PREVIEW,
                        cameraOpen = true,
                        statusMessage = "Preview live — torch ON. Align the fiber.",
                        errorMessage = null
                    )
                }
            } catch (t: Throwable) {
                POFLog.e(TAG, "Failed to start preview", t)
                _state.update {
                    it.copy(
                        phase = Phase.IDLE,
                        cameraOpen = false,
                        errorMessage = "Camera open failed: ${t.message}"
                    )
                }
            }
        }
    }

    fun onSurfaceDestroyed() {
        controller.close()
        _state.update { it.copy(cameraOpen = false) }
    }

    fun captureReferenceFrame() {
        if (_state.value.phase != Phase.LIVE_PREVIEW) return
        _state.update { it.copy(phase = Phase.CAPTURING, statusMessage = "Capturing reference frame...") }
        viewModelScope.launch {
            try {
                val bitmap = controller.captureReferenceFrame()
                _state.update {
                    it.copy(
                        phase = Phase.FROZEN,
                        frozenFrame = bitmap,
                        frameWidth = bitmap.width,
                        frameHeight = bitmap.height,
                        statusMessage = "Adjust the ROI rectangle over the fiber light spot."
                    )
                }
            } catch (t: Throwable) {
                POFLog.e(TAG, "captureReferenceFrame failed", t)
                _state.update {
                    it.copy(
                        phase = Phase.LIVE_PREVIEW,
                        errorMessage = "Capture failed: ${t.message}"
                    )
                }
            }
        }
    }

    fun retake() {
        val prev = _state.value.frozenFrame
        _state.update {
            it.copy(
                phase = Phase.LIVE_PREVIEW,
                frozenFrame = null,
                frameWidth = 0,
                frameHeight = 0,
                statusMessage = "Preview live — torch ON. Align the fiber."
            )
        }
        prev?.recycle()
    }

    /**
     * Persist the finalized ROI to Documents/POFSensorApp/config/.
     * The caller passes a sensor-pixel [RoiRect] already mapped by
     * [com.pofsensor.app.ui.components.RoiCoordinateMapper].
     */
    fun saveBaseline(roi: RoiRect, onDone: () -> Unit) {
        val s = _state.value
        val frame = s.frozenFrame ?: return
        if (!roi.isValid(s.frameWidth, s.frameHeight)) {
            _state.update { it.copy(errorMessage = "ROI is outside the frame; adjust and try again.") }
            return
        }
        _state.update { it.copy(phase = Phase.SAVING, statusMessage = "Saving baseline...") }

        viewModelScope.launch {
            try {
                val info = controller.info
                val cfg = RoiConfig(
                    roi = roi,
                    referenceFrameFileName = com.pofsensor.app.storage.StorageLocations.REFERENCE_FRAME_FILENAME,
                    frameWidth = s.frameWidth,
                    frameHeight = s.frameHeight,
                    capturedAt = "", // overwritten by repo
                    cameraId = info?.cameraId ?: "unknown",
                    sensorOrientationDegrees = info?.sensorOrientation ?: 0,
                    lensFacing = when (info?.lensFacing) {
                        android.hardware.camera2.CameraCharacteristics.LENS_FACING_FRONT -> "FRONT"
                        android.hardware.camera2.CameraCharacteristics.LENS_FACING_BACK -> "BACK"
                        android.hardware.camera2.CameraCharacteristics.LENS_FACING_EXTERNAL -> "EXTERNAL"
                        else -> "UNKNOWN"
                    },
                    iso = CameraScientificDefaults.ISO,
                    exposureUs = CameraScientificDefaults.EXPOSURE_NS / 1000L
                )
                val saved = repo.saveBaseline(frame, cfg)
                _state.update {
                    it.copy(
                        phase = Phase.SAVED,
                        savedRoi = saved.roi,
                        statusMessage = "Saved to Documents/POFSensorApp/config/"
                    )
                }
                onDone()
            } catch (t: Throwable) {
                POFLog.e(TAG, "saveBaseline failed", t)
                _state.update {
                    it.copy(
                        phase = Phase.FROZEN,
                        errorMessage = "Save failed: ${t.message}"
                    )
                }
            }
        }
    }

    fun consumeError() { _state.update { it.copy(errorMessage = null) } }

    override fun onCleared() {
        super.onCleared()
        controller.close()
        _state.value.frozenFrame?.recycle()
    }

    private companion object { const val TAG = "RoiSetupVM" }
}
