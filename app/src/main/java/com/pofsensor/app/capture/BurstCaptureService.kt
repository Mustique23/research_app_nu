package com.pofsensor.app.capture

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.pofsensor.app.MainActivity
import com.pofsensor.app.R
import com.pofsensor.app.camera.CameraBurstSession
import com.pofsensor.app.camera.CameraScientificDefaults
import com.pofsensor.app.data.CaptureParameters
import com.pofsensor.app.data.RoiConfig
import com.pofsensor.app.data.SessionConfig
import com.pofsensor.app.storage.RoiRepository
import com.pofsensor.app.storage.SessionRepository
import com.pofsensor.app.storage.StorageLocations
import com.pofsensor.app.util.POFLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Date
import java.util.Locale

/**
 * Bound Foreground Service (v2.1 §4.1) that runs the scientific acquisition
 * loop with the torch/Camera2 locks configured in the ROI step.
 *
 * # Lifecycle
 *   UI binds via [Intent] + [android.content.ServiceConnection].
 *   The returned [LocalBinder] hands the caller a reference to this Service
 *   (the canonical "local bound service" pattern) so the UI can:
 *     - call [start] with user-picked [CaptureParameters]
 *     - call [stop] to end early
 *     - observe [state] (a [StateFlow]) for the countdown / photo count
 *
 * # Capture loop (v2.1 §4.3)
 *   For each burst:
 *     1. Torch ON
 *     2. Wait [CameraScientificDefaults.TORCH_WARMUP_MS] (350 ms) for stable flux
 *     3. Capture N frames as a burst
 *     4. Save each frame as img_XXXX.jpg (sequential across whole session)
 *     5. Torch OFF
 *     6. Wait until `intervalSeconds` has elapsed since the start of this burst
 *
 * # Threading (v2.1 §4.2)
 *   All camera work runs on a dedicated HandlerThread inside
 *   [CameraBurstSession]. I/O (disk writes, JSON) runs on Dispatchers.IO.
 *   The status-tick coroutine updates [state] every ~250 ms while running.
 *
 * # Foreground type
 *   Declared with foregroundServiceType="camera" in the manifest.
 *   On Android 14+ we MUST start as FOREGROUND_SERVICE_TYPE_CAMERA.
 *
 * # No broadcast receivers used (v2.1 requirement) — lifecycle is driven by
 *   bind/unbind + StateFlow observation only.
 */
class BurstCaptureService : Service() {

    // ------------------------------------------------------------------
    // Binder: local bound service
    // ------------------------------------------------------------------
    inner class LocalBinder : Binder() {
        fun getService(): BurstCaptureService = this@BurstCaptureService
    }

    private val binder = LocalBinder()

    // ------------------------------------------------------------------
    // Observable state for the UI
    // ------------------------------------------------------------------
    private val _state = MutableStateFlow(CaptureUiState())
    val state: StateFlow<CaptureUiState> = _state.asStateFlow()

    // ------------------------------------------------------------------
    // Internals
    // ------------------------------------------------------------------
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var captureJob: Job? = null
    private var tickJob: Job? = null

    private var wakeLock: PowerManager.WakeLock? = null
    private var cameraSession: CameraBurstSession? = null

    private val sessionRepo = SessionRepository()
    private lateinit var roiRepo: RoiRepository

    // Session-scoped bookkeeping
    @Volatile private var sessionStartEpoch: Long = 0L
    @Volatile private var totalImagesSaved: Int = 0
    @Volatile private var currentSessionFolder: String = ""
    @Volatile private var activeParams: CaptureParameters? = null
    @Volatile private var activeConfig: SessionConfig? = null

    override fun onCreate() {
        super.onCreate()
        roiRepo = RoiRepository(applicationContext)
        createNotificationChannel()
        POFLog.i(TAG, "BurstCaptureService created")
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // We don't auto-start capture on startCommand; capture is gated on UI
        // calling start() after bind. But we still promote to foreground so
        // the system keeps us alive if startService was called first.
        startAsForeground(buildNotification("Capture service ready", null))
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        POFLog.i(TAG, "BurstCaptureService onDestroy — stopping capture if active")
        runCatching { captureJob?.cancel() }
        runCatching { tickJob?.cancel() }
        releaseWakeLock()
        runCatching { cameraSession?.close() }
        cameraSession = null
        super.onDestroy()
    }

    // ------------------------------------------------------------------
    // Public API exposed via LocalBinder
    // ------------------------------------------------------------------

    /**
     * Starts a new capture session. No-op (with error text in state) if a
     * session is already running or if no ROI baseline exists.
     */
    fun start(params: CaptureParameters) {
        if (_state.value.isRunning) {
            POFLog.w(TAG, "start() called while already running — ignoring")
            return
        }
        captureJob = scope.launch {
            try {
                runSession(params)
            } catch (t: Throwable) {
                POFLog.e(TAG, "Session failed: ${t.message}", t)
                _state.value = _state.value.copy(
                    isRunning = false,
                    errorMessage = t.message ?: "Capture failed",
                    statusText = "Error — capture stopped"
                )
                // Try to update total_images so we don't lose the partial count.
                finalizeSessionFolder()
                teardownCamera()
            } finally {
                releaseWakeLock()
                stopForeground(STOP_FOREGROUND_REMOVE)
            }
        }
    }

    /**
     * Requests the running session to stop at the next safe point.
     * Safe to call multiple times.
     */
    fun stop() {
        POFLog.i(TAG, "stop() requested")
        captureJob?.cancel()
    }

    fun isRunning(): Boolean = _state.value.isRunning

    // ------------------------------------------------------------------
    // Core loop
    // ------------------------------------------------------------------

    private suspend fun runSession(params: CaptureParameters) {
        activeParams = params

        // --- 1. Preconditions ---
        val roiConfig = roiRepo.roiConfigFlow.first()
            ?: throw IllegalStateException(
                "No ROI baseline found. Please complete ROI Setup first."
            )
        if (params.plannedTotalImages <= 0) {
            throw IllegalArgumentException(
                "Invalid capture parameters: duration/interval/burst must be > 0"
            )
        }

        // --- 2. Build session folder + session_config.json ---
        val startedAtDate = Date()
        sessionStartEpoch = startedAtDate.time
        totalImagesSaved = 0
        val folderName = StorageLocations.buildSessionFolderName(
            mode = params.mode.code,
            userLabel = params.userLabel,
            startedAt = startedAtDate
        )
        currentSessionFolder = folderName

        val initialConfig = SessionConfig(
            mode = params.mode.code,
            user_label = params.userLabel,
            timestamp = Instant.ofEpochMilli(sessionStartEpoch).toString(),
            folder_name = folderName,
            iso = params.iso,
            exposure_us = params.exposureUs,
            interval_sec = params.intervalSeconds,
            frames_per_burst = params.framesPerBurst,
            duration_min = params.durationMinutes,
            dark_box = params.darkBoxUsed,
            notes = params.notes,
            roi = roiConfig.roi,
            default_channel = params.defaultChannel.code,
            total_images = 0,
            schema_version = 1
        )
        activeConfig = initialConfig
        sessionRepo.createSession(folderName, initialConfig)
        POFLog.i(TAG, "Session folder created: $folderName")

        // --- 3. Acquire WakeLock + start foreground ---
        acquireWakeLock()
        startAsForeground(
            buildNotification(
                title = "Capturing — ${params.mode.code}",
                text = "Folder: $folderName"
            )
        )

        // --- 4. Publish starting state + start status ticker ---
        _state.value = CaptureUiState(
            isRunning = true,
            statusText = "Starting session…",
            currentBurst = 0,
            currentFrameInBurst = 0,
            totalImagesSaved = 0,
            elapsedMillis = 0L,
            targetFolderName = folderName,
            errorMessage = null
        )
        startStatusTicker(params)

        // --- 5. Open camera ---
        val cam = CameraBurstSession(
            context = applicationContext,
            isoOverride = params.iso,
            exposureUsOverride = params.exposureUs
        )
        cameraSession = cam
        cam.open()
        POFLog.i(
            TAG,
            "Camera opened id=${cam.openedCameraId} jpeg=${cam.openedJpegSize}"
        )

        // --- 6. Capture loop ---
        val totalDurationMillis = params.durationMinutes * 60L * 1000L
        val intervalMillis = params.intervalSeconds * 1000L
        val sessionDeadline = sessionStartEpoch + totalDurationMillis
        var burstIndex = 0

        try {
            while (currentCoroutineContext().isActive) {
                val now = System.currentTimeMillis()
                if (now >= sessionDeadline) break

                val burstStart = now
                burstIndex += 1
                _state.value = _state.value.copy(
                    statusText = "Burst $burstIndex — torch warm-up",
                    currentBurst = burstIndex,
                    currentFrameInBurst = 0
                )

                // Torch ON + warm-up (v2.1 §4.3)
                cam.torchOn()
                delay(CameraScientificDefaults.TORCH_WARMUP_MS)

                _state.value = _state.value.copy(
                    statusText = "Burst $burstIndex — capturing ${params.framesPerBurst}"
                )

                val frames = cam.captureBurst(params.framesPerBurst)

                // Save each frame sequentially, updating UI between writes.
                frames.forEachIndexed { idxInBurst, bytes ->
                    val oneBased = totalImagesSaved + 1
                    withContext(Dispatchers.IO) {
                        sessionRepo.saveImage(folderName, oneBased, bytes)
                    }
                    totalImagesSaved += 1
                    _state.value = _state.value.copy(
                        statusText = "Saved img_%04d.jpg".format(oneBased),
                        currentFrameInBurst = idxInBurst + 1,
                        totalImagesSaved = totalImagesSaved
                    )
                }

                // Torch OFF between bursts
                cam.torchOff()
                updateNotification(
                    title = "Capturing — ${params.mode.code}",
                    text = "$totalImagesSaved photos • Burst $burstIndex"
                )

                // Check whether we still have time for another burst; if not,
                // break so we don't wait out a useless interval.
                val nextBurstDeadline = burstStart + intervalMillis
                if (nextBurstDeadline >= sessionDeadline) break

                // Sleep precisely until the next interval boundary.
                val sleepMs = (nextBurstDeadline - System.currentTimeMillis())
                    .coerceAtLeast(0L)
                if (sleepMs > 0) {
                    _state.value = _state.value.copy(
                        statusText = "Waiting ${sleepMs / 1000}s for next burst"
                    )
                    delay(sleepMs)
                }
            }
        } finally {
            runCatching { cam.torchOff() }
            teardownCamera()
            finalizeSessionFolder()
            tickJob?.cancel()

            withContext(NonCancellable) {
                _state.value = _state.value.copy(
                    isRunning = false,
                    statusText = "Finished — $totalImagesSaved photos saved",
                    elapsedMillis = System.currentTimeMillis() - sessionStartEpoch
                )
            }
            POFLog.i(TAG, "Session ended. totalImagesSaved=$totalImagesSaved")
        }
    }

    private suspend fun finalizeSessionFolder() {
        val folder = currentSessionFolder
        val base = activeConfig ?: return
        if (folder.isEmpty()) return
        runCatching {
            sessionRepo.updateTotalImages(
                folder,
                base.copy(total_images = totalImagesSaved)
            )
        }.onFailure {
            POFLog.w(TAG, "Failed to rewrite session_config.json: ${it.message}", it)
        }
    }

    private fun teardownCamera() {
        runCatching { cameraSession?.close() }
        cameraSession = null
    }

    private fun startStatusTicker(params: CaptureParameters) {
        tickJob?.cancel()
        tickJob = scope.launch {
            val totalMs = params.durationMinutes * 60L * 1000L
            while (isActive) {
                val elapsed = (System.currentTimeMillis() - sessionStartEpoch)
                    .coerceAtLeast(0L)
                if (elapsed >= totalMs) break
                _state.value = _state.value.copy(elapsedMillis = elapsed)
                delay(250L)
            }
        }
    }

    // ------------------------------------------------------------------
    // Foreground notification
    // ------------------------------------------------------------------

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            val existing = nm.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "POF Capture",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Persistent notification for capture sessions."
                    setShowBadge(false)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    private fun buildNotification(title: String, text: String?): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pi)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
        if (text != null) builder.setContentText(text)
        return builder.build()
    }

    private fun updateNotification(title: String, text: String) {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(title, text))
    }

    private fun startAsForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    // ------------------------------------------------------------------
    // WakeLock
    // ------------------------------------------------------------------

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "POFSensorApp:BurstCaptureService"
        ).also {
            it.setReferenceCounted(false)
            // Bound for extreme safety; our own timers will release earlier.
            it.acquire(12L * 60L * 60L * 1000L)
        }
    }

    private fun releaseWakeLock() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wakeLock = null
    }

    companion object {
        private const val TAG = "BurstCaptureService"
        private const val CHANNEL_ID = "pof_capture"
        private const val NOTIFICATION_ID = 0xCAB1

        @Suppress("unused")
        fun intent(ctx: Context): Intent = Intent(ctx, BurstCaptureService::class.java)

        @Suppress("unused")
        fun formatElapsed(millis: Long): String {
            val totalSec = (millis / 1000L).coerceAtLeast(0L)
            val h = totalSec / 3600
            val m = (totalSec % 3600) / 60
            val s = totalSec % 60
            return if (h > 0) "%d:%02d:%02d".format(h, m, s)
            else "%d:%02d".format(m, s)
        }

        @Suppress("unused")
        fun nowFolderTimestamp(): String =
            SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
    }
}
