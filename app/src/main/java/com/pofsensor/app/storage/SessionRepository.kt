package com.pofsensor.app.storage

import com.pofsensor.app.data.SessionConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream

/**
 * Writes session-level artifacts to disk:
 *   • session_config.json (once at start, updated at end with final totals)
 *   • img_XXXX.jpg files (sequential, sourced from BurstCaptureService)
 *
 * Kept deliberately IO-free at construction — all disk work happens on
 * Dispatchers.IO inside the suspending functions.
 */
class SessionRepository {

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    /**
     * Ensures the session folder exists and writes the initial session_config.json.
     *
     * @param folderName the [StorageLocations.buildSessionFolderName] result.
     * @param config     populated [SessionConfig]. `total_images` can be 0 at
     *                   start — [updateTotalImages] should be called at end.
     * @return the absolute path of the session folder.
     */
    suspend fun createSession(folderName: String, config: SessionConfig): File =
        withContext(Dispatchers.IO) {
            val dir = StorageLocations.ensureSessionDir(folderName)
            writeConfig(folderName, config)
            dir
        }

    /**
     * Saves a single full-resolution JPEG into the session folder under the
     * canonical name img_%04d.jpg.
     *
     * @param folderName     session folder name
     * @param oneBasedIndex  1-based image index (1 = first photo)
     * @param jpegBytes      raw JPEG bytes from Camera2 ImageReader
     */
    suspend fun saveImage(folderName: String, oneBasedIndex: Int, jpegBytes: ByteArray): File =
        withContext(Dispatchers.IO) {
            val file = File(
                StorageLocations.sessionDir(folderName),
                StorageLocations.sessionImageFileName(oneBasedIndex)
            )
            FileOutputStream(file).use { out ->
                out.write(jpegBytes)
                out.flush()
            }
            file
        }

    /**
     * Rewrites session_config.json with an updated `total_images` value.
     * Called when the service finishes (or is stopped early).
     */
    suspend fun updateTotalImages(folderName: String, updated: SessionConfig): File =
        withContext(Dispatchers.IO) {
            writeConfig(folderName, updated)
        }

    private fun writeConfig(folderName: String, config: SessionConfig): File {
        val file = StorageLocations.sessionConfigFile(folderName)
        file.writeText(json.encodeToString(config), Charsets.UTF_8)
        return file
    }
}
