package com.oprawa.twitchhome.data

import android.content.Context
import androidx.core.content.edit
import java.security.MessageDigest
import java.text.Normalizer
import org.json.JSONArray

/** Search history is local to one viewer. Only explicitly submitted terms belong here. */
internal class RecentSearches(context: Context, identity: String) {
    private val storage = context.applicationContext.getSharedPreferences("recent_searches_v1", Context.MODE_PRIVATE)
    private val key = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

    fun read(): List<String> = runCatching {
        val raw = storage.getString(key, null) ?: return emptyList()
        if (raw.length > 12_288) return emptyList()
        val history = JSONArray(raw)
        buildList<String> {
            for (index in 0 until history.length()) {
                if (size == LIMIT) break
                val term = normalize(history.opt(index) as? String ?: continue)
                if (term.isNotEmpty() && none { it.equals(term, ignoreCase = true) }) add(term)
            }
        }
    }.getOrDefault(emptyList())

    fun add(term: String) {
        val query = normalize(term)
        if (query.isEmpty()) return
        synchronized(storageLock) {
            val current = read()
            if (current.firstOrNull() == query) return
            save((listOf(query) + current.filterNot { it.equals(query, ignoreCase = true) }).take(LIMIT))
        }
    }

    fun remove(term: String) {
        val query = normalize(term)
        if (query.isEmpty()) return
        synchronized(storageLock) {
            val current = read()
            val remaining = current.filterNot { it.equals(query, ignoreCase = true) }
            if (remaining.size != current.size) save(remaining)
        }
    }

    fun clear() {
        synchronized(storageLock) { save(emptyList()) }
    }

    private fun save(terms: List<String>) {
        storage.edit {
            if (terms.isEmpty()) remove(key) else putString(key, JSONArray(terms).toString())
        }
    }

    companion object {
        const val LIMIT = 8
        private const val MAX_CODE_POINTS = 100
        private val storageLock = Any()

        /** Limit the normalized query in Unicode code points, never splitting a surrogate pair. */
        fun normalize(term: String): String {
            val text = Normalizer.normalize(term, Normalizer.Form.NFC)
            val result = StringBuilder()
            var index = 0
            var count = 0
            var space = false
            while (index < text.length && count < MAX_CODE_POINTS) {
                val point = Character.codePointAt(text, index)
                index += Character.charCount(point)
                if (Character.isWhitespace(point) || Character.isSpaceChar(point) || point == 0x85) {
                    space = count > 0
                    continue
                }
                if (point in 0xD800..0xDFFF || Character.isISOControl(point)) continue
                if (space) {
                    if (count + 1 == MAX_CODE_POINTS) break
                    result.append(' ')
                    count++
                    space = false
                }
                result.appendCodePoint(point)
                count++
            }
            return result.toString()
        }
    }
}
