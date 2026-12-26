package com.oprawa.twitchhome.data

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject

/** Bounded resume positions. IDs only; source URLs and tokens never enter storage. */
class PlaybackHistory(context: Context, identity: String = "guest") {
    private val prefs = context.applicationContext.getSharedPreferences("playback_history_v1_" + java.security.MessageDigest.getInstance("SHA-256").digest(identity.toByteArray()).joinToString("") { "%02x".format(it) }, Context.MODE_PRIVATE)
    private var entries = load()

    @Synchronized fun read(kind: String, id: String): Long =
        entries.lastOrNull { it.kind == kind && it.id == id }?.positionMs ?: 0L

    @Synchronized internal fun vodPositions(): Map<String, Long> =
        entries.filter { it.kind == "vod" }.associate { it.id to it.positionMs }

    @Synchronized fun save(kind: String, id: String, positionMs: Long) {
        val updated = HistoryPolicy.save(entries, kind, id, positionMs)
        if (updated == entries) return
        entries = updated
        val json = JSONArray().apply {
            entries.forEach { put(JSONObject().put("kind", it.kind).put("id", it.id).put("positionMs", it.positionMs)) }
        }
        prefs.edit { putString("positions", json.toString()) }
    }

    @Synchronized fun readSpeed(id: String): Float =
        if (HistoryPolicy.validId(id)) VodPlaybackSpeed.sanitize(
            runCatching { prefs.getFloat("vod_speed_$id", 1f) }.getOrDefault(1f)
        ) else 1f

    @Synchronized fun saveSpeed(id: String, speed: Float) {
        if (!HistoryPolicy.validId(id) || speed !in VodPlaybackSpeed.options) return
        prefs.edit {
            if (speed == 1f) remove("vod_speed_$id") else putFloat("vod_speed_$id", speed)
        }
    }

    private fun load(): List<PlaybackPosition> = runCatching {
        val raw = prefs.getString("positions", "[]").orEmpty()
        if (raw.length > 64_000) return@runCatching emptyList()
        val json = JSONArray(raw)
        val result = linkedMapOf<Pair<String, String>, PlaybackPosition>()
        for (index in 0 until json.length()) {
            val entry = json.optJSONObject(index) ?: continue
            val id = entry.optString("id")
            val kind = entry.optString("kind")
            if (kind != "vod" && kind != "clip" || !HistoryPolicy.validId(id)) continue
            val key = kind to id
            result.remove(key)
            val position = entry.optLong("positionMs", 0)
            if (position > 0) result[key] = PlaybackPosition(kind, id, position)
            if (result.size > HistoryPolicy.LIMIT) result.remove(result.keys.first())
        }
        result.values.toList()
    }.getOrDefault(emptyList())
}

internal data class PlaybackPosition(val kind: String, val id: String, val positionMs: Long)

internal object HistoryPolicy {
    const val LIMIT = 100
    private val identifier = Regex("[A-Za-z0-9_-]{1,200}")

    fun validId(id: String): Boolean = identifier.matches(id)

    fun save(current: List<PlaybackPosition>, kind: String, id: String, positionMs: Long): List<PlaybackPosition> {
        if (kind !in setOf("vod", "clip") || !validId(id)) return current
        val remaining = current.filterNot { it.kind == kind && it.id == id }
        return if (positionMs <= 0) remaining else (remaining + PlaybackPosition(kind, id, positionMs)).takeLast(LIMIT)
    }
}


internal object VodPlaybackSpeed {
    val options = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
    fun sanitize(speed: Float): Float = speed.takeIf { it in options } ?: 1f
    fun label(speed: Float): String = speed.toString().removeSuffix(".0") + "×"
}
