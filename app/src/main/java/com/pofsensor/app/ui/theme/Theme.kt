package com.pofsensor.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val DarkColors = darkColorScheme(
    primary = AccentCyan,
    onPrimary = LabBackground,
    secondary = AccentCyanDim,
    background = LabBackground,
    onBackground = LabOnSurface,
    surface = LabSurface,
    onSurface = LabOnSurface,
    surfaceVariant = LabSurfaceVariant,
    onSurfaceVariant = LabOnSurfaceMuted,
    error = AccentError
)

/**
 * Forced dark theme. The app's primary use is in a dark-box lab setup, and
 * all camera screens already render over a black background. Keeping one
 * scheme simplifies contrast testing of the ROI overlay.
 */
@Composable
fun POFSensorAppTheme(
    @Suppress("UNUSED_PARAMETER") darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = DarkColors,
        typography = POFTypography,
        content = content
    )
}
