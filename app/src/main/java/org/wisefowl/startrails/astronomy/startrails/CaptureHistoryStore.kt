package org.wisefowl.startrails.astronomy.startrails

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class CaptureHistoryEntry(
    val id: String,
    val startedAtMs: Long,
    val endedAtMs: Long,
    val frameCount: Int,
    val elapsedSeconds: Long,
    val targetDurationMinutes: Int,
    val exposureSeconds: Double,
    val iso: Int,
    val zoomRatio: Float,
    val lensLabel: String,
    val focusDistance: Float,
    val blendMode: String,
    val startDelaySeconds: Int,
    val outputPath: String?,
    val outputUri: String?,
    val framesFolderPath: String?,
    val savedRawFrameCount: Int,
    val status: String
)

object CaptureHistoryStore {

    private const val FILE_NAME = "startrails_history.json"
    private const val MAX_ENTRIES = 200
    private val lock = Any()

    fun loadAll(context: Context): List<CaptureHistoryEntry> = synchronized(lock) {
        val file = File(context.filesDir, FILE_NAME)
        if (!file.exists()) return emptyList()
        return try {
            val raw = file.readText()
            val arr = JSONArray(raw)
            val result = ArrayList<CaptureHistoryEntry>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                result.add(fromJson(obj))
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun add(context: Context, entry: CaptureHistoryEntry) = synchronized(lock) {
        val current = loadAll(context).toMutableList()
        current.removeAll { it.id == entry.id }
        current.add(0, entry)
        if (current.size > MAX_ENTRIES) {
            current.subList(MAX_ENTRIES, current.size).clear()
        }
        saveLocked(context, current)
    }

    fun delete(context: Context, id: String) = synchronized(lock) {
        val updated = loadAll(context).filterNot { it.id == id }
        saveLocked(context, updated)
    }

    fun clear(context: Context) = synchronized(lock) {
        saveLocked(context, emptyList())
    }

    private fun saveLocked(context: Context, entries: List<CaptureHistoryEntry>) {
        val arr = JSONArray()
        for (entry in entries) {
            arr.put(toJson(entry))
        }
        val target = File(context.filesDir, FILE_NAME)
        val tmp = File(context.filesDir, "$FILE_NAME.tmp")
        try {
            tmp.writeText(arr.toString(2))
            if (!tmp.renameTo(target)) {
                target.writeText(arr.toString(2))
                tmp.delete()
            }
        } catch (_: Exception) {
            tmp.delete()
        }
    }

    private fun toJson(e: CaptureHistoryEntry): JSONObject = JSONObject().apply {
        put("id", e.id)
        put("startedAtMs", e.startedAtMs)
        put("endedAtMs", e.endedAtMs)
        put("frameCount", e.frameCount)
        put("elapsedSeconds", e.elapsedSeconds)
        put("targetDurationMinutes", e.targetDurationMinutes)
        put("exposureSeconds", e.exposureSeconds)
        put("iso", e.iso)
        put("zoomRatio", e.zoomRatio.toDouble())
        put("lensLabel", e.lensLabel)
        put("focusDistance", e.focusDistance.toDouble())
        put("blendMode", e.blendMode)
        put("startDelaySeconds", e.startDelaySeconds)
        put("outputPath", e.outputPath ?: JSONObject.NULL)
        put("outputUri", e.outputUri ?: JSONObject.NULL)
        put("framesFolderPath", e.framesFolderPath ?: JSONObject.NULL)
        put("savedRawFrameCount", e.savedRawFrameCount)
        put("status", e.status)
    }

    private fun fromJson(o: JSONObject): CaptureHistoryEntry = CaptureHistoryEntry(
        id = o.optString("id", ""),
        startedAtMs = o.optLong("startedAtMs", 0L),
        endedAtMs = o.optLong("endedAtMs", 0L),
        frameCount = o.optInt("frameCount", 0),
        elapsedSeconds = o.optLong("elapsedSeconds", 0L),
        targetDurationMinutes = o.optInt("targetDurationMinutes", 0),
        exposureSeconds = o.optDouble("exposureSeconds", 15.0),
        iso = o.optInt("iso", 800),
        zoomRatio = o.optDouble("zoomRatio", 1.0).toFloat(),
        lensLabel = o.optString("lensLabel", "1x Main"),
        focusDistance = o.optDouble("focusDistance", 0.0).toFloat(),
        blendMode = o.optString("blendMode", BlendMode.LIGHTEN.label),
        startDelaySeconds = o.optInt("startDelaySeconds", 5),
        outputPath = o.optString("outputPath", "").takeIf { it.isNotEmpty() && !o.isNull("outputPath") },
        outputUri = o.optString("outputUri", "").takeIf { it.isNotEmpty() && !o.isNull("outputUri") },
        framesFolderPath = o.optString("framesFolderPath", "").takeIf { it.isNotEmpty() && !o.isNull("framesFolderPath") },
        savedRawFrameCount = o.optInt("savedRawFrameCount", 0),
        status = o.optString("status", "Saved")
    )
}
