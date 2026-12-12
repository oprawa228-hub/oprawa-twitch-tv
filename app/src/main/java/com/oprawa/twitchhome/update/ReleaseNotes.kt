package com.oprawa.twitchhome.update

import android.content.Context
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

internal const val NOTES_FILE = "whats-new.txt"

internal fun parseReleaseNotes(text: String): List<String>? {
    if (text.length > 4096) return null
    val rows = text.trim().lines().map { it.trim() }.filter { it.isNotEmpty() }
    return rows.takeIf { it.size in 1..5 && it.all { line ->
        line.length <= 145 && !line.contains("://") &&
            line.none { c -> c.isISOControl() || c in "<>\uFFFD" || c.category == CharCategory.FORMAT }
    } }
}

private val http by lazy {
    OkHttpClient.Builder().callTimeout(8, TimeUnit.SECONDS).followRedirects(false).build()
}

internal suspend fun releaseNotes(context: Context, installed: String, tag: String?): List<String>? =
    withContext(Dispatchers.IO) {
        try {
            if (tag == null) return@withContext context.assets.open(NOTES_FILE).bufferedReader().use {
                parseReleaseNotes(it.readText())
            }
            val release = cachedUpdate(tag, installed) ?: return@withContext null
            val url = "https://raw.githubusercontent.com/$RELEASE_REPOSITORY/${release.tag}/app/src/main/assets/$NOTES_FILE"
            http.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (response.code != 200) return@use null
                val source = response.body?.source() ?: return@use null
                if (source.request(4097L)) null else parseReleaseNotes(source.readUtf8())
            }
        } catch (_: IOException) { null }
    }
