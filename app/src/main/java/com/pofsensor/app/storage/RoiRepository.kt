package com.pofsensor.app.storage

import android.content.Context
import android.graphics.Bitmap
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.pofsensor.app.data.RoiConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.time.Instant

// DataStore instance attached to Context via extension (the recommended pattern).
private val Context.roiDataStore by preferencesDataStore(name = "roi_prefs")

/**
 * Persists the ROI baseline in TWO places, per our design trade-off:
 *
 *   1. Documents/POFSensorApp/config/roi_config.json + reference_frame.jpg
 *      — the researcher-visible source of truth (v2.1 spec §3.3 step 7
 *      "copied into future session_config.json files" + user's Module 2
 *      requirement for public Documents visibility).
 *
 *   2. App-local DataStore (a modern SharedPreferences replacement) — a fast
 *      in-process cache so the capture service doesn't touch disk on each
 *      session start. The DataStore copy is a mirror of (1) and is re-hydrated
 *      from disk if the app is reinstalled.
 */
class RoiRepository(private val context: Context) {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /**
     * Observable cached RoiConfig. Emits null if none has been saved yet.
     * Future screens (MakePhoto) can collect this to gate Start Capture.
     */
    val roiConfigFlow: Flow<RoiConfig?> = context.roiDataStore.data.map { prefs ->
        prefs[KEY_ROI_JSON]?.let { runCatching { json.decodeFromString<RoiConfig>(it) }.getOrNull() }
    }

    /**
     * Writes the reference JPEG + roi_config.json to the public Documents
     * config folder, AND caches the JSON in DataStore.
     *
     * @param referenceFrame  sensor-resolution bitmap of the frozen frame used
     *                        for ROI drawing. Saved compressed as JPEG q=95.
     * @param config          fully-populated RoiConfig. referenceFrameFileName
     *                        will be overwritten with the canonical name.
     *
     * @return the saved RoiConfig (with canonical timestamp + filename) on
     *         success. Throws IOException if the Documents folder cannot be
     *         written — most commonly because MANAGE_EXTERNAL_STORAGE was not
     *         granted.
     */
    suspend fun saveBaseline(
        referenceFrame: Bitmap,
        config: RoiConfig
    ): RoiConfig = withContext(Dispatchers.IO) {
        if (!StorageLocations.ensureConfigDirExists()) {
            throw java.io.IOException(
                "Could not create ${StorageLocations.configDir().absolutePath}. " +
                    "Check that All-files access is granted."
            )
        }

        val frameFile = StorageLocations.referenceFrameFile()
        FileOutputStream(frameFile).use { out ->
            referenceFrame.compress(Bitmap.CompressFormat.JPEG, 95, out)
            out.flush()
        }

        val canonical = config.copy(
            referenceFrameFileName = StorageLocations.REFERENCE_FRAME_FILENAME,
            capturedAt = Instant.now().toString()
        )
        val jsonText = json.encodeToString(canonical)

        StorageLocations.roiConfigFile().writeText(jsonText, Charsets.UTF_8)

        // Mirror to DataStore
        context.roiDataStore.edit { prefs ->
            prefs[KEY_ROI_JSON] = jsonText
        }

        canonical
    }

    /** Read the current on-disk config (used for debugging / sanity checks). */
    suspend fun loadFromDisk(): RoiConfig? = withContext(Dispatchers.IO) {
        val file: File = StorageLocations.roiConfigFile()
        if (!file.exists()) return@withContext null
        runCatching { json.decodeFromString<RoiConfig>(file.readText(Charsets.UTF_8)) }.getOrNull()
    }

    /** Reset baseline — deletes both on-disk files and the DataStore entry. */
    suspend fun clearBaseline() = withContext(Dispatchers.IO) {
        runCatching { StorageLocations.roiConfigFile().delete() }
        runCatching { StorageLocations.referenceFrameFile().delete() }
        context.roiDataStore.edit { prefs ->
            prefs.remove(KEY_ROI_JSON)
        }
        Unit
    }

    private companion object {
        val KEY_ROI_JSON: Preferences.Key<String> = stringPreferencesKey("roi_config_json")
    }
}
