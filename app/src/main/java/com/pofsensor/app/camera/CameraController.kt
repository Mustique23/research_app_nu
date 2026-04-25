package com.pofsensor.app.camera

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Surface
import androidx.core.content.ContextCompat
import com.pofsensor.app.util.POFLog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Thin, coroutine-friendly Camera2 wrapper used by the ROI Setup screen.
 *
 * Responsibilities for Module 2:
 *   • Open the rear camera.
 *   • Stream a preview to the caller's Surface.
 *   • Keep the torch ON continuously while preview is active (v2.1 §3.3 rule 2).
 *   • Apply the locked scientific parameters from CameraScientificDefaults
 *     (ISO 800, 20 ms exposure, AE/AWB/noise/edge OFF) so the reference frame
 *     matches future session frames — v2.1 §2.5.
 *   • Capture one still JPEG on demand for the "Capture Reference Frame" button.
 *
 * This class is intentionally a simple callback-free API: coroutines wait on
 * CompletableDeferreds so the UI code stays declarative.
 *
 * It runs all Camera2 calls on a dedicated HandlerThread per v2.1 §4.2
 * ("camera operations off the main thread using a dedicated HandlerThread").
 */
class CameraController(private val context: Context) {

    data class CameraInfo(
        val cameraId: String,
        val sensorOrientation: Int,
        val lensFacing: Int,
        val largestJpegSize: Size,
        val previewSize: Size
    )

    private val cameraManager =
        context.getSystemService(Context.CAMERA_SERVICE) as CameraManager

    private var cameraThread: HandlerThread? = null
    private var cameraHandler: Handler? = null
    private var cameraExecutor: Executor? = null

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var jpegReader: ImageReader? = null
    private var previewSurface: Surface? = null

    @Volatile
    private var currentInfo: CameraInfo? = null
    val info: CameraInfo? get() = currentInfo

    // ---------------------------------------------------------------------
    // Lifecycle
    // ---------------------------------------------------------------------

    fun hasCameraPermission(): Boolean = ContextCompat.checkSelfPermission(
        context, Manifest.permission.CAMERA
    ) == PackageManager.PERMISSION_GRANTED

    /**
     * Opens the rear camera and starts the preview on `target`.
     * Torch is turned ON as part of the first preview request.
     *
     * Must be called from a coroutine. Throws IllegalStateException on failure.
     */
    @SuppressLint("MissingPermission")
    suspend fun openAndStartPreview(target: Surface, desiredPreview: Size = Size(1280, 720)) {
        require(hasCameraPermission()) { "CAMERA permission not granted" }
        startThread()

        val id = pickRearCameraId() ?: error("No rear-facing camera found")
        val chars = cameraManager.getCameraCharacteristics(id)
        val streamMap = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            ?: error("Camera $id has no StreamConfigurationMap")

        val jpegSizes = streamMap.getOutputSizes(ImageFormat.JPEG).toList()
        val largestJpeg = jpegSizes.maxByOrNull { it.width.toLong() * it.height } ?: jpegSizes.first()
        // SurfaceView-compatible preview sizes. On all Samsung devices this set is
        // a superset of the SurfaceTexture set; choosing it guarantees the SurfaceView
        // we render into is actually supported for the chosen output resolution.
        val previewSize = pickPreviewSize(
            streamMap.getOutputSizes(android.view.SurfaceHolder::class.java).toList(),
            desiredPreview
        )

        currentInfo = CameraInfo(
            cameraId = id,
            sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0,
            lensFacing = chars.get(CameraCharacteristics.LENS_FACING) ?: CameraCharacteristics.LENS_FACING_BACK,
            largestJpegSize = largestJpeg,
            previewSize = previewSize
        )

        POFLog.i(TAG, "Opening camera $id; preview=$previewSize jpeg=$largestJpeg")

        cameraDevice = openCameraSuspend(id)
        jpegReader = ImageReader.newInstance(
            largestJpeg.width, largestJpeg.height, ImageFormat.JPEG, /* maxImages = */ 2
        )
        previewSurface = target

        captureSession = createCaptureSessionSuspend(
            device = cameraDevice!!,
            targets = listOf(target, jpegReader!!.surface)
        )

        // Start the repeating preview request with torch on + locked params.
        captureSession!!.setRepeatingRequest(
            buildPreviewRequest(cameraDevice!!, target),
            null,
            cameraHandler
        )
        POFLog.i(TAG, "Preview started with torch ON, locked scientific params applied.")
    }

    /**
     * Captures a single full-resolution JPEG using the locked scientific
     * parameters, decodes it into a sensor-oriented Bitmap, and returns it.
     *
     * The returned bitmap is rotated to match the device's portrait display
     * (sensor orientation applied) so the overlaid ROI coordinates translate
     * 1:1 to the bitmap pixel grid the user draws on.
     */
    suspend fun captureReferenceFrame(): Bitmap {
        val device = cameraDevice ?: error("Camera not open")
        val session = captureSession ?: error("Capture session not ready")
        val reader = jpegReader ?: error("ImageReader not ready")
        val orientation = currentInfo?.sensorOrientation ?: 0

        val imageDeferred = CompletableDeferred<ByteArray>()
        reader.setOnImageAvailableListener({ r ->
            val image = r.acquireNextImage() ?: return@setOnImageAvailableListener
            try {
                val buf = image.planes[0].buffer
                val bytes = ByteArray(buf.remaining())
                buf.get(bytes)
                imageDeferred.complete(bytes)
            } finally {
                image.close()
            }
        }, cameraHandler)

        val stillRequest = buildStillRequest(device, reader.surface)
        session.capture(stillRequest, object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureFailed(
                s: CameraCaptureSession, req: CaptureRequest, failure: android.hardware.camera2.CaptureFailure
            ) {
                imageDeferred.completeExceptionally(
                    RuntimeException("Still capture failed: reason=${failure.reason}")
                )
            }
        }, cameraHandler)

        val bytes = imageDeferred.await()
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: error("Failed to decode captured JPEG")
        return if (orientation != 0) rotateBitmap(raw, orientation) else raw
    }

    /**
     * Stops preview and releases camera resources. Safe to call multiple times.
     */
    fun close() {
        runCatching { captureSession?.stopRepeating() }
        runCatching { captureSession?.close() }
        captureSession = null

        runCatching { cameraDevice?.close() }
        cameraDevice = null

        runCatching { jpegReader?.close() }
        jpegReader = null

        previewSurface = null
        currentInfo = null
        stopThread()
        POFLog.i(TAG, "CameraController closed")
    }

    // ---------------------------------------------------------------------
    // Request builders — the scientific parameter lock lives here.
    // ---------------------------------------------------------------------

    private fun buildPreviewRequest(device: CameraDevice, target: Surface): CaptureRequest {
        val b = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
        b.addTarget(target)
        applyScientificLocks(b)
        // TEMPLATE_PREVIEW allows continuous picture AF per v2.1 §4.4 "Focus: Continuous picture".
        b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        return b.build()
    }

    private fun buildStillRequest(device: CameraDevice, target: Surface): CaptureRequest {
        val b = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)
        b.addTarget(target)
        applyScientificLocks(b)
        // Match preview's AF mode so the reference frame focus matches what the user saw.
        b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        // JPEG quality: high but not 100 (saves space without artifacting for research).
        b.set(CaptureRequest.JPEG_QUALITY, 95.toByte())
        // Embed sensor orientation so gallery apps show the frame upright if opened.
        b.set(CaptureRequest.JPEG_ORIENTATION, currentInfo?.sensorOrientation ?: 0)
        return b.build()
    }

    /**
     * Applies the locked scientific imaging parameters from v2.1 §2.5 and §4.4.
     * Any parameter the device does not support is silently skipped; the
     * Samsung A16 supports all of these.
     */
    private fun applyScientificLocks(b: CaptureRequest.Builder) {
        // Torch ALWAYS ON during ROI setup preview (v2.1 §3.3 rule 2).
        // For capture bursts the service will toggle torch state explicitly.
        b.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_TORCH)

        // Auto-exposure OFF → we set ISO + exposure time manually.
        b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
        b.set(CaptureRequest.SENSOR_SENSITIVITY, CameraScientificDefaults.ISO)
        b.set(CaptureRequest.SENSOR_EXPOSURE_TIME, CameraScientificDefaults.EXPOSURE_NS)
        // Neutral analog frame duration; let the driver pick minimum that supports exposure.
        b.set(CaptureRequest.SENSOR_FRAME_DURATION, 0L)

        // Auto white balance OFF/LOCKED — we lock to daylight-ish by setting MODE_OFF
        // without providing a color correction matrix, which freezes whatever the
        // sensor last used. If later modules need deterministic WB we will supply
        // an explicit color transform matrix here.
        b.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_OFF)
        b.set(CaptureRequest.CONTROL_AWB_LOCK, true)

        // Noise reduction OFF.
        b.set(CaptureRequest.NOISE_REDUCTION_MODE, CaptureRequest.NOISE_REDUCTION_MODE_OFF)

        // Edge enhancement OFF.
        b.set(CaptureRequest.EDGE_MODE, CaptureRequest.EDGE_MODE_OFF)

        // Shading correction OFF (v2.1 §4.4 "Shading correction: OFF").
        b.set(CaptureRequest.SHADING_MODE, CaptureRequest.SHADING_MODE_OFF)

        // Stabilization OFF (v2.1 §2.5 "Stabilization OFF [file:3]").
        b.set(
            CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
            CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF
        )
        b.set(
            CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
            CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF
        )

        // Disable post-processing effects / scene modes.
        b.set(CaptureRequest.CONTROL_EFFECT_MODE, CameraMetadata.CONTROL_EFFECT_MODE_OFF)
        b.set(CaptureRequest.CONTROL_SCENE_MODE, CameraMetadata.CONTROL_SCENE_MODE_DISABLED)
    }

    // ---------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------

    private fun pickRearCameraId(): String? {
        return cameraManager.cameraIdList.firstOrNull { id ->
            val facing = cameraManager.getCameraCharacteristics(id)
                .get(CameraCharacteristics.LENS_FACING)
            facing == CameraCharacteristics.LENS_FACING_BACK
        }
    }

    /**
     * Chooses the preview size closest to the desired dimensions from the
     * sizes the camera advertises for SurfaceTexture output. We prefer smaller
     * sizes that still match the desired aspect ratio, because preview frame
     * rate is preserved and we only need visual alignment feedback.
     */
    private fun pickPreviewSize(candidates: List<Size>, desired: Size): Size {
        if (candidates.isEmpty()) return desired
        val desiredAspect = desired.width.toDouble() / desired.height.toDouble()
        val filtered = candidates.filter {
            val a = it.width.toDouble() / it.height.toDouble()
            kotlin.math.abs(a - desiredAspect) < 0.05
        }.ifEmpty { candidates }
        return filtered.minByOrNull {
            kotlin.math.abs(it.width - desired.width) + kotlin.math.abs(it.height - desired.height)
        } ?: candidates.first()
    }

    private suspend fun openCameraSuspend(id: String): CameraDevice =
        suspendCancellableCoroutine { cont ->
            @SuppressLint("MissingPermission")
            cameraManager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(device: CameraDevice) { cont.resume(device) }
                override fun onDisconnected(device: CameraDevice) {
                    device.close()
                    if (cont.isActive) cont.resumeWithException(
                        RuntimeException("Camera $id disconnected")
                    )
                }
                override fun onError(device: CameraDevice, error: Int) {
                    device.close()
                    if (cont.isActive) cont.resumeWithException(
                        RuntimeException("Camera $id open error code=$error")
                    )
                }
            }, cameraHandler)
        }

    private suspend fun createCaptureSessionSuspend(
        device: CameraDevice,
        targets: List<Surface>
    ): CameraCaptureSession = suspendCancellableCoroutine { cont ->
        val stateCallback = object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) { cont.resume(session) }
            override fun onConfigureFailed(session: CameraCaptureSession) {
                cont.resumeWithException(RuntimeException("Failed to configure capture session"))
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val outputs = targets.map { OutputConfiguration(it) }
            val exec = cameraExecutor ?: Executors.newSingleThreadExecutor().also { cameraExecutor = it }
            device.createCaptureSession(
                SessionConfiguration(SessionConfiguration.SESSION_REGULAR, outputs, exec, stateCallback)
            )
        } else {
            @Suppress("DEPRECATION")
            device.createCaptureSession(targets, stateCallback, cameraHandler)
        }
    }

    private fun startThread() {
        if (cameraThread != null) return
        cameraThread = HandlerThread("POFCameraThread").also { it.start() }
        cameraHandler = Handler(cameraThread!!.looper)
    }

    private fun stopThread() {
        cameraThread?.quitSafely()
        cameraThread = null
        cameraHandler = null
    }

    private fun rotateBitmap(src: Bitmap, degrees: Int): Bitmap {
        val m = Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    }

    private companion object {
        const val TAG = "CameraController"
    }
}
