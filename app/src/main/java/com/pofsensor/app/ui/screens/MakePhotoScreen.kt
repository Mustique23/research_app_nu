package com.pofsensor.app.ui.screens

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.pofsensor.app.capture.BurstCaptureService
import com.pofsensor.app.capture.CaptureUiState
import com.pofsensor.app.data.CaptureParameters
import com.pofsensor.app.data.ColorChannel
import com.pofsensor.app.data.RoiConfig
import com.pofsensor.app.data.SessionMode
import com.pofsensor.app.storage.RoiRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Module 3 — the capture entry screen.
 *
 * Two panes:
 *   1. Form (Session Name, Mode, Duration, Interval, Frames/Burst, ISO,
 *      Exposure, Dark box, Notes, Default Channel) — editable only when
 *      the service is IDLE.
 *   2. Live-status card driven by [BurstCaptureService.state] — shows the
 *      countdown, current burst, photos saved, and the target folder name.
 *
 * Service-binding lifecycle:
 *   LaunchedEffect on enter → startService + bindService
 *   DisposableEffect onDispose → unbindService; if the service is still
 *   capturing we leave it running (foreground notification takes over).
 *
 * No BroadcastReceivers — state crosses process boundaries via the
 * StateFlow exposed by the service's LocalBinder.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MakePhotoScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val appCtx = context.applicationContext

    // --- Notification permission (Android 13+) -----------------------
    val notifPermGranted = remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context, Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            } else true
        )
    }
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> notifPermGranted.value = granted }
    LaunchedEffect(Unit) {
        if (!notifPermGranted.value &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        ) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // --- Bind to BurstCaptureService ---------------------------------
    val connection = remember { BurstServiceConnection() }
    DisposableEffect(Unit) {
        val intent = Intent(appCtx, BurstCaptureService::class.java)
        appCtx.startService(intent)
        appCtx.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        onDispose {
            runCatching { appCtx.unbindService(connection) }
        }
    }

    val service by connection.service.collectAsState()
    // Collect the service's StateFlow only when the binder is available.
    val captureState by (service?.state ?: remember {
        MutableStateFlow(CaptureUiState()).asStateFlow()
    }).collectAsState(initial = CaptureUiState())

    // --- ROI baseline presence -------------------------------------------
    val roiRepo = remember { RoiRepository(appCtx) }
    val roi by roiRepo.roiConfigFlow.collectAsState(initial = null)

    // --- Form state ------------------------------------------------------
    var params by remember { mutableStateOf(CaptureParameters.defaults()) }
    val isRunning = captureState.isRunning

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Make Photo") },
                navigationIcon = {
                    IconButton(onClick = onBack, enabled = !isRunning) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { inner ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner)
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            RoiStatusCard(roi = roi)

            LiveStatusCard(state = captureState, plannedTotal = params.plannedTotalImages)

            CaptureFormCard(
                params = params,
                enabled = !isRunning,
                onChange = { params = it }
            )

            ActionButtons(
                canStart = !isRunning && roi != null && service != null &&
                    params.plannedTotalImages > 0 &&
                    params.userLabel.trim().isNotEmpty(),
                canStop = isRunning && service != null,
                onStart = { service?.start(params) },
                onStop = { service?.stop() }
            )

            captureState.errorMessage?.let { msg ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    )
                ) {
                    Text(
                        msg,
                        modifier = Modifier.padding(14.dp),
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

// ---------------------------------------------------------------------
// Service binder holder
// ---------------------------------------------------------------------
private class BurstServiceConnection : ServiceConnection {
    private val _service = MutableStateFlow<BurstCaptureService?>(null)
    val service: StateFlow<BurstCaptureService?> = _service.asStateFlow()

    override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
        val local = binder as? BurstCaptureService.LocalBinder
        _service.value = local?.getService()
    }

    override fun onServiceDisconnected(name: ComponentName?) {
        _service.value = null
    }
}

// ---------------------------------------------------------------------
// Sub-composables
// ---------------------------------------------------------------------

@Composable
private fun RoiStatusCard(roi: RoiConfig?) {
    val ok = roi != null
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (ok)
                MaterialTheme.colorScheme.secondaryContainer
            else
                MaterialTheme.colorScheme.errorContainer
        )
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                if (ok) "ROI baseline ready" else "No ROI baseline — run ROI Setup first",
                style = MaterialTheme.typography.titleSmall
            )
            roi?.let {
                Text(
                    "Camera ${it.cameraId} • ${it.frameWidth}×${it.frameHeight} • " +
                        "ROI ${it.roi.width}×${it.roi.height} @ (${it.roi.x}, ${it.roi.y})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun LiveStatusCard(state: CaptureUiState, plannedTotal: Int) {
    val progress = if (plannedTotal > 0)
        (state.totalImagesSaved.toFloat() / plannedTotal.toFloat()).coerceIn(0f, 1f)
    else 0f

    Card(colors = CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surfaceVariant
    )) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (state.isRunning) "Capturing" else "Idle",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.weight(1f))
                AssistChip(
                    onClick = {},
                    enabled = false,
                    label = {
                        Text(BurstCaptureService.formatElapsed(state.elapsedMillis))
                    }
                )
            }
            Text(
                state.statusText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            HorizontalDivider()
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                StatPill("Burst", "${state.currentBurst}")
                StatPill("Frame", "${state.currentFrameInBurst}")
                StatPill(
                    "Photos",
                    if (plannedTotal > 0) "${state.totalImagesSaved} / $plannedTotal"
                    else "${state.totalImagesSaved}"
                )
            }
            if (plannedTotal > 0) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (state.targetFolderName.isNotEmpty()) {
                Text(
                    "Folder: ${state.targetFolderName}",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun StatPill(label: String, value: String) {
    Column {
        Text(
            label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CaptureFormCard(
    params: CaptureParameters,
    enabled: Boolean,
    onChange: (CaptureParameters) -> Unit
) {
    Card(colors = CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surface
    )) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Session parameters", style = MaterialTheme.typography.titleSmall)

            OutlinedTextField(
                value = params.userLabel,
                onValueChange = { onChange(params.copy(userLabel = it)) },
                label = { Text("Session name") },
                singleLine = true,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth()
            )

            // Mode — CAL / DET
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SessionMode.entries.forEach { mode ->
                    FilterChip(
                        selected = params.mode == mode,
                        onClick = { onChange(params.copy(mode = mode)) },
                        enabled = enabled,
                        label = {
                            Text(
                                when (mode) {
                                    SessionMode.CAL -> "CAL · calibration"
                                    SessionMode.DET -> "DET · detection"
                                }
                            )
                        }
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                NumberField(
                    value = params.durationMinutes,
                    label = "Duration (min)",
                    onChange = { onChange(params.copy(durationMinutes = it)) },
                    enabled = enabled,
                    modifier = Modifier.weight(1f)
                )
                NumberField(
                    value = params.intervalSeconds,
                    label = "Interval (sec)",
                    onChange = { onChange(params.copy(intervalSeconds = it)) },
                    enabled = enabled,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                NumberField(
                    value = params.framesPerBurst,
                    label = "Frames / burst",
                    onChange = { onChange(params.copy(framesPerBurst = it)) },
                    enabled = enabled,
                    modifier = Modifier.weight(1f)
                )
                NumberField(
                    value = params.iso,
                    label = "ISO",
                    onChange = { onChange(params.copy(iso = it)) },
                    enabled = enabled,
                    modifier = Modifier.weight(1f)
                )
            }

            NumberField(
                value = params.exposureUs.toInt(),
                label = "Exposure (µs)",
                onChange = { onChange(params.copy(exposureUs = it.toLong())) },
                enabled = enabled,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Switch(
                    checked = params.darkBoxUsed,
                    onCheckedChange = { onChange(params.copy(darkBoxUsed = it)) },
                    enabled = enabled
                )
                Text(
                    "Dark box used",
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            // Default channel
            Text(
                "Default analysis channel",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ColorChannel.entries.forEach { ch ->
                    FilterChip(
                        selected = params.defaultChannel == ch,
                        onClick = { onChange(params.copy(defaultChannel = ch)) },
                        enabled = enabled,
                        label = { Text(ch.code) }
                    )
                }
            }

            OutlinedTextField(
                value = params.notes,
                onValueChange = { onChange(params.copy(notes = it)) },
                label = { Text("Notes (optional)") },
                enabled = enabled,
                modifier = Modifier.fillMaxWidth()
            )

            Text(
                "Planned photos: ${params.plannedTotalImages}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NumberField(
    value: Int,
    label: String,
    onChange: (Int) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(
        value = text,
        onValueChange = { new ->
            text = new.filter { it.isDigit() }
            onChange(text.toIntOrNull() ?: 0)
        },
        label = { Text(label) },
        enabled = enabled,
        singleLine = true,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
            keyboardType = KeyboardType.Number
        ),
        modifier = modifier
    )
}

@Composable
private fun ActionButtons(
    canStart: Boolean,
    canStop: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit
) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(
            onClick = onStart,
            enabled = canStart,
            modifier = Modifier.weight(1f)
        ) {
            Text("Start capture")
        }
        Button(
            onClick = onStop,
            enabled = canStop,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError
            ),
            modifier = Modifier.weight(1f)
        ) {
            Text("Stop")
        }
    }
}
