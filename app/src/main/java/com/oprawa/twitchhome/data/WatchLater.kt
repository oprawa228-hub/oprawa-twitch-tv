package com.oprawa.twitchhome.data

import android.content.Context
import androidx.core.content.edit
import java.security.MessageDigest

/** Explicit bookmarks stay separate from the automatic resume shelf and playback positions. */
internal class WatchLater(context: Context, identity: String) {
    private val storage = context.applicationContext.getSharedPreferences("watch_later_v1", Context.MODE_PRIVATE)
    private val key = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

    fun read(): List<Video> = ResumeCards.fromJson(storage.getString(key, null), LIMIT)

    /** Returns true for an addition. A full list still permits removals but never evicts a bookmark. */
    fun toggle(video: Video): Boolean = synchronized(storageLock) {
        if (video.kind != "vod" || !HistoryPolicy.validId(video.id)) return false
        val current = read()
        val adding = current.none { it.id == video.id }
        val updated = if (adding) {
            if (current.size >= LIMIT) return false
            // ResumeCards strips the query and fragment. Reject URLs containing credentials as well.
            val poster = video.imageUrl.substringBefore('?').substringBefore('#')
            val safe = video.copy(
                imageUrl = poster.takeIf { it.startsWith("https://") && '@' !in it.substringAfter("://").substringBefore('/') }.orEmpty(),
                channelLogin = video.channelLogin.takeIf { ChannelWatchPolicy.normalize(it) != null }.orEmpty(),
            )
            listOf(safe) + current
        } else {
            current.filterNot { it.id == video.id }
        }
        storage.edit {
            if (updated.isEmpty()) remove(key) else putString(key, ResumeCards.toJson(updated, LIMIT))
        }
        adding
    }

    companion object {
        const val LIMIT = 100
        private val storageLock = Any()
    }
}
