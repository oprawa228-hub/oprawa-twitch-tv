package com.oprawa.twitchhome.update

import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.ByteString.Companion.toByteString
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UpdateDownloadTest {
    @get:Rule val folder = TemporaryFolder()
    private val release = ReleaseCheck.Published("v1.4.0", VersionStatus.UPDATE_AVAILABLE)
    private val name = "Twitch-Oprawa-TV-1.4.0.apk"
    private val url = "https://github.com/oprawa228-hub/oprawa-twitch-tv/releases/download/v1.4.0/$name"
    private val data = "example APK".toByteArray()
    private val hash = MessageDigest.getInstance("SHA-256").digest(data).toByteString().hex()
    private val checksum = "$hash  $name\r\n"

    // Insert a terminal interceptor after the real redirect policy. No sockets or DNS are used.
    private fun client(answer: (Request) -> Response): OkHttpClient =
        UpdateDownload.client.newBuilder().addInterceptor { answer(it.request()) }.build()

    private fun Request.reply(
        bytes: ByteArray = data, length: Long = bytes.size.toLong(), code: Int = 200, location: String? = null,
    ) = Response.Builder().request(this).protocol(Protocol.HTTP_1_1).code(code).message("fixture")
        .apply { if (location != null) header("Location", location) }
        .body(object : ResponseBody() {
            private val source = Buffer().write(bytes)
            override fun contentType() = null
            override fun contentLength() = length
            override fun source() = source
        }).build()

    private fun Request.sum() = reply(checksum.toByteArray())
    private fun fetch(http: Call.Factory, candidate: ReleaseCheck.Published = release) = runBlocking {
        UpdateDownload.fetch(http, candidate, folder.root) { _, _ -> }
    }

    @Test fun resolvesBothVersionedAssetsAndAcceptsOnlyMatchingBytes() {
        val seen = mutableListOf<Request>()
        val cdn = "https://release-assets.githubusercontent.com/github-production-release-asset/1/asset"
        val http = client { r ->
            seen += r
            when (r.url.toString()) {
                "$url.sha256" -> r.sum()
                url -> r.reply(code = 302, location = cdn)
                else -> r.reply()
            }
        }
        val events = mutableListOf<Pair<Long, Long?>>()
        val first = runBlocking { UpdateDownload.fetch(http, release, folder.root) { n, total -> events += n to total } }
        assertEquals(listOf("$url.sha256", url, cdn), seen.map { it.url.toString() })
        assertTrue(seen.all { it.headers.names() == setOf("User-Agent", "Accept-Encoding") })
        assertEquals(0L to data.size.toLong(), events.first())
        assertEquals(data.size.toLong() to data.size.toLong(), events.last())
        assertEquals("apk", first.extension)
        assertArrayEquals(data, first.readBytes())
        assertNotEquals(first, fetch(http))
    }

    @Test fun invalidTagAndNonUpgradeNeverStartARequest() {
        val http = object : Call.Factory {
            override fun newCall(request: Request): Call = throw AssertionError("Unexpected call")
        }
        for (tag in listOf("v01.4.0", "v1.4.0-beta", "v1.4.0?x", "v1.4.0/../", "v1.4", "v1.4.0\n")) {
            assertThrows(UntrustedUpdate::class.java) { fetch(http, release.copy(tag = tag)) }
        }
        for (status in listOf(VersionStatus.CURRENT, VersionStatus.LOCAL_AHEAD)) {
            assertThrows(UntrustedUpdate::class.java) { fetch(http, release.copy(status = status)) }
        }
    }

    @Test fun blocksUntrustedRedirectsAndRedirectLoops() {
        val host = "release-assets.githubusercontent.com"
        for (location in listOf("https://$host.example.com/", "http://$host/", "https://$host:8443/",
            "https://user@$host/", "https://github.com/elsewhere", "https://$host/loop")) {
            var requests = 0
            val http = client { requests++; it.reply(code = 302, location = location) }
            assertThrows(UntrustedUpdate::class.java) { fetch(http) }
            assertEquals(if (location.endsWith("/loop")) 4 else 1, requests)
        }
    }

    @Test fun requiresExactlyOneBoundedChecksumForThisApk() {
        for (line in listOf("$hash  other.apk", "$hash", checksum + checksum, "X".repeat(256) + checksum,
            "g".repeat(64) + "  $name", "$hash  $name ")) {
            var requests = 0
            val http = client { requests++; it.reply(line.toByteArray(), length = -1) }
            assertThrows(UntrustedUpdate::class.java) { fetch(http) }
            assertEquals(1, requests)
        }
        assertEquals(0, folder.root.listFiles()!!.size)
    }

    @Test fun missingLengthStillRequiresCorrectHash() {
        val http = client { if (it.url.toString() == url) it.reply(length = -1) else it.sum() }
        val sizes = mutableListOf<Long?>()
        val file = runBlocking { UpdateDownload.fetch(http, release, folder.root) { _, size -> sizes += size } }
        assertTrue(sizes.isNotEmpty() && sizes.all { it == null })
        assertArrayEquals(data, file.readBytes())
    }

    @Test fun invalidLengthCorruptBytesAndPartialResponsesNeverLeaveAnApk() {
        val bad: List<(Request) -> Response> = listOf(
            { it.reply(length = 0) }, { it.reply(length = 1) }, { it.reply(length = data.size + 1L) },
            { it.reply(length = 64L * 1024 * 1024 + 1) }, { it.reply(ByteArray(data.size)) },
            { it.reply(length = -1, bytes = byteArrayOf()) }, { it.reply(code = 206) }, { it.reply(code = 404) },
        )
        for (reply in bad) {
            val http = client { if (it.url.toString() == url) reply(it) else it.sum() }
            assertThrows(IOException::class.java) { fetch(http) }
            assertEquals(0, folder.root.listFiles()!!.size)
        }
    }

    @Test fun cancelClosesActiveCallAndRemovesPartialFile() = runBlocking {
        val started = CountDownLatch(1)
        val unblock = CountDownLatch(1)
        val done = CountDownLatch(1)
        lateinit var active: Call
        val http = UpdateDownload.client.newBuilder().dispatcher(Dispatcher()).addInterceptor { chain ->
            active = chain.call()
            val request = chain.request()
            if (request.url.toString() == url) request.reply() else request.sum()
        }.build()
        val job = async(Dispatchers.IO) {
            UpdateDownload.fetch(http, release, folder.root) { _, _ ->
                http.dispatcher.idleCallback = Runnable { done.countDown() }
                started.countDown()
                unblock.await(5, TimeUnit.SECONDS)
            }
        }
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS))
            job.cancelAndJoin()
            assertTrue(active.isCanceled())
        } finally {
            unblock.countDown()
        }
        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertEquals(0, folder.root.listFiles()!!.size)
    }
}
