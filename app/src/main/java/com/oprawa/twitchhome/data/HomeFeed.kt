package com.oprawa.twitchhome.data

import android.content.Context
import androidx.core.content.edit
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject

/** Optional rows may fail independently. Cancellation always belongs to the caller. */
internal suspend fun <T> optionalRows(load: suspend () -> List<T>): List<T> = try {
    load()
} catch (cancel: CancellationException) {
    throw cancel
} catch (_: Exception) {
    emptyList()
}

internal fun homeStreams(following: List<Channel>, recommendations: List<Channel>): List<Channel> =
    buildList {
        val seen = hashSetOf<String>()
        val topics = hashSetOf<String>()
        for (stream in following.filter { it.live }.take(12)) {
            if (seen.add(stream.id)) {
                add(stream)
                topics.add(stream.category)
            }
        }
        // Keep follows first. When several feeds cover one tournament, offer different games too.
        val more = recommendations.filter { it.live && seen.add(it.id) }
        val (fresh, rest) = more.partition { topics.add(it.category) }
        addAll(fresh)
        addAll(rest)
    }

internal const val HOME_VIDEOS_PER_CHANNEL = 5

internal suspend fun recentBroadcasts(
    channels: List<Channel>,
    load: suspend (String) -> List<Video>,
): List<Video> = recentChannelBroadcasts(channels) { load(it.login) }

internal suspend fun recentChannelBroadcasts(
    channels: List<Channel>,
    load: suspend (Channel) -> List<Video>,
): List<Video> = coroutineScope {
    val pages = channels.distinctBy { it.login }.take(4).map { channel ->
        async { optionalRows { load(channel) }.filter { it.kind == "vod" }.take(HOME_VIDEOS_PER_CHANNEL) }
    }.awaitAll()
    (0 until HOME_VIDEOS_PER_CHANNEL).flatMap { i -> pages.mapNotNull { it.getOrNull(i) } }.distinctBy { it.id }
}

/** No resolved media links or credentials. Public poster URLs are stripped of their query strings. */
internal class ContinueWatching(context: Context, identity: String) {
    private val storage = context.applicationContext.getSharedPreferences("continue_v1", Context.MODE_PRIVATE)
    private val key = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray()).joinToString("") { "%02x".format(it) }
    fun read(): List<Video> = ResumeCards.fromJson(storage.getString(key, null))
    fun update(video: Video, position: Long) {
        if (video.kind != "vod") return
        val rows = read().filterNot { it.id == video.id }
        val next = if (position > 0) listOf(video) + rows else rows
        storage.edit { putString(key, ResumeCards.toJson(next)) }
    }
}
internal object ResumeCards {
    private const val DEFAULT_LIMIT = 24

    fun toJson(rows: List<Video>, limit: Int = DEFAULT_LIMIT) = JSONArray().apply {
        rows.filter { it.kind == "vod" && HistoryPolicy.validId(it.id) }.distinctBy { it.id }.take(limit).forEach {
            put(JSONObject().put("id",it.id).put("title",it.title.take(300)).put("login",it.channelLogin)
                .put("duration",it.durationSeconds).put("image",it.imageUrl.substringBefore('?').substringBefore('#').take(1024)))
        }
    }.toString()
    fun fromJson(raw: String?, limit: Int = DEFAULT_LIMIT): List<Video> = runCatching {
        if(raw == null || raw.length > 100_000L * limit / DEFAULT_LIMIT) return emptyList()
        val json=JSONArray(raw)
        (0 until minOf(limit,json.length())).mapNotNull { index ->
            val item=json.optJSONObject(index) ?: return@mapNotNull null
            val id=item.optString("id")
            if(!HistoryPolicy.validId(id)) return@mapNotNull null
            Video(id,item.optString("title"),item.optString("image"),item.optInt("duration"),"vod",item.optString("login"))
        }
    }.getOrDefault(emptyList())
}
