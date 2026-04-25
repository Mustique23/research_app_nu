package com.pofsensor.app.storage

import android.os.Environment
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Central filesystem contract for the app. All paths resolve to the public
 * Documents directory so folders are visible in Samsung My Files (v2.1 §5.1).
 *
 * NOTE: These paths require MANAGE_EXTERNAL_STORAGE on Android 11+, which
 * the researcher grants once via PermissionsHelper.requestAllFilesAccess().
 */
object StorageLocations {

    private const val ROOT_FOLDER_NAME = "POFSensorApp"
    private const val CONFIG_FOLDER_NAME = "config"

    const val REFERENCE_FRAME_FILENAME = "reference_frame.jpg"
    const val ROI_CONFIG_FILENAME = "roi_config.json"
    const val SESSION_CONFIG_FILENAME = "session_config.json"

    /** v2.1 §5.2 — folder timestamp suffix. */
    private const val FOLDER_TIMESTAMP_PATTERN = "yyyyMMdd_HHmm"

    /** Documents/POFSensorApp/ — root for all sessions + config. */
    fun rootDir(): File = File(
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
        ROOT_FOLDER_NAME
    )

    /** Documents/POFSensorApp/config/ — holds the ROI baseline JSON + reference JPEG. */
    fun configDir(): File = File(rootDir(), CONFIG_FOLDER_NAME)

    fun roiConfigFile(): File = File(configDir(), ROI_CONFIG_FILENAME)
    fun referenceFrameFile(): File = File(configDir(), REFERENCE_FRAME_FILENAME)

    /**
     * v2.1 §5.1 / §5.3 — session folder lives FLAT at the root using the
     * pattern `[Mode]_[UserLabel]_[Timestamp]`. Example:
     *   Documents/POFSensorApp/CAL_Run1_20260418_1842/
     *
     * The user_label is sanitized to filesystem-safe characters.
     */
    fun buildSessionFolderName(mode: String, userLabel: String, startedAt: Date): String {
        val fmt = SimpleDateFormat(FOLDER_TIMESTAMP_PATTERN, Locale.US)
        val cleanMode = mode.uppercase(Locale.US).replace(Regex("[^A-Z]"), "").ifEmpty { "CAL" }
        val cleanLabel = userLabel.trim().replace(Regex("[^A-Za-z0-9_-]"), "_").ifEmpty { "session" }
        return "${cleanMode}_${cleanLabel}_${fmt.format(startedAt)}"
    }

    /** Resolves a session folder under the root by its computed folder name. */
    fun sessionDir(folderName: String): File = File(rootDir(), folderName)

    /**
     * Image filename for the k-th photo in a session (1-based).
     * Per user brief: img_0001.jpg, img_0002.jpg, …
     */
    fun sessionImageFileName(oneBasedIndex: Int): String =
        "img_%04d.jpg".format(oneBasedIndex)

    fun sessionConfigFile(folderName: String): File =
        File(sessionDir(folderName), SESSION_CONFIG_FILENAME)

    /**
     * Creates the root + config directories if missing.
     * Returns true if both exist/were created successfully.
     */
    fun ensureConfigDirExists(): Boolean {
        val root = rootDir()
        if (!root.exists() && !root.mkdirs()) return false
        val config = configDir()
        if (!config.exists() && !config.mkdirs()) return false
        return root.isDirectory && config.isDirectory
    }

    /**
     * Creates the session directory under the root (root included).
     * Returns the created [File] or throws [java.io.IOException] on failure.
     */
    fun ensureSessionDir(folderName: String): File {
        val root = rootDir()
        if (!root.exists() && !root.mkdirs()) {
            throw java.io.IOException("Cannot create ${root.absolutePath}")
        }
        val dir = sessionDir(folderName)
        if (!dir.exists() && !dir.mkdirs()) {
            throw java.io.IOException("Cannot create ${dir.absolutePath}")
        }
        if (!dir.isDirectory) {
            throw java.io.IOException("${dir.absolutePath} exists but is not a directory")
        }
        return dir
    }
}
