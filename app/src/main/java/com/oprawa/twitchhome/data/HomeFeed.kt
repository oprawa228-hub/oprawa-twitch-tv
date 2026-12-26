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
    private var lastRaw: String? = null
    private var cached = emptyList<Video>()

    @Synchronized fun read(): List<Video> {
        val raw = runCatching { storage.getString(key, null) }.getOrNull()
        if (raw != lastRaw) {
            cached = ResumeCards.fromJson(raw)
            lastRaw = raw
        }
        return cached
    }

    @Synchronized
    fun update(video: Video, position: Long) {
        if (video.kind != "vod" || !HistoryPolicy.validId(video.id)) return
        val current = read()
        val card = ResumeCards.safe(video)
        // The player updates its timestamp periodically. The poster list does
        // not change with that timestamp, so avoid serializing it every 15 s.
        if (position > 0 && current.firstOrNull() == card) return
        val rows = current.filterNot { it.id == video.id }
        if (position <= 0 && rows.size == current.size) return
        val next = if (position > 0) listOf(card) + rows else rows
        storage.edit { putString(key, ResumeCards.toJson(next)) }
    }
}
internal object ResumeCards {
    private const val DEFAULT_LIMIT = HistoryPolicy.LIMIT

    fun safe(video: Video): Video {
        val poster = video.imageUrl.substringBefore('?').substringBefore('#').take(1024)
        val image = poster.takeIf { it.startsWith("https://") &&
            '@' !in it.substringAfter("://").substringBefore('/') }.orEmpty()
        val login = video.channelLogin.takeIf { ChannelWatchPolicy.normalize(it) != null }.orEmpty()
        return Video(video.id, video.title.take(300), image, video.durationSeconds.coerceAtLeast(0), "vod", login)
    }

    fun toJson(rows: List<Video>, limit: Int = DEFAULT_LIMIT) = JSONArray().apply {
        rows.asSequence().filter { it.kind == "vod" && HistoryPolicy.validId(it.id) }
            .distinctBy { it.id }.take(limit).map(::safe).forEach {
            put(JSONObject().put("id",it.id).put("title",it.title).put("login",it.channelLogin)
                .put("duration",it.durationSeconds).put("image",it.imageUrl))
        }
    }.toString()
    fun fromJson(raw: String?, limit: Int = DEFAULT_LIMIT): List<Video> = runCatching {
        if (limit !in 1..100 || raw == null || raw.length > 4_200L * limit) return emptyList()
        val json=JSONArray(raw)
        (0 until minOf(limit,json.length())).mapNotNull { index ->
            val item=json.optJSONObject(index) ?: return@mapNotNull null
            val id=item.optString("id")
            if(!HistoryPolicy.validId(id)) return@mapNotNull null
            safe(Video(id,item.optString("title"),item.optString("image"),item.optInt("duration"),"vod",item.optString("login")))
        }.distinctBy { it.id }
    }.getOrDefault(emptyList())
}
