package com.oprawa.twitchhome

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.mutableStateOf
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.test.core.app.ActivityScenario
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.oprawa.twitchhome.data.LiveSource
import com.oprawa.twitchhome.data.LiveSourceResolver
import kotlinx.coroutines.runBlocking
import com.oprawa.twitchhome.playback.PlaybackSession
import com.oprawa.twitchhome.playback.LiveBreakPlayback
import com.oprawa.twitchhome.playback.LiveWait
import com.oprawa.twitchhome.playback.PlaybackStatus
import com.oprawa.twitchhome.settings.AppSettings
import com.oprawa.twitchhome.settings.ChatMode
import com.oprawa.twitchhome.settings.ChatPosition
import com.oprawa.twitchhome.settings.OverlaySize
import com.oprawa.twitchhome.ui.PlayerScreen
import com.oprawa.twitchhome.ui.buildCatalogPreviewPlayer
import com.oprawa.twitchhome.ui.TwitchTheme
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Real Media3 parser, player and decoder. Count which bytes actually reach the data source. */
@androidx.annotation.OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class LiveCommercialTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun onMain(block: () -> Unit) = instrumentation.runOnMainSync(block)

    @Test fun previewToFullScreenUsesOneMasterAndReloadsOnlyTheMovingPlaylist() {
        val data = BreakSource(false, false, false)
        val resolver = LiveSourceResolver(session = { null as String? },
            guest = { "https://fixture.invalid/master.m3u8" }, authenticated = { _, _ -> error("guest") })
        val preview = runBlocking { resolver.preview("livechannel") }
        openWithIndex(preview, data) { session ->
            waitFor(session, "preview pod") { it.state.value.waitingForLive }
        }
        val seen = data.playlistLoads.get()
        data.hasLive.set(true)
        val transferred = runBlocking { resolver.play("livechannel") }
        openWithIndex(transferred, data) { session ->
            waitFor(session, "fullscreen after preview") {
                it.player.isPlaying && it.player.currentPosition >= 6_000 && !it.state.value.waitingForLive
            }
        }
        assertEquals(1, data.masterLoads.get())
        assertTrue(data.playlistLoads.get() > seen)
        assertTrue(data.liveLoads.get() > 0)
        assertEquals(0, data.adLoads.get())
    }

    @Test fun shortStandbyPreservesIndexAndPauseWithoutStartingAnotherPreroll() {
        val data = BreakSource(false, false, false)
        val live = LiveSource("https://fixture.invalid/master.m3u8") { SystemClock.elapsedRealtime() }
        openWithIndex(live, data) { session ->
            waitFor(session, "initial pod") { it.state.value.waitingForLive }
            onMain { session.pause(); session.onBackground() }
            data.hasLive.set(true)
            onMain { session.onForeground() }
            waitFor(session, "new window") { it.player.duration >= 12_000 && data.playlistLoads.get() >= 2 }
            onMain {
                assertFalse(session.player.playWhenReady)
                session.resume()
            }
            waitFor(session, "return") { it.player.isPlaying && it.player.currentPosition >= 6_000 }
            assertEquals(1, data.masterLoads.get())
            assertEquals(0, data.adLoads.get())
        }
    }

    @Test fun expiredStandbyAndManualReopenRequireFreshMaster() {
        val data = BreakSource(false, false, false)
        var now = 0L
        val live = LiveSource("https://fixture.invalid/master.m3u8") { now }
        openWithIndex(live, data) { session ->
            waitFor(session, "initial pod") { it.state.value.waitingForLive }
            onMain {
                session.onBackground()
                now += 60_001
                session.onForeground()
            }
            waitFor(session, "new session") { it.state.value.waitingForLive && data.masterLoads.get() == 2 }
        }
        data.hasLive.set(true)
        openWithIndex(live, data) { session ->
            waitFor(session, "new opening") { it.player.isPlaying }
        }
        assertEquals(3, data.masterLoads.get())
        assertEquals(0, data.adLoads.get())
    }

    private fun openWithIndex(live: LiveSource, data: BreakSource, block: (PlaybackSession) -> Unit) {
        lateinit var session: PlaybackSession
        onMain {
            session = PlaybackSession(instrumentation.targetContext, data)
            session.play(live.url, "live:fixture", true, liveSource = live)
        }
        try { block(session) } finally { onMain { session.release() } }
    }

    @Test fun prerollWaitsWithoutFetchingAnyAdAndJoinsTheFirstLiveSegment() = runSession { session, data ->
        waitFor(session, "preroll") { it.state.value.waitingForLive }
        onMain {
            val monitor = LiveBreakPlayback()
            assertTrue(monitor.update(session.player))
            val now = SystemClock.elapsedRealtime()
            assertEquals(LiveWait.COMMERCIAL, monitor.reason(now))
            // A stalled playlist must not be presented as an endless commercial.
            assertEquals(LiveWait.STALLED, monitor.reason(now + 46_000))
            monitor.reset()
            assertNull(monitor.reason(now))
        }
        assertEquals(0, data.adLoads.get())
        assertEquals(0, data.liveLoads.get())
        data.hasLive.set(true)
        waitFor(session, "return to stream") {
            it.player.isPlaying && it.player.currentPosition >= 6_000 && !it.state.value.waitingForLive
        }
        assertTrue(data.liveLoads.get() > 0)
        assertEquals(0, data.adLoads.get())
        assertEquals(1, data.masterLoads.get())
    }

    @Test fun pauseAndMuteDuringTheBreakSurviveTheReturnOfLiveVideo() = runSession { session, data ->
        waitFor(session, "break") { it.state.value.waitingForLive }
        onMain {
            session.player.volume = 0f
            session.pause()
        }
        data.hasLive.set(true)
        waitFor(session, "more media") { it.player.duration >= 12_000 }
        onMain {
            assertFalse(session.player.playWhenReady)
            assertFalse(session.player.isPlaying)
            session.resume()
        }
        waitFor(session, "explicit resume") { it.player.isPlaying && it.player.currentPosition >= 6_000 }
        onMain { assertEquals(0f, session.player.volume, .001f) }
        assertEquals(0, data.adLoads.get())
    }

    @Test fun midrollSkipsAheadWithoutReplacingTheStreamOrReplayingItsBeginning() =
        runSession(midroll = true, available = true) { session, data ->
            waitFor(session, "first program") { it.player.isPlaying && it.player.currentPosition in 50..1_999 }
            waitFor(session, "after midroll", 7_000) { it.player.isPlaying && it.player.currentPosition >= 8_000 }
            assertEquals(0, data.adLoads.get())
            assertEquals(1, data.masterLoads.get())
        }

    @Test fun midrollAtTheLiveEdgeFollowsGrowingGapAndShowsTheCorrectRemoteState() =
        runSession(midroll = true) { session, data ->
            val device = UiDevice.getInstance(instrumentation)
            ActivityScenario.launch(CatalogFocusHostActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent { TwitchTheme {
                        PlayerScreen(session, "Break", "", onBack = {}, settings = AppSettings(controlsSeconds = 0))
                    } }
                }
                waitFor(session, "midroll at live edge") { it.state.value.waitingForLive }
                assertTrue(device.awaitNode(By.text("Рекламная пауза"), 5_000))
                assertEquals(1, device.findObjects(By.text("Рекламная пауза")).size)
                assertFalse(device.hasObject(By.text("Эфир продолжится автоматически")))
                assertFalse(device.hasObject(By.text("В эфире")))
                data.breakChunks.set(10)
                waitFor(session, "advance through empty window") {
                    it.player.currentPosition >= 14_000 && it.state.value.waitingForLive
                }
                device.pressDPadCenter()
                assertTrue(device.awaitNode(By.desc("К эфиру"), 5_000))
                assertTrue(device.hasObject(By.text("Пауза")))
                assertFalse(device.hasObject(By.text("Рекламная пауза")))
                data.hasLive.set(true)
                waitFor(session, "program available during pause") { it.player.duration >= 28_000 }
                onMain { assertFalse(session.player.playWhenReady) }
                device.pressDPadCenter()
                waitFor(session, "program after long break") {
                    it.player.isPlaying && it.player.currentPosition >= 22_000 && !it.state.value.waitingForLive
                }
                assertTrue(device.awaitNode(By.text("В эфире"), 4_000))
                assertFalse(device.hasObject(By.text("Рекламная пауза")))
                assertFalse(device.hasObject(By.text("Возврат в эфир")))
                assertEquals(0, data.adLoads.get())
                assertEquals(1, data.masterLoads.get())
            }
        }

    @Test fun hiddenHudWaitUsesTheFreeCornerAndClearsWithoutChangingFocusOrPausing() =
        runSession(initialChunks = 10) { session, data ->
            val device = UiDevice.getInstance(instrumentation)
            val profile = mutableStateOf(AppSettings(controlsSeconds = 1, animationsEnabled = false,
                overlaySize = OverlaySize.TALL, chatPosition = ChatPosition.TOP_RIGHT))
            val notice = By.text("Рекламная пауза")
            ActivityScenario.launch(CatalogFocusHostActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent { TwitchTheme {
                        PlayerScreen(session, "Эфир", "", onBack = {}, settings = profile.value,
                            chatContent = { BasicText("Сообщения") })
                    } }
                }
                waitFor(session, "commercial") { it.state.value.liveWait == LiveWait.COMMERCIAL }
                assertTrue(device.awaitNode(notice, 5_000))
                assertTrue(device.awaitNode(By.desc("Пауза"), 5_000, present = false))
                fun checkCorner(right: Boolean) {
                    // IdleSync can return before the next Compose frame and its accessibility pass.
                    val deadline = SystemClock.elapsedRealtime() + 3_000
                    do {
                        refreshAccessibility()
                        val bounds = device.findObjects(notice).singleOrNull()?.visibleBounds
                        val inCorner = bounds != null && bounds.top > device.displayHeight * .8 &&
                            (if (right) bounds.left > device.displayWidth / 2 else bounds.right < device.displayWidth / 2)
                        if (inCorner && device.hasObject(By.text("Сообщения"))) break
                        if (SystemClock.elapsedRealtime() >= deadline) fail("Missing corner, right=$right, bounds=$bounds")
                        SystemClock.sleep(60)
                    } while (true)
                    assertFalse(device.hasObject(By.text("Эфир продолжится автоматически")))
                    assertFalse(device.hasObject(By.text("Буферизация…")))
                    assertTrue(session.state.value.playWhenReady)
                }
                checkCorner(right = false)
                onMain { profile.value = profile.value.copy(chatPosition = ChatPosition.BOTTOM_LEFT) }
                checkCorner(right = true)
                onMain { profile.value = profile.value.copy(chatMode = ChatMode.THEATER) }
                checkCorner(right = false)
                data.hasLive.set(true)
                waitFor(session, "automatic return") { it.player.isPlaying && it.state.value.liveWait == null }
                assertTrue(device.awaitNode(notice, 3_000, present = false))
                assertFalse(device.hasObject(By.text("Возврат в эфир")))
                assertFalse(device.hasObject(By.desc("Пауза")))
                device.pressDPadCenter()
                assertTrue(device.awaitNode(By.desc("Пауза").focused(true), 3_000))
                assertTrue(session.state.value.playWhenReady)
                assertEquals(0, data.adLoads.get())
                assertEquals(1, data.masterLoads.get())
            }
        }

    @Test fun midrollKeepsTheRenderedSurfaceInsteadOfCoveringItWithArtwork() {
        val device = UiDevice.getInstance(instrumentation)
        ActivityScenario.launch(CatalogFocusHostActivity::class.java).use { scenario ->
            runSession(midroll = true, introChunks = 3) { session, data ->
                scenario.onActivity { activity ->
                    activity.setContent { TwitchTheme {
                        PlayerScreen(session, "Эфир", "", onBack = {},
                            settings = AppSettings(controlsSeconds = 1, animationsEnabled = false))
                    } }
                }
                // Compare on the same display. YUV range conversion differs by decoder.
                // All three fixture segments render the same solid violet frame.
                fun surface(): IntArray {
                    assertEquals(instrumentation.targetContext.packageName, device.currentPackageName)
                    val frame = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
                    val rgb = frame.copy(Bitmap.Config.ARGB_8888, false)
                    try {
                        return IntArray(5) { rgb.getPixel(rgb.width * (it + 3) / 10, rgb.height / 2) }
                    } finally {
                        rgb.recycle()
                        frame.recycle()
                    }
                }
                waitFor(session, "first frame before the break") {
                    it.state.value.firstFrameMs != null && it.player.isPlaying && it.player.currentPosition >= 1_600
                }
                assertTrue(device.awaitNode(By.desc("Пауза"), 3_000, present = false))
                val before = surface()
                assertTrue(before.all { Color.blue(it) > Color.red(it) + 12 && Color.red(it) > Color.green(it) })
                assertFalse(session.state.value.waitingForLive)
                waitFor(session, "break after video") { it.state.value.liveWait == LiveWait.COMMERCIAL }
                assertTrue(device.awaitNode(By.text("Рекламная пауза"), 5_000))
                assertArrayEquals("The center of the video was covered during the break", before, surface())
                data.hasLive.set(true)
                waitFor(session, "resume from midroll") { it.player.isPlaying && it.player.currentPosition >= 12_000 }
                assertTrue(device.awaitNode(By.text("Рекламная пауза"), 3_000, present = false))
                assertEquals(0, data.adLoads.get())
                assertEquals(1, data.masterLoads.get())
            }
        }
    }

    @Test fun completePrerollPublishedUpFrontDoesNotRetryTheWholeBreak() =
        runSession(initialChunks = 8) { session, data ->
            waitFor(session, "complete commercial window") { it.state.value.waitingForLive }
            // Same 16 s pod on every poll. Media3 normally flags a stuck 2 s
            // target after 7 s, even though no next program bytes exist yet.
            SystemClock.sleep(10_000)
            data.hasLive.set(true)
            waitFor(session, "program after stationary commercial") {
                it.player.isPlaying && it.player.currentPosition >= 16_000 && !it.state.value.waitingForLive
            }
            assertEquals(0, data.adLoads.get())
            assertEquals(1, data.masterLoads.get())
        }

    @Test fun firstLiveSecondsAlreadyWatchedInPreviewAreNotReplayedFromTheAdBoundary() {
        val data = BreakSource(false, false, true, growing = true)
        val resolver = LiveSourceResolver(session = { null as String? },
            guest = { "https://fixture.invalid/master.m3u8" }, authenticated = { _, _ -> error("guest") })
        val preview = runBlocking { resolver.preview("livechannel") }
        val breaks = LiveBreakPlayback()
        lateinit var catalogPlayer: ExoPlayer
        onMain {
            catalogPlayer = buildCatalogPreviewPlayer(instrumentation.targetContext, data, breaks, true)
            catalogPlayer.volume = 0f
            catalogPlayer.setMediaItem(MediaItem.Builder().setUri(preview.url).setTag(preview)
                .setLiveConfiguration(MediaItem.LiveConfiguration.Builder()
                    .setMinPlaybackSpeed(.97f).setMaxPlaybackSpeed(1.03f).build()).build())
            catalogPlayer.prepare()
            catalogPlayer.play()
        }
        try {
            val deadline = SystemClock.elapsedRealtime() + 12_000
            var ready = false
            while (!ready && SystemClock.elapsedRealtime() < deadline) {
                onMain {
                    if (!breaks.update(catalogPlayer) && catalogPlayer.isPlaying && catalogPlayer.currentPosition >= 8_200) {
                        breaks.rememberPreview(catalogPlayer, preview)
                        ready = true
                    }
                }
                if (!ready) SystemClock.sleep(40)
            }
            assertTrue("Real catalog preview did not play the second segment", ready)
        } finally { onMain { catalogPlayer.release() } }
        val player = runBlocking { resolver.play("livechannel") }
        openWithIndex(player, data) { session ->
            waitFor(session, "full video") { it.player.isPlaying && !it.state.value.waitingForLive }
            onMain { assertTrue("Replayed start of live program", session.player.currentPosition >= 8_000) }
        }
        assertEquals(0, data.adLoads.get())
        assertEquals(1, data.masterLoads.get())
    }

    @Test fun shortFirstBatchAfterAnAdDoesNotShowAndFreezeBeforeTheNextReload() {
        // A Twitch sequence observed on a real channel: first update has only two
        // 2s segments. The next update does not arrive until the 5s target elapses.
        val data = BreakSource(false, false, false, shortReturn = true)
        val live = LiveSource("https://fixture.invalid/master.m3u8") { SystemClock.elapsedRealtime() }
        openWithIndex(live, data) { session ->
            val starts = AtomicInteger()
            val stalls = AtomicInteger()
            onMain {
                session.player.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        if (isPlaying) starts.incrementAndGet()
                    }
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_BUFFERING && starts.get() > 0) stalls.incrementAndGet()
                    }
                })
            }
            waitFor(session, "admitted break") { it.state.value.waitingForLive }
            waitFor(session, "play past the first short batch", 24_000) {
                it.player.isPlaying && it.player.currentPosition >= 10_400 && !it.state.value.waitingForLive
            }
            assertEquals("Visible interruption after the first short batch", 0, stalls.get())
            assertEquals(1, starts.get())
            assertEquals(0, data.adLoads.get())
            assertEquals(1, data.masterLoads.get())
        }
    }

    @Test fun pauseWhileFirstProgramBatchAccumulatesSurvivesItsDeadline() {
        val data = BreakSource(false, false, false, shortReturn = true)
        val live = LiveSource("https://fixture.invalid/master.m3u8") { SystemClock.elapsedRealtime() }
        openWithIndex(live, data) { session ->
            waitFor(session, "first batch") {
                it.state.value.liveWait == LiveWait.REJOINING && it.player.currentPosition >= 6_000 &&
                    it.player.duration == 10_000L
            }
            onMain { assertFalse(session.player.isPlaying); session.pause() }
            waitFor(session, "next reload") { it.player.duration >= 12_000L }
            onMain {
                assertFalse(session.player.playWhenReady)
                assertFalse(session.player.isPlaying)
                session.resume()
            }
            waitFor(session, "resume after explicit command") { it.player.isPlaying }
            assertEquals(0, data.adLoads.get())
        }
    }

    @Test fun exactTimedMarkerWithoutAmazonTitleAlsoSkipsMedia() =
        runSession(available = true, timedOnly = true) { session, data ->
            waitFor(session, "dated content") { it.player.isPlaying && it.player.currentPosition >= 6_000 }
            assertEquals(0, data.adLoads.get())
        }

    @Test fun optOutAndVodKeepOriginalHlsBytes() {
        for (live in listOf(true, false)) runSession(enabled = !live, live = live, available = true) { session, data ->
            waitFor(session, "unaltered media") { it.player.isPlaying }
            assertTrue(data.adLoads.get() > 0)
            assertFalse(session.state.value.waitingForLive)
        }
    }

    private fun waitFor(session: PlaybackSession, label: String, timeout: Long = 12_000,
        condition: (PlaybackSession) -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeout
        while (SystemClock.elapsedRealtime() < deadline) {
            var done = false
            onMain { done = condition(session) }
            if (done) return
            if (session.state.value.status == PlaybackStatus.Error) break
            SystemClock.sleep(40)
        }
        fail("No $label: ${session.state.value}")
    }

    private fun runSession(enabled: Boolean = true, live: Boolean = true, midroll: Boolean = false,
        available: Boolean = false, timedOnly: Boolean = false, initialChunks: Int = 3, introChunks: Int = 1,
        block: (PlaybackSession, BreakSource) -> Unit) {
        val source = BreakSource(midroll, timedOnly, available, introChunks = introChunks)
        source.breakChunks.set(initialChunks)
        lateinit var session: PlaybackSession
        onMain {
            session = PlaybackSession(instrumentation.targetContext, source, skipCommercials = enabled)
            session.play("https://fixture.invalid/master.m3u8", if (live) "live:break" else "vod:1", live)
        }
        try { block(session, source) } finally { onMain { session.release() } }
    }

    private inner class BreakSource(val midroll: Boolean, val timedOnly: Boolean, available: Boolean,
        val shortReturn: Boolean = false, val growing: Boolean = false, val introChunks: Int = 1) : DataSource.Factory {
        val hasLive = AtomicBoolean(available)
        val breakChunks = AtomicInteger(3)
        val masterLoads = AtomicInteger()
        val playlistLoads = AtomicInteger()
        val adLoads = AtomicInteger()
        val liveLoads = AtomicInteger()
        private val segments = (0..2).map { index ->
            instrumentation.targetContext.assets.open("qa-hls-$index.ts").use { it.readBytes() }
        }
        private fun playlist() = buildString {
            appendLine("#EXTM3U")
            appendLine("#EXT-X-VERSION:6")
            appendLine(if (shortReturn) "#EXT-X-TARGETDURATION:5" else "#EXT-X-TARGETDURATION:2")
            appendLine("#EXT-X-MEDIA-SEQUENCE:0")
            appendLine("#EXT-X-START:TIME-OFFSET=0,PRECISE=YES")
            appendLine("#EXT-X-PROGRAM-DATE-TIME:2026-04-04T00:00:00Z")
            val start = if (midroll) (introChunks * 2).toString().padStart(2, '0') else "00"
            val count = breakChunks.get()
            appendLine("""#EXT-X-DATERANGE:ID="break",CLASS="twitch-stitched-ad",START-DATE="2026-04-04T00:00:${start}Z",DURATION=${count * 2}""")
            if (midroll) {
                repeat(introChunks) {
                    appendLine("#EXTINF:2.0,live")
                    appendLine("program$it.ts")
                }
                appendLine("#EXT-X-DISCONTINUITY")
            }
            repeat(count) {
                appendLine(if (timedOnly) "#EXTINF:2.0," else "#EXTINF:2.0,Amazon|1234567890123.0")
                appendLine("ad$it.ts")
            }
            if (hasLive.get() || shortReturn && playlistLoads.get() >= 2) {
                val partialReturn = shortReturn && playlistLoads.get() == 2
                appendLine("#EXT-X-DISCONTINUITY")
                repeat(if (partialReturn) 2 else 3) {
                    appendLine("#EXTINF:2.0,live")
                    appendLine("program$it.ts")
                }
                if (!partialReturn && !growing) appendLine("#EXT-X-ENDLIST")
            }
        }

        override fun createDataSource(): DataSource = object : DataSource {
            private var source: ByteArrayDataSource? = null
            override fun addTransferListener(transferListener: TransferListener) = Unit
            override fun getUri(): Uri? = source?.uri
            override fun close() { source?.close(); source = null }
            override fun read(buffer: ByteArray, offset: Int, length: Int) = requireNotNull(source).read(buffer, offset, length)
            override fun open(dataSpec: DataSpec): Long {
                val name = requireNotNull(dataSpec.uri.lastPathSegment)
                val bytes = when (name) {
                    "master.m3u8" -> {
                        masterLoads.incrementAndGet()
                        "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=120000,CODECS=\"avc1.42c00a\",RESOLUTION=160x90\nlive.m3u8\n".toByteArray()
                    }
                    "live.m3u8" -> {
                        playlistLoads.incrementAndGet()
                        playlist().toByteArray()
                    }
                    else -> {
                        if (name.startsWith("ad")) adLoads.incrementAndGet() else liveLoads.incrementAndGet()
                        segments[name.substringBefore(".ts").last().digitToInt() % segments.size]
                    }
                }
                return ByteArrayDataSource(bytes).also { source = it }.open(dataSpec)
            }
        }
    }
}
