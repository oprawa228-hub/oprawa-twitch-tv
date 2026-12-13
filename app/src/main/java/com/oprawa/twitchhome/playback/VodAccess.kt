package com.oprawa.twitchhome.playback

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/** Do not expose server bodies or signed playlist URLs in UI state, logs or links. */
enum class VodAccess { RESTRICTED, REFRESH }

internal fun vodAccessFailure(mediaId: String, status: Int, body: ByteArray): VodAccess? {
    if (!mediaId.startsWith("vod:") || status !in setOf(401, 403)) return null
    // Twitch can return an object or an array of errors. A temporary URL rejection
    // must not be interpreted as a subscription requirement.
    if (status == 403 && body.size in 1..8192) {
        val json = runCatching { JSONTokener(body.decodeToString()).nextValue() }.getOrNull()
        val restricted = when (json) {
            is JSONObject -> isRestrictedManifest(json)
            is JSONArray -> (0 until json.length()).any { isRestrictedManifest(json.optJSONObject(it)) }
            else -> false
        }
        if (restricted) return VodAccess.RESTRICTED
    }
    return VodAccess.REFRESH
}

private fun isRestrictedManifest(error: JSONObject?): Boolean =
    listOf("error", "message").any {
        error?.optString(it)?.trim()?.equals("Manifest is restricted", ignoreCase = true) == true
    }

internal fun shouldRefreshVod(access: VodAccess?, attempt: Int) =
    access == VodAccess.REFRESH && attempt == 0

internal fun publicVodUrl(id: String): String? =
    id.takeIf { it.length in 1..20 && it.all { c -> c in '0'..'9' } }?.let { "https://www.twitch.tv/videos/$it" }
