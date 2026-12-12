package com.oprawa.twitchhome.data

import android.content.Context
import androidx.core.content.edit
import java.net.URI
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

/** Local pins only. Neither following on Twitch nor the current broadcast is persisted here. */
internal class FavoriteChannels(context: Context, identity: String) {
    private val storage = context.applicationContext.getSharedPreferences("favorite_channels_v1", Context.MODE_PRIVATE)
    private val key = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

    fun read(): List<Channel> = runCatching {
        val raw = storage.getString(key, null) ?: return emptyList()
        if (raw.length > 100_000) return emptyList()
        val rows = JSONArray(raw)
        val seen = hashSetOf<String>()
        buildList<Channel> {
            for (index in 0 until rows.length()) {
                if (size == LIMIT) break
                val row = rows.optJSONObject(index) ?: continue
                val id = row.opt("id") as? String ?: continue
                val login = row.opt("login") as? String ?: continue
                val saved = bookmark(id, login, row.opt("name") as? String, row.opt("avatarUrl") as? String)
                    ?: continue
                if (seen.add(id)) add(saved)
            }
        }
    }.getOrDefault(emptyList())

    fun add(channel: Channel): Boolean = synchronized(storageLock) {
        val pin = bookmark(channel.id, channel.login, channel.name, channel.avatarUrl) ?: return false
        val current = read()
        if (current.size >= LIMIT || current.any { it.id == pin.id }) return false
        save(listOf(pin) + current)
        true
    }

    fun remove(id: String) {
        synchronized(storageLock) {
            val current = read()
            if (current.any { it.id == id }) save(current.filterNot { it.id == id })
        }
    }

    private fun save(pins: List<Channel>) {
        if (pins.isEmpty()) {
            storage.edit { remove(key) }
            return
        }
        val json = JSONArray()
        pins.forEach { channel ->
            json.put(JSONObject().put("id", channel.id).put("login", channel.login)
                .put("name", channel.name).put("avatarUrl", channel.avatarUrl))
        }
        storage.edit { putString(key, json.toString()) }
    }

    private fun bookmark(id: String, login: String, name: String?, avatar: String?): Channel? {
        if (!HistoryPolicy.validId(id)) return null
        val normalized = ChannelWatchPolicy.normalize(login) ?: return null
        val image = avatar.orEmpty().substringBefore('?').substringBefore('#')
        val safeAvatar = image.takeIf { value ->
            value.length in 1..1024 && runCatching {
                val url = URI(value)
                url.scheme == "https" && !url.host.isNullOrEmpty() && url.rawUserInfo == null
            }.getOrDefault(false)
        }.orEmpty()
        return Channel(id, normalized, name.orEmpty().trim().take(100).ifBlank { normalized },
            "", "", "", live = false, avatarUrl = safeAvatar)
    }

    companion object {
        const val LIMIT = 30
        private val storageLock = Any()
    }
}

/** Match by stable account ID, never by login, which can later belong to another account. */
internal fun favoriteChannelsWithStatus(saved: List<Channel>, fresh: List<Channel>): List<Channel> {
    val byId = fresh.associateBy { it.id }
    return saved.map { pin ->
        val status = byId[pin.id]
        if (status == null) {
            Channel(pin.id, pin.login, pin.name.ifBlank { pin.login }, "", "", "", live = false, avatarUrl = pin.avatarUrl)
        } else {
            status.copy(
                login = status.login.ifBlank { pin.login },
                name = status.name.ifBlank { pin.name.ifBlank { pin.login } },
                avatarUrl = status.avatarUrl.ifBlank { pin.avatarUrl },
            )
        }
    }
}
