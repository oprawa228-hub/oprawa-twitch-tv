package com.oprawa.twitchhome.playback

import com.oprawa.twitchhome.playback.LivePlaybackHealth.Event
import org.junit.Assert.*
import org.junit.Test

class LivePlaybackHealthTest {
    private val health = LivePlaybackHealth()

    @Test fun decoderPressureCannotForceTinyVariants() {
        val heights = listOf(160, 360, 480, 720, 1080)
        assertEquals(720, PlaybackPolicy.lowerDecoderLimit(heights, 1080, Int.MAX_VALUE))
        assertEquals(360, PlaybackPolicy.lowerDecoderLimit(heights, 720, 480))
        assertNull(PlaybackPolicy.lowerDecoderLimit(heights, 360, 480))
        assertNull(PlaybackPolicy.lowerDecoderLimit(listOf(160, 720), 720, Int.MAX_VALUE))
    }

    @Test fun catchUpRequiresARealForwardTargetAndSurvivesNormalRefreshJitter() {
        assertFalse(PlaybackPolicy.offerCatchUp(0, null, false))
        assertFalse(PlaybackPolicy.offerCatchUp(12_000, 25_000, false))
        assertTrue(PlaybackPolicy.offerCatchUp(-9_000, 25_000, false))
        assertTrue(PlaybackPolicy.offerCatchUp(12_000, 25_000, true))
        assertFalse(PlaybackPolicy.offerCatchUp(21_000, 25_000, true))
        assertFalse(PlaybackPolicy.offerCatchUp(28_000, 25_000, true))
        assertFalse(PlaybackPolicy.offerCatchUp(Long.MIN_VALUE, 25_000, true))
    }
    private fun sample(time: Long, rendered: Int, dropped: Int, auto: Boolean = true, height: Int = 720) =
        health.sample(time, height, rendered, dropped, auto)

    @Test fun onlyTwoConsecutiveBadWindowsDowngradeAndCooldownIsBounded() {
        assertEquals(Event.NONE, sample(0, 0, 0))
        assertEquals(Event.NONE, sample(4_000, 50, 90))
        assertEquals(Event.NONE, sample(8_000, 210, 91))
        assertEquals(Event.NONE, sample(12_000, 260, 181))
        assertEquals(Event.OVERLOADED, sample(16_000, 310, 271))
        repeat(6) { assertEquals(Event.NONE, sample(20_000L + it * 4_000, 320 + it * 10, 371 + it * 100)) }
        assertEquals(Event.OVERLOADED, sample(44_000, 400, 1_000))
    }

    @Test fun aManualQualitySelectionIsNeverOverridden() {
        repeat(10) { assertEquals(Event.NONE, sample(it * 4000L, it * 40, it * 130, auto = false)) }
    }

    @Test fun playingAudioAndAVisibleDecoderWithZeroFramesCannotWaitForever() {
        assertEquals(Event.NONE, sample(0, 0, 0))
        assertEquals(Event.NONE, sample(11_999, 0, 0))
        assertEquals(Event.FROZEN, sample(12_000, 0, 0))
        assertEquals(Event.NONE, sample(12_500, 0, 0))
        assertEquals(Event.NONE, sample(24_500, 1, 0))
    }

    @Test fun suspensionAndAChangedCodecResetTheDetectionWindow() {
        sample(0, 20, 1)
        assertEquals(Event.NONE, sample(11_999, 20, 1))
        health.suspendSampling()
        assertEquals(Event.NONE, sample(150_000, 20, 1))
        assertEquals(Event.NONE, sample(163_000, 2, 0, height = 480))
        assertEquals(Event.FROZEN, sample(175_000, 2, 0, height = 480))
        assertEquals(Event.NONE, sample(175_500, 2, 0, height = 480))
    }

    @Test fun aReadySignalIsNotTwoMinutesOfContinuousProgress() {
        sample(0, 0, 0)
        sample(110_000, 3_300, 0)
        health.suspendSampling()
        sample(111_000, 3_300, 0)
        assertEquals(Event.NONE, sample(120_000, 3_600, 0))
        assertEquals(Event.STABLE, sample(231_000, 7_000, 0))
        assertEquals(Event.NONE, sample(232_000, 7_030, 0))
    }

    @Test fun liveResumeAllowsForSlowPlaylistPollsWithoutExceedingTheEdge() {
        val starts = (0L until 32_000 step 2_000).toList()
        assertEquals(26_000L, PlaybackPolicy.liveEdgeTarget(2_000, 32_000, 32_000, starts, 5_000))
        assertNull(PlaybackPolicy.liveEdgeTarget(27_000, 32_000, 32_000, starts, 5_000))
        assertEquals(28_000L, PlaybackPolicy.liveEdgeTarget(2_000, 32_000, 32_000, starts, 2_000))
    }

    @Test fun temporaryLinkRejectionIsSeparateFromAccessDenial() {
        val body = """{"error":"Expired token"}""".toByteArray()
        assertTrue(shouldRenewLiveLink(401, body))
        assertTrue(shouldRenewLiveLink(403, body))
        assertFalse(shouldRenewLiveLink(403, """[{"error":"Manifest is restricted"}]""".toByteArray()))
        for (code in listOf(402, 404, 429, 503)) assertFalse(shouldRenewLiveLink(code, body))
    }
}
