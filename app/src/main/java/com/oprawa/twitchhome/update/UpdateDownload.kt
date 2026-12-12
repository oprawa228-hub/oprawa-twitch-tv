package com.oprawa.twitchhome.update

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okio.ByteString.Companion.toByteString

internal class UntrustedUpdate : IOException()

internal object UpdateDownload {
    private const val MAX_APK = 64L * 1024 * 1024
    private const val MAX_CHECKSUM = 256L
    private val tagPattern = Regex("""v?(?:0|[1-9][0-9]{0,8})(?:\.(?:0|[1-9][0-9]{0,8})){2}""")
    private val hex = Regex("[a-fA-F0-9]{64}")
    private val assetHosts = setOf("release-assets.githubusercontent.com", "objects.githubusercontent.com",
        "github-releases.githubusercontent.com")

    // Use a dedicated client. No Twitch headers, cookies, or implicit redirects.
    internal val client = OkHttpClient.Builder()
        .callTimeout(3, TimeUnit.MINUTES)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .addInterceptor { chain ->
            var request = chain.request()
            for (redirects in 0..3) {
                val response = chain.proceed(request)
                if (!response.isRedirect) return@addInterceptor response
                val target = response.use {
                    val location = it.header("Location") ?: throw UntrustedUpdate()
                    request.url.resolve(location) ?: throw UntrustedUpdate()
                }
                if (redirects == 3 || !target.isHttps || target.port != 443 ||
                    target.host !in assetHosts || target.username.isNotEmpty() ||
                    target.password.isNotEmpty() || target.fragment != null
                ) throw UntrustedUpdate()
                request = request.newBuilder().url(target).build()
            }
            throw UntrustedUpdate()
        }.build()

    suspend fun fetch(
        release: ReleaseCheck.Published, directory: File, progress: (bytes: Long, total: Long?) -> Unit,
    ): File = fetch(client, release, directory, progress)

    internal suspend fun fetch(
        calls: Call.Factory, release: ReleaseCheck.Published, directory: File, progress: (Long, Long?) -> Unit,
    ): File {
        val tag = release.tag
        if (release.status != VersionStatus.UPDATE_AVAILABLE || !tagPattern.matches(tag)) throw UntrustedUpdate()
        val version = tag.removePrefix("v")
        val name = "Twitch-Oprawa-TV-$version.apk"
        val url = "https://github.com/$RELEASE_REPOSITORY/releases/download/$tag/$name"
        val expected = calls.readAsset("$url.sha256", MAX_CHECKSUM) { body, _ ->
            val source = body.source()
            if (source.request(MAX_CHECKSUM + 1)) throw UntrustedUpdate()
            val bytes = source.readByteArray()
            if (body.contentLength() >= 0 && bytes.size.toLong() != body.contentLength()) throw UntrustedUpdate()
            val text = bytes.toString(Charsets.US_ASCII)
            val line = if (text.endsWith("\r\n")) text.dropLast(2) else text.removeSuffix("\n")
            val hash = line.take(64)
            if (!hex.matches(hash) || line != "$hash  $name") throw UntrustedUpdate()
            hash.lowercase()
        }
        // Only hand ownership to the installer after the stream has closed and its digest matches.
        return calls.readAsset<File>(url, MAX_APK, discard = { it.delete() }) { body, call ->
            if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) throw IOException()
            val apk = File.createTempFile("twitch-$version-", ".apk", directory)
            try {
                val digest = MessageDigest.getInstance("SHA-256")
                val total = body.contentLength().takeIf { it > 0 }
                val input = body.byteStream()
                val buffer = ByteArray(32 * 1024)
                var count = 0L
                var lastProgress = System.nanoTime()
                progress(0, total)
                apk.outputStream().use { output ->
                    while (!call.isCanceled()) {
                        val n = input.read(buffer)
                        if (n == -1) break
                        count += n
                        if (count > (total ?: MAX_APK)) throw UntrustedUpdate()
                        digest.update(buffer, 0, n)
                        output.write(buffer, 0, n)
                        val now = System.nanoTime()
                        if (now - lastProgress >= 150_000_000L && count != total) {
                            progress(count, total)
                            lastProgress = now
                        }
                    }
                }
                if (call.isCanceled()) throw IOException()
                if (count == 0L || (total != null && count != total) ||
                    digest.digest().toByteString().hex() != expected
                ) throw UntrustedUpdate()
                progress(count, total)
                apk
            } catch (failure: Throwable) {
                apk.delete()
                throw failure
            }
        }
    }

    private suspend fun <T> Call.Factory.readAsset(
        url: String, limit: Long, discard: (T) -> Unit = {}, read: (ResponseBody, Call) -> T,
    ): T = suspendCancellableCoroutine { continuation ->
        val call = newCall(Request.Builder().url(url).header("User-Agent", "OprawaTwitchTV")
            .header("Accept-Encoding", "identity").build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)

            override fun onResponse(call: Call, response: Response) {
                try {
                    val value = response.use {
                        if (it.code != 200 || call.isCanceled()) throw IOException()
                        val body = it.body ?: throw UntrustedUpdate()
                        if (body.contentLength() !in 1..limit && body.contentLength() != -1L) throw UntrustedUpdate()
                        read(body, call)
                    }
                    continuation.resume(value) { _, undelivered, _ -> discard(undelivered) }
                } catch (e: Exception) {
                    continuation.resumeWithException(if (e is IOException) e else IOException(e))
                }
            }
        })
    }
}
