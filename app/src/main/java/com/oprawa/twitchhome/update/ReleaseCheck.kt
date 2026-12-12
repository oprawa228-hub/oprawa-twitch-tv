package com.oprawa.twitchhome.update

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

internal const val RELEASE_REPOSITORY = "oprawa228-hub/oprawa-twitch-tv"
private const val RELEASES = "https://github.com/$RELEASE_REPOSITORY/releases"
private const val TAG_URL = "$RELEASES/tag/"
private val versionPattern = Regex("""(?:0|[1-9]\d{0,8})(?:\.(?:0|[1-9]\d{0,8})){2}""")

internal enum class VersionStatus { UPDATE_AVAILABLE, CURRENT, LOCAL_AHEAD }

internal sealed interface ReleaseCheck {
    data class Published(val tag: String, val status: VersionStatus) : ReleaseCheck {
        val pageUrl get() = "$RELEASES/tag/$tag"
    }
    enum class Failure : ReleaseCheck { CONNECTION, NO_RELEASE, RATE_LIMIT, SERVICE, INVALID }
}

private fun versionParts(number: String): List<Int>? =
    if (versionPattern.matches(number)) number.split('.').map(String::toInt) else null

// Use GitHub's public "latest" permalink, without following a redirect or loading the page.
internal fun parseLatestRelease(code: Int, location: String?, installed: String): ReleaseCheck {
    val invalid = ReleaseCheck.Failure.INVALID
    when (code) {
        301, 302, 303, 307, 308 -> Unit
        404 -> return ReleaseCheck.Failure.NO_RELEASE
        403, 429 -> return ReleaseCheck.Failure.RATE_LIMIT
        else -> return ReleaseCheck.Failure.SERVICE
    }
    if (location == RELEASES || location == "$RELEASES/") return ReleaseCheck.Failure.NO_RELEASE
    if (location == null || !location.startsWith(TAG_URL)) return invalid
    val tag = location.removePrefix(TAG_URL)
    val remote = versionParts(tag.removePrefix("v")) ?: return invalid
    val local = versionParts(installed.removeSuffix("-dev")) ?: return invalid
    val firstDifference = remote.indices.firstOrNull { remote[it] != local[it] }
    val status = when {
        firstDifference == null -> VersionStatus.CURRENT
        remote[firstDifference] > local[firstDifference] -> VersionStatus.UPDATE_AVAILABLE
        else -> VersionStatus.LOCAL_AHEAD
    }
    return ReleaseCheck.Published(tag, status)
}

internal fun cachedUpdate(tag: String?, installed: String): ReleaseCheck.Published? =
    (parseLatestRelease(302, TAG_URL + tag, installed) as? ReleaseCheck.Published)
        ?.takeIf { it.status == VersionStatus.UPDATE_AVAILABLE }

/** Unauthenticated check. No Twitch client, cookies, credentials or automatic downloads. */
internal object ReleaseChecker {
    private val http = OkHttpClient.Builder()
        .callTimeout(12, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    suspend fun check(installed: String): ReleaseCheck = suspendCancellableCoroutine { continuation ->
        val request = Request.Builder()
            .url("$RELEASES/latest")
            .head()
            .header("User-Agent", "OprawaTwitchTV")
            .build()
        val call = http.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resume(ReleaseCheck.Failure.CONNECTION)
            }

            override fun onResponse(call: Call, response: Response) {
                val result = response.use { parseLatestRelease(it.code, it.header("Location"), installed) }
                continuation.resume(result)
            }
        })
    }
}
