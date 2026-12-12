package com.oprawa.twitchhome.data

import java.net.URI
import org.json.JSONArray

internal fun profileImage(value: String?): String {
    val url = value?.trim().orEmpty()
    if (url.isEmpty()) return ""
    return url.takeIf {
        runCatching {
            val uri = URI(it)
            uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrEmpty() && uri.rawUserInfo == null
        }.getOrDefault(false)
    }.orEmpty()
}

/** Reuse only artwork for the same broadcaster. A stale snapshot never supplies live status or login. */
internal fun channelsWithAvatars(channels: List<Channel>, fallback: List<Channel>): List<Channel> {
    if (channels.isEmpty()) return channels
    val wanted = hashSetOf<String>()
    val normalized = channels.map { channel ->
        val url = profileImage(channel.avatarUrl)
        if (url.isEmpty() && channel.id.isNotBlank() && channel.id != channel.login) wanted.add(channel.id)
        if (url == channel.avatarUrl) channel else channel.copy(avatarUrl = url)
    }
    if (wanted.isEmpty() || fallback.isEmpty()) return normalized
    val images = mutableMapOf<String, String>()
    for (row in fallback) {
        if (row.id !in wanted || row.id == row.login) continue
        val url = profileImage(row.avatarUrl)
        if (url.isEmpty()) continue
        images[row.id] = url
        wanted.remove(row.id)
        if (wanted.isEmpty()) break
    }
    if (images.isEmpty()) return normalized
    return normalized.map { channel ->
        val image = images[channel.id]
        if (image != null && channel.avatarUrl.isEmpty() && channel.id != channel.login) channel.copy(avatarUrl = image)
        else channel
    }
}

/** Owned by TwitchAuth's mutex. A partial /users response should neither erase a good
 * image nor trigger another identical batch on every foreground refresh. */
internal class ProfileImageCache {
    private data class Entry(val url: String, val refreshAt: Long)
    private val entries = linkedMapOf<String, Entry>()
    private var generation: Long? = null

    fun missing(ids: List<String>, epoch: Long, now: Long): List<String> {
        if (generation != epoch) {
            generation = epoch
            entries.clear()
        }
        return ids.distinct().filter { it.isNotBlank() && now >= (entries[it]?.refreshAt ?: 0L) }
    }

    fun update(batch: List<String>, rows: JSONArray, now: Long) {
        val pending = batch.toMutableSet()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val id = row.opt("id") as? String ?: continue
            if (id !in pending) continue
            val url = profileImage(row.opt("profile_image_url") as? String)
            if (url.isEmpty()) continue
            entries[id] = Entry(url, now + 6 * 60 * 60_000L)
            pending.remove(id)
        }
        for (id in pending) entries[id] = Entry(entries[id]?.url.orEmpty(), now + 2 * 60_000L)
        while (entries.size > 2_000) entries.remove(entries.keys.first())
    }

    fun attach(channels: List<Channel>): List<Channel> = channels.map { channel ->
        val url = profileImage(channel.avatarUrl).ifEmpty { entries[channel.id]?.url.orEmpty() }
        if (url == channel.avatarUrl) channel else channel.copy(avatarUrl = url)
    }
}
