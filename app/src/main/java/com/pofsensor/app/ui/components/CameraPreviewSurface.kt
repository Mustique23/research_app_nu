package com.pofsensor.app.ui.components

import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import android.view.Surface

/**
 * Thin Compose wrapper around an Android [SurfaceView] that notifies the
 * caller when the native [Surface] is ready / destroyed.
 *
 * Why SurfaceView (not TextureView or PreviewView):
 *   - Zero-copy path to the compositor → lower power draw during long ROI
 *     alignment sessions.
 *   - Fixed surface = predictable sensor↔view coordinate mapping (important
 *     when we later map the preview frame to ROI pixels).
 *   - No CameraX dependency → smaller APK and simpler Camera2 integration.
 *
 * The caller is expected to open the camera when onSurfaceReady fires and
 * release it when onSurfaceDestroyed fires.
 */
@Composable
fun CameraPreviewSurface(
    modifier: Modifier = Modifier,
    onSurfaceReady: (Surface) -> Unit,
    onSurfaceDestroyed: () -> Unit
) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            SurfaceView(ctx).apply {
                holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(holder: SurfaceHolder) {
                        onSurfaceReady(holder.surface)
                    }

                    override fun surfaceChanged(
                        holder: SurfaceHolder, format: Int, width: Int, height: Int
                    ) {
                        // No-op: Camera2 owns surface resolution via OutputConfiguration.
                    }

                    override fun surfaceDestroyed(holder: SurfaceHolder) {
                        onSurfaceDestroyed()
                    }
                })
            }
        }
    )
}
