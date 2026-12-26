package com.oprawa.twitchhome.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class LiveSourceResolverTest {
    private val master = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=2000000\nvariant.m3u8\n".toByteArray()

    @Test fun `validated preview transfers only its own index and one normal retry starts fresh`() = runTest {
        val f = Fixture()
        val preview = f.resolver.preview("kai")
        val network = preview.begin()
        assertNull(network.index)
        preview.loaded(network.id, master)
        val player = f.resolver.play("kai")
        assertSame(preview, player)
        assertArrayEquals(master, player.begin().index)
        assertNull(player.begin().index)
        assertFalse(preview.toString().contains(preview.url))
    }

    @Test fun `one recent displayed timestamp is only transferred alongside a validated preview index`() = runTest {
        val f = Fixture()
        val initial = f.resolver.preview("kai")
        initial.loaded(initial.begin().id, master)
        initial.rememberPreviewTime(8000)
        assertNull(initial.takePreviewTime())
        val transferred = f.resolver.play("kai")
        assertArrayEquals(master, transferred.begin().index)
        assertEquals(8000L, transferred.takePreviewTime())
        assertNull(transferred.takePreviewTime())
        transferred.rememberPreviewTime(9000)
        transferred.offer()
        assertNotNull(transferred.begin().index)
        assertNull(transferred.takePreviewTime())
    }

    @Test fun `expired discarded and uncached previews cannot advance program video`() {
        var now = 0L
        val source = LiveSource("one") { now }
        source.rememberPreviewTime(12000)
        source.offer(fromPreview = true)
        val missing = source.begin()
        assertNull(source.takePreviewTime())
        source.loaded(missing.id, master)
        source.rememberPreviewTime(8000)
        source.offer(fromPreview = true)
        source.begin()
        now += 5001
        assertNull(source.takePreviewTime())
        source.rememberPreviewTime(10000)
        source.offer(fromPreview = true)
        source.begin()
        source.discard()
        assertNull(source.takePreviewTime())
    }

    @Test fun `one minute of inactivity expires a suspended index without retaining a stale address`() {
        var time = 10L
        val source = LiveSource("one") { time }
        source.loaded(source.begin().id, master)
        source.offer()
        time += 59_999
        assertArrayEquals(master, source.begin().index)
        source.offer()
        time += 60_001
        assertNull(source.begin().index)
        source.offer()
        assertNull(source.begin().index)
    }

    @Test fun `late or revoked load cannot replace an active index`() {
        val source = LiveSource("one") { 0 }
        val first = source.begin()
        val second = source.begin()
        source.loaded(second.id, master)
        source.loaded(first.id, master + "old".toByteArray())
        source.offer()
        assertArrayEquals(master, source.begin().index)
        val next = source.begin()
        source.discard()
        source.loaded(next.id, master)
        source.offer()
        assertNull(source.begin().index)
    }

    @Test fun `never hand off media playlists malformed indexes or oversized replies`() {
        val source = LiveSource("one") { 0 }
        for (invalid in listOf("#EXTM3U\n#EXTINF:2,live\npart.ts".toByteArray(),
            "error".toByteArray(), master + "\n#EXT-X-TARGETDURATION:5".toByteArray(),
            master + "\n#EXTINF:2,".toByteArray(), master + ByteArray(LiveSource.MAX_MASTER_BYTES))) {
            source.loaded(source.begin().id, invalid)
            source.offer()
            assertNull(source.begin().index)
        }
    }

    @Test fun `account change and clear revoke a loaded preview even if entry URLs match`() = runTest {
        var account = "one"
        val resolver = LiveSourceResolver(session = { account }, guest = { "same" },
            authenticated = { _, _ -> "same" })
        val previous = resolver.preview("kai")
        previous.loaded(previous.begin().id, master)
        account = "two"
        val other = resolver.play("kai")
        assertNotSame(previous, other)
        assertNull(other.begin().index)
        val current = resolver.preview("kai")
        current.loaded(current.begin().id, master)
        resolver.clear()
        current.offer()
        assertNull(current.begin().index)
    }

    @Test fun `preview and fullscreen keep the account and consume the same source once`() = runTest {
        val f = Fixture()
        assertEquals("account:a:kai:1", f.resolver.preview("kai").url)
        assertEquals("account:a:kai:1", f.resolver.play("kai").url)
        assertEquals(1, f.calls)
        assertEquals("account:a:kai:2", f.resolver.play("kai").url)
        assertEquals(0, f.guestCalls)
    }

    @Test fun `different channel account or expired preview requires fresh source`() = runTest {
        val f = Fixture()
        f.resolver.preview("kai")
        assertEquals("account:a:other:2", f.resolver.play("other").url)
        f.resolver.preview("kai")
        f.account = "b"
        assertEquals("account:b:kai:4", f.resolver.play("kai").url)
        f.resolver.preview("kai")
        f.now += 60_001
        assertEquals("account:b:kai:6", f.resolver.play("kai").url)
    }

    @Test fun `logout cannot hand an account source to guest playback`() = runTest {
        val f = Fixture()
        f.resolver.preview("kai")
        f.account = null
        assertEquals("guest:kai:2", f.resolver.play("kai").url)
        assertEquals(1, f.guestCalls)
    }

    @Test fun `retry ignores preview and clear invalidates it`() = runTest {
        val f = Fixture()
        f.resolver.preview("kai")
        assertEquals("account:a:kai:2", f.resolver.play("kai", allowPreview = false).url)
        f.resolver.preview("kai")
        f.resolver.clear()
        assertEquals("account:a:kai:4", f.resolver.play("kai").url)
    }

    @Test fun `account failure never falls back to guest or cached source`() = runTest {
        val f = Fixture()
        f.resolver.preview("kai")
        f.failSession = true
        assertTrue(runCatching { f.resolver.play("kai") }.isFailure)
        assertEquals(0, f.guestCalls)
        f.failSession = false
        assertEquals("account:a:kai:2", f.resolver.play("kai").url)
    }

    @Test fun `late preview cannot replace a newer preview or resurrect a consumed handoff`() = runTest {
        val firstStarted = CompletableDeferred<Unit>()
        val finishFirst = CompletableDeferred<Unit>()
        var calls = 0
        val resolver = LiveSourceResolver(session = { "a" }, guest = { error("Unexpected guest") },
            authenticated = { login, _ ->
                val call = ++calls
                if (call == 1) { firstStarted.complete(Unit); finishFirst.await() }
                "$login:$call"
            }, nowMs = { 0L })
        val first = async { resolver.preview("old") }
        firstStarted.await()
        assertEquals("new:2", resolver.preview("new").url)
        finishFirst.complete(Unit)
        first.await()
        assertEquals("new:2", resolver.play("new").url)
        assertEquals(2, calls)
        assertEquals("old:3", resolver.play("old").url)
    }

    @Test fun `failed authenticated request remains an error`() = runTest {
        var guestCalls = 0
        val resolver = LiveSourceResolver(session = { "a" }, guest = { guestCalls++; "guest" },
            authenticated = { _, _ -> throw TwitchException(TwitchError.ACCESS_DENIED) })
        assertTrue(runCatching { resolver.preview("kai") }.exceptionOrNull() is TwitchException)
        assertTrue(runCatching { resolver.play("kai") }.exceptionOrNull() is TwitchException)
        assertEquals(0, guestCalls)
    }

    @Test fun `cancelled preview cannot leave a source for the next opening`() = runTest {
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        var calls = 0
        val resolver = LiveSourceResolver(session = { "a" }, guest = { error("Unexpected guest") },
            authenticated = { _, _ ->
                val call = ++calls
                if (call == 1) withContext(NonCancellable) { started.complete(Unit); finish.await() }
                "source:$call"
            })
        val preview = async { resolver.preview("kai") }
        started.await()
        preview.cancel()
        finish.complete(Unit)
        preview.join()
        assertEquals("source:2", resolver.play("kai").url)
    }

    private class Fixture {
        var account: String? = "a"
        var failSession = false
        var now = 0L
        var calls = 0
        var guestCalls = 0
        val resolver = LiveSourceResolver(session = {
            if (failSession) error("Session unavailable")
            account
        }, guest = { login -> guestCalls++; "guest:$login:${++calls}" },
            authenticated = { login, account -> "account:$account:$login:${++calls}" }, nowMs = { now })
    }
}
