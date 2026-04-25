package com.pofsensor.app.ui.screens

import android.Manifest
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import com.pofsensor.app.R
import com.pofsensor.app.data.RoiRect
import com.pofsensor.app.ui.components.CameraPreviewSurface
import com.pofsensor.app.ui.components.RoiCoordinateMapper
import com.pofsensor.app.ui.components.RoiOverlay
import com.pofsensor.app.util.PermissionsHelper

/**
 * Module 2 — the ROI Setup screen.
 *
 * Flow (v2.1 §3.3):
 *   1. Request CAMERA + (Android 11+) MANAGE_EXTERNAL_STORAGE.
 *   2. Open live preview with torch ON.
 *   3. User taps "Capture Reference Frame" → one JPEG captured, displayed
 *      as a frozen bitmap with a draggable/resizable ROI overlay.
 *   4. User fine-tunes the ROI, taps Save Baseline.
 *   5. ROI + reference_frame.jpg are written to
 *      Documents/POFSensorApp/config/ (and cached in DataStore).
 *
 * Composition structure:
 *   - ROI rectangle (view pixels) + canvas size are hoisted to this screen
 *     so the Save button (inside the control bar) can read them at tap time
 *     and convert to sensor-pixel RoiRect without needing a side-channel.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalPermissionsApi::class)
@Composable
fun RoiSetupScreen(onDone: () -> Unit) {
    val vm: RoiSetupViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()

    val cameraPerm = rememberPermissionState(Manifest.permission.CAMERA)
    val allFilesGranted = remember { mutableStateOf(PermissionsHelper.hasAllFilesAccess()) }

    val ctx = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // Re-check All Files access when the user returns from system settings.
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                allFilesGranted.value = PermissionsHelper.hasAllFilesAccess()
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    // Request camera once on first compose.
    LaunchedEffect(Unit) {
        if (!cameraPerm.status.isGranted) cameraPerm.launchPermissionRequest()
    }

    // Hoisted ROI state — view-pixel coordinates of the draggable rectangle
    // and the canvas size it sits inside. Both are written by FrozenFrameLayer
    // and read by the Save Baseline button.
    var viewRect by remember { mutableStateOf<Rect?>(null) }
    var canvasSize by remember { mutableStateOf(Size.Zero) }

    // Reset hoisted ROI when we return to live preview (retake).
    LaunchedEffect(state.phase) {
        if (state.phase == RoiSetupViewModel.Phase.LIVE_PREVIEW) {
            viewRect = null
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.roi_title)) },
                navigationIcon = {
                    IconButton(onClick = onDone) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { inner ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner)
                .background(Color.Black)
        ) {
            when {
                !cameraPerm.status.isGranted -> PermissionPrompt(
                    message = stringResource(R.string.perm_camera_required),
                    cta = stringResource(R.string.perm_grant),
                    onClick = { cameraPerm.launchPermissionRequest() }
                )
                !allFilesGranted.value -> PermissionPrompt(
                    message = stringResource(R.string.perm_storage_required),
                    cta = stringResource(R.string.perm_open_settings),
                    onClick = { PermissionsHelper.requestAllFilesAccess(ctx) }
                )
                else -> RoiSetupContent(
                    state = state,
                    viewRect = viewRect,
                    canvasSize = canvasSize,
                    onViewRectChange = { viewRect = it },
                    onCanvasSizeChange = { canvasSize = it },
                    onSurfaceReady = vm::onSurfaceReady,
                    onSurfaceDestroyed = vm::onSurfaceDestroyed,
                    onCapture = vm::captureReferenceFrame,
                    onRetake = vm::retake,
                    onSaveRoi = { sensorRoi -> vm.saveBaseline(sensorRoi, onDone = onDone) }
                )
            }

            // Error banner
            state.errorMessage?.let { msg ->
                ErrorBanner(msg, onDismiss = vm::consumeError)
            }
        }
    }
}

@Composable
private fun RoiSetupContent(
    state: RoiSetupViewModel.UiState,
    viewRect: Rect?,
    canvasSize: Size,
    onViewRectChange: (Rect) -> Unit,
    onCanvasSizeChange: (Size) -> Unit,
    onSurfaceReady: (android.view.Surface) -> Unit,
    onSurfaceDestroyed: () -> Unit,
    onCapture: () -> Unit,
    onRetake: () -> Unit,
    onSaveRoi: (RoiRect) -> Unit
) {
    Box(modifier = Modifier.fillMaxSize()) {
        when (state.phase) {
            RoiSetupViewModel.Phase.IDLE,
            RoiSetupViewModel.Phase.LIVE_PREVIEW,
            RoiSetupViewModel.Phase.CAPTURING -> LivePreviewLayer(
                onSurfaceReady = onSurfaceReady,
                onSurfaceDestroyed = onSurfaceDestroyed
            )
            RoiSetupViewModel.Phase.FROZEN,
            RoiSetupViewModel.Phase.SAVING,
            RoiSetupViewModel.Phase.SAVED -> FrozenFrameLayer(
                state = state,
                viewRect = viewRect,
                onViewRectChange = onViewRectChange,
                onCanvasSizeChange = onCanvasSizeChange
            )
        }

        BottomControlBar(
            state = state,
            onCapture = onCapture,
            onRetake = onRetake,
            onSaveClicked = {
                val r = viewRect ?: return@BottomControlBar
                if (canvasSize == Size.Zero) return@BottomControlBar
                val fit = RoiCoordinateMapper.computeFit(
                    state.frameWidth, state.frameHeight,
                    canvasSize.width, canvasSize.height
                )
                val sensor = RoiCoordinateMapper.viewRectToSensor(
                    view = r,
                    bitmapWidth = state.frameWidth,
                    bitmapHeight = state.frameHeight,
                    fit = fit
                )
                onSaveRoi(sensor)
            }
        )
    }
}

@Composable
private fun LivePreviewLayer(
    onSurfaceReady: (android.view.Surface) -> Unit,
    onSurfaceDestroyed: () -> Unit
) {
    Box(modifier = Modifier.fillMaxSize()) {
        CameraPreviewSurface(
            modifier = Modifier.fillMaxSize(),
            onSurfaceReady = onSurfaceReady,
            onSurfaceDestroyed = onSurfaceDestroyed
        )
        InstructionBanner(text = stringResource(R.string.roi_instruction_live))
    }
}

@Composable
private fun FrozenFrameLayer(
    state: RoiSetupViewModel.UiState,
    viewRect: Rect?,
    onViewRectChange: (Rect) -> Unit,
    onCanvasSizeChange: (Size) -> Unit
) {
    val bmp = state.frozenFrame ?: return

    // Local mirror so the Canvas modifier sees size changes immediately.
    var localCanvasSize by remember { mutableStateOf(Size.Zero) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged {
                val s = Size(it.width.toFloat(), it.height.toFloat())
                localCanvasSize = s
                onCanvasSizeChange(s)
            }
    ) {
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = "Reference frame",
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize()
        )

        // Seed the ROI rectangle once the canvas has a real size.
        LaunchedEffect(localCanvasSize, bmp.width, bmp.height, viewRect == null) {
            if (localCanvasSize != Size.Zero && viewRect == null) {
                val fit = RoiCoordinateMapper.computeFit(
                    bmp.width, bmp.height, localCanvasSize.width, localCanvasSize.height
                )
                val side = minOf(fit.drawnWidth, fit.drawnHeight) * 0.35f
                val cx = fit.offsetX + fit.drawnWidth / 2f
                val cy = fit.offsetY + fit.drawnHeight / 2f
                onViewRectChange(
                    Rect(
                        left = cx - side / 2f,
                        top = cy - side / 2f,
                        right = cx + side / 2f,
                        bottom = cy + side / 2f
                    )
                )
            }
        }

        viewRect?.let { r ->
            RoiOverlay(
                rect = r,
                canvasSize = localCanvasSize,
                onRectChange = onViewRectChange
            )
        }

        InstructionBanner(text = stringResource(R.string.roi_instruction_frozen))
    }
}

@Composable
private fun BoxScope.BottomControlBar(
    state: RoiSetupViewModel.UiState,
    onCapture: () -> Unit,
    onRetake: () -> Unit,
    onSaveClicked: () -> Unit
) {
    Surface(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
        tonalElevation = 4.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = state.statusMessage.ifEmpty { " " },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (state.phase) {
                    RoiSetupViewModel.Phase.LIVE_PREVIEW -> {
                        Button(
                            onClick = onCapture,
                            modifier = Modifier.weight(1f)
                        ) { Text(stringResource(R.string.roi_capture_reference)) }
                    }
                    RoiSetupViewModel.Phase.CAPTURING -> {
                        BusyButton("Capturing...", Modifier.weight(1f))
                    }
                    RoiSetupViewModel.Phase.FROZEN -> {
                        OutlinedButton(
                            onClick = onRetake,
                            modifier = Modifier.weight(1f)
                        ) { Text(stringResource(R.string.roi_retake)) }
                        Button(
                            onClick = onSaveClicked,
                            modifier = Modifier.weight(1f)
                        ) { Text(stringResource(R.string.roi_save_baseline)) }
                    }
                    RoiSetupViewModel.Phase.SAVING -> {
                        BusyButton("Saving...", Modifier.fillMaxWidth())
                    }
                    RoiSetupViewModel.Phase.SAVED -> {
                        Text(
                            stringResource(R.string.roi_saved),
                            textAlign = TextAlign.Center,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    RoiSetupViewModel.Phase.IDLE -> {
                        Text(
                            "Starting camera...",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BusyButton(label: String, modifier: Modifier = Modifier) {
    Button(onClick = {}, enabled = false, modifier = modifier) {
        CircularProgressIndicator(
            strokeWidth = 2.dp,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(10.dp))
        Text(label)
    }
}

// -----------------------------------------------------------------------
// Small helper composables
// -----------------------------------------------------------------------

@Composable
private fun InstructionBanner(text: String) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 12.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(12.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun PermissionPrompt(message: String, cta: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            message,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onClick) { Text(cta) }
    }
}

@Composable
private fun BoxScope.ErrorBanner(message: String, onDismiss: () -> Unit) {
    Surface(
        modifier = Modifier
            .align(Alignment.TopCenter)
            .padding(12.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        shape = MaterialTheme.shapes.medium,
        tonalElevation = 2.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                message,
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onDismiss) { Text("Dismiss") }
        }
    }
}
