package com.pofsensor.app.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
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
import com.pofsensor.app.util.POFLog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * A headless Camera2 session used exclusively by [com.pofsensor.app.capture.BurstCaptureService].
 *
 * Differences from [CameraController] (which drives the ROI preview):
 *   • No preview Surface. Only the JPEG ImageReader is wired.
 *   • Torch is explicitly controlled (ON before burst + 350 ms warm-up,
 *     OFF between bursts) per v2.1 §4.3 / §4.4.
 *   • Exposes a blocking-ish coroutine `captureBurst(n)` that returns a list
 *     of raw JPEG byte arrays in order.
 *   • Applies the exact same CameraScientificDefaults locks as the ROI
 *     controller so reference-frame settings are preserved across modules
 *     (per user requirement to lock ISO 800 / 20 ms everywhere).
 *
 * Thread model: all Camera2 APIs are called on an internal HandlerThread
 * ("POFBurstCameraThread") per v2.1 §4.2. Coroutine suspensions bridge back
 * to the caller's context.
 */
class CameraBurstSession(
    private val context: Context,
    /** If non-null, overrides CameraScientificDefaults.ISO. */
    private val isoOverride: Int? = null,
    /** If non-null (µs), overrides CameraScientificDefaults exposure. */
    private val exposureUsOverride: Long? = null
) {
    private val cameraManager =
        context.getSystemService(Context.CAMERA_SERVICE) as CameraManager

    private var cameraThread: HandlerThread? = null
    private var cameraHandler: Handler? = null

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var jpegReader: ImageReader? = null

    @Volatile
    private var cameraId: String = ""
    @Volatile
    private var sensorOrientation: Int = 0
    @Volatile
    private var jpegSize: Size = Size(0, 0)

    val openedCameraId: String get() = cameraId
    val openedSensorOrientation: Int get() = sensorOrientation
    val openedJpegSize: Size get() = jpegSize

    /** Opens the rear camera + creates the JPEG-only capture session. */
    @SuppressLint("MissingPermission")
    suspend fun open() {
        startThread()
        val id = pickRearCameraId() ?: error("No rear-facing camera found")
        cameraId = id

        val chars = cameraManager.getCameraCharacteristics(id)
        val streamMap = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            ?: error("Camera $id has no StreamConfigurationMap")
        val jpegSizes = streamMap.getOutputSizes(ImageFormat.JPEG).toList()
        val largestJpeg = jpegSizes.maxByOrNull { it.width.toLong() * it.height }
            ?: jpegSizes.first()
        jpegSize = largestJpeg
        sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0

        POFLog.i(TAG, "Opening burst camera $id; jpeg=$largestJpeg")

        cameraDevice = openCameraSuspend(id)
        jpegReader = ImageReader.newInstance(
            largestJpeg.width, largestJpeg.height, ImageFormat.JPEG, /* maxImages = */ 4
        )
        captureSession = createCaptureSessionSuspend(
            device = cameraDevice!!,
            reader = jpegReader!!
        )
    }

    /**
     * Turns the torch ON and keeps it on by issuing a repeating torch-on
     * request on the JPEG surface (we still need the session alive, and the
     * request triggers FLASH_MODE_TORCH). The repeating request also ensures
     * the device flash stays on during warm-up.
     */
    suspend fun torchOn() {
        val device = cameraDevice ?: error("Camera not open")
        val session = captureSession ?: error("Session not ready")
        val reader = jpegReader ?: error("Reader not ready")
        session.stopRepeating()
        session.setRepeatingRequest(
            buildTorchKeepAlive(device, reader),
            null,
            cameraHandler
        )
        POFLog.i(TAG, "Torch ON (keep-alive repeating request)")
    }

    /** Turns the torch OFF by stopping the repeating request. */
    suspend fun torchOff() {
        val session = captureSession ?: return
        try {
            session.stopRepeating()
        } catch (t: Throwable) {
            POFLog.w(TAG, "stopRepeating failed: ${t.message}", t)
        }
        POFLog.i(TAG, "Torch OFF (repeating request stopped)")
    }

    /**
     * Captures [n] JPEG frames as a back-to-back burst using a single
     * captureBurst call. Returns the raw JPEG bytes, in capture order.
     *
     * Assumes the torch is already ON (caller must have invoked [torchOn]
     * and waited [CameraScientificDefaults.TORCH_WARMUP_MS] ms).
     */
    suspend fun captureBurst(n: Int): List<ByteArray> {
        require(n > 0) { "Burst count must be >= 1" }
        val device = cameraDevice ?: error("Camera not open")
        val session = captureSession ?: error("Session not ready")
        val reader = jpegReader ?: error("Reader not ready")

        val received = mutableListOf<ByteArray>()
        val allReceived = CompletableDeferred<Unit>()

        reader.setOnImageAvailableListener({ r ->
            val image = r.acquireNextImage() ?: return@setOnImageAvailableListener
            try {
                val buf = image.planes[0].buffer
                val bytes = ByteArray(buf.remaining())
                buf.get(bytes)
                synchronized(received) {
                    received.add(bytes)
                    if (received.size >= n) allReceived.complete(Unit)
                }
            } catch (t: Throwable) {
                allReceived.completeExceptionally(t)
            } finally {
                image.close()
            }
        }, cameraHandler)

        val requests = List(n) { buildStillRequest(device, reader) }
        val failed = CompletableDeferred<Throwable>()
        session.captureBurst(requests, object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureFailed(
                s: CameraCaptureSession,
                req: CaptureRequest,
                failure: android.hardware.camera2.CaptureFailure
            ) {
                val t = RuntimeException("Burst capture failed: reason=${failure.reason}")
                if (!failed.isCompleted) failed.complete(t)
                if (!allReceived.isCompleted) allReceived.completeExceptionally(t)
            }
        }, cameraHandler)

        allReceived.await()
        synchronized(received) { return received.toList() }
    }

    /** Stops session, releases camera, and quits the handler thread. */
    fun close() {
        runCatching { captureSession?.stopRepeating() }
        runCatching { captureSession?.close() }
        captureSession = null

        runCatching { cameraDevice?.close() }
        cameraDevice = null

        runCatching { jpegReader?.close() }
        jpegReader = null

        stopThread()
        POFLog.i(TAG, "CameraBurstSession closed")
    }

    // ---- request builders ----

    private fun buildTorchKeepAlive(device: CameraDevice, reader: ImageReader): CaptureRequest {
        // TEMPLATE_PREVIEW is the correct template for a continuous repeating
        // request even when we don't render a preview — it keeps AE/AF pipelines
        // simple and lets FLASH_MODE_TORCH be respected.
        val b = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
        b.addTarget(reader.surface)
        applyScientificLocks(b)
        b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        return b.build()
    }

    private fun buildStillRequest(device: CameraDevice, reader: ImageReader): CaptureRequest {
        val b = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)
        b.addTarget(reader.surface)
        applyScientificLocks(b)
        b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        b.set(CaptureRequest.JPEG_QUALITY, 95.toByte())
        b.set(CaptureRequest.JPEG_ORIENTATION, sensorOrientation)
        return b.build()
    }

    private fun applyScientificLocks(b: CaptureRequest.Builder) {
        // Torch ON — v2.1 §4.3 / §4.4.
        b.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_TORCH)

        // Manual exposure.
        b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
        b.set(CaptureRequest.SENSOR_SENSITIVITY, isoOverride ?: CameraScientificDefaults.ISO)
        val expNs = (exposureUsOverride?.let { it * 1_000L })
            ?: CameraScientificDefaults.EXPOSURE_NS
        b.set(CaptureRequest.SENSOR_EXPOSURE_TIME, expNs)
        b.set(CaptureRequest.SENSOR_FRAME_DURATION, 0L)

        // WB locked.
        b.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_OFF)
        b.set(CaptureRequest.CONTROL_AWB_LOCK, true)

        // Noise / edge / shading / stabilization — all OFF.
        b.set(CaptureRequest.NOISE_REDUCTION_MODE, CaptureRequest.NOISE_REDUCTION_MODE_OFF)
        b.set(CaptureRequest.EDGE_MODE, CaptureRequest.EDGE_MODE_OFF)
        b.set(CaptureRequest.SHADING_MODE, CaptureRequest.SHADING_MODE_OFF)
        b.set(
            CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
            CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF
        )
        b.set(
            CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
            CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF
        )
        b.set(CaptureRequest.CONTROL_EFFECT_MODE, CameraMetadata.CONTROL_EFFECT_MODE_OFF)
        b.set(CaptureRequest.CONTROL_SCENE_MODE, CameraMetadata.CONTROL_SCENE_MODE_DISABLED)
    }

    // ---- helpers ----

    private fun pickRearCameraId(): String? =
        cameraManager.cameraIdList.firstOrNull { id ->
            cameraManager.getCameraCharacteristics(id)
                .get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        }

    @SuppressLint("MissingPermission")
    private suspend fun openCameraSuspend(id: String): CameraDevice =
        suspendCancellableCoroutine { cont ->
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
        reader: ImageReader
    ): CameraCaptureSession = suspendCancellableCoroutine { cont ->
        val cb = object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) { cont.resume(session) }
            override fun onConfigureFailed(session: CameraCaptureSession) {
                cont.resumeWithException(RuntimeException("Failed to configure burst session"))
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val outputs = listOf(OutputConfiguration(reader.surface))
            val exec = Executors.newSingleThreadExecutor()
            device.createCaptureSession(
                SessionConfiguration(SessionConfiguration.SESSION_REGULAR, outputs, exec, cb)
            )
        } else {
            @Suppress("DEPRECATION")
            device.createCaptureSession(listOf(reader.surface), cb, cameraHandler)
        }
    }

    private fun startThread() {
        if (cameraThread != null) return
        cameraThread = HandlerThread("POFBurstCameraThread").also { it.start() }
        cameraHandler = Handler(cameraThread!!.looper)
    }

    private fun stopThread() {
        cameraThread?.quitSafely()
        cameraThread = null
        cameraHandler = null
    }

    private companion object {
        const val TAG = "CameraBurstSession"
    }
}
