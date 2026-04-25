package com.pofsensor.app.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings

/**
 * Helpers around the two permission categories the app needs:
 *   • CAMERA (runtime, requestable via Accompanist)
 *   • MANAGE_EXTERNAL_STORAGE (per-app "All files access" — requires a
 *     dedicated Settings intent on Android 11+, it cannot be requested via
 *     the standard permission dialog).
 */
object PermissionsHelper {

    /**
     * True if the app may freely read/write Documents/POFSensorApp/ at the
     * File level. On API < 30 the legacy WRITE_EXTERNAL_STORAGE flag covers
     * this and is granted at install time via our manifest.
     */
    fun hasAllFilesAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            true
        }
    }

    /**
     * Launches the per-app "All files access" settings screen.
     * The caller should check hasAllFilesAccess() again after the user returns.
     */
    fun requestAllFilesAccess(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val intent = try {
            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } catch (_: Exception) {
            // Fallback: the global all-files-access list
            Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        context.startActivity(intent)
    }
}
