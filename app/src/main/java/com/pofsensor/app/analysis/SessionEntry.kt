package com.pofsensor.app.analysis

import com.pofsensor.app.data.ColorChannel
import com.pofsensor.app.data.SessionConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A discovered session folder in Documents/POFSensorApp.
 *
 * [folderName] — raw directory name, e.g. "CAL_Run1_20260418_1842".
 * [sessionConfig] — parsed session_config.json, null if missing/corrupt.
 * [displayTimestamp] — human-readable timestamp extracted from the folder name.
 * [imageCount] — number of img_XXXX.jpg files found.
 * [isBaseline] — user-selected baseline (I₀).
 * [isSelected] — user-checked for inclusion in analysis.
 */
data class SessionEntry(
    val folderName: String,
    val folderPath: File,
    val sessionConfig: SessionConfig?,
    val displayTimestamp: String,
    val imageCount: Int,
    val mode: String,
    val userLabel: String,
    val defaultChannel: ColorChannel,
    val isBaseline: Boolean = false,
    val isSelected: Boolean = false
) {
    /** Short display label combining mode + user label. */
    val displayLabel: String
        get() = if (userLabel.isNotBlank()) "$mode – $userLabel" else mode

    companion object {

        /** Timestamp pattern used by [StorageLocations.buildSessionFolderName]. */
        private val TIMESTAMP_REGEX = Regex("(\\d{8}_\\d{4})$")
        private val FOLDER_FORMAT = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US)
        private val DISPLAY_FORMAT = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.US)

        /**
         * Scans [rootDir] for sub-folders that look like POF sessions
         * (contain at least one JPEG file).
         */
        fun scanSessionFolders(rootDir: File): List<SessionEntry> {
            if (!rootDir.exists() || !rootDir.isDirectory) return emptyList()

            return rootDir.listFiles()
                ?.filter { it.isDirectory && it.name != "config" }
                ?.mapNotNull { dir -> buildEntry(dir) }
                ?.sortedByDescending { it.displayTimestamp }
                ?: emptyList()
        }

        private fun buildEntry(dir: File): SessionEntry? {
            // Flexible naming for imported sessions: any .jpg or .jpeg counts.
            val imageFiles = dir.listFiles { f ->
                if (!f.isFile) return@listFiles false
                val name = f.name.lowercase()
                name.endsWith(".jpg") || name.endsWith(".jpeg")
            } ?: emptyArray()

            // Parse session_config.json if present
            val configFile = File(dir, "session_config.json")
            val config: SessionConfig? = try {
                if (configFile.exists()) {
                    val json = kotlinx.serialization.json.Json {
                        ignoreUnknownKeys = true
                        coerceInputValues = true
                    }
                    json.decodeFromString<SessionConfig>(configFile.readText())
                } else null
            } catch (_: Exception) {
                null
            }

            // Extract timestamp from folder name
            val tsMatch = TIMESTAMP_REGEX.find(dir.name)
            val displayTs = if (tsMatch != null) {
                try {
                    val date: Date = FOLDER_FORMAT.parse(tsMatch.groupValues[1])!!
                    DISPLAY_FORMAT.format(date)
                } catch (_: Exception) {
                    tsMatch.groupValues[1]
                }
            } else {
                "Unknown"
            }

            // Extract mode from folder name (prefix before first underscore)
            val parts = dir.name.split("_", limit = 3)
            val mode = config?.mode ?: parts.getOrElse(0) { "?" }
            val label = config?.user_label ?: parts.getOrElse(1) { "" }
            val channel = config?.default_channel?.let { ColorChannel.fromCode(it) }
                ?: ColorChannel.G

            return SessionEntry(
                folderName = dir.name,
                folderPath = dir,
                sessionConfig = config,
                displayTimestamp = displayTs,
                imageCount = imageFiles.size,
                mode = mode,
                userLabel = label,
                defaultChannel = channel
            )
        }
    }
}
