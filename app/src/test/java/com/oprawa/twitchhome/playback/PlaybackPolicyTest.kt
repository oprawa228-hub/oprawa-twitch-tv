package com.oprawa.twitchhome.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackPolicyTest {
    @Test fun `latency inside the window and brief rebase never force catchup`() {
        val monitor = ExpiredLiveWindow()
        for (now in 0L..30_000L step 500L) assertFalse(monitor.sample(now, 0, 100_000))
        assertFalse(monitor.sample(30_500, -3_000, 30_000))
        assertFalse(monitor.sample(31_500, -1_000, 30_000))
        assertFalse(monitor.sample(32_500, -3_000, 30_000))
    }

    @Test fun `expired live position seeks once after confirmation then cools down`() {
        val monitor = ExpiredLiveWindow()
        assertFalse(monitor.sample(0, -4_000, 24_000))
        assertFalse(monitor.sample(1_499, -2_501, 24_000))
        assertTrue(monitor.sample(1_500, -2_500, 24_000))
        for (now in 2_000L..26_000L step 500L) assertFalse(monitor.sample(now, -4_000, 24_000))
        assertFalse(monitor.sample(26_500, -4_000, 24_000))
        assertTrue(monitor.sample(28_000, -3_000, 24_000))
    }

    @Test fun `expired sample needs a valid playable target and recent consecutive observations`() {
        val monitor = ExpiredLiveWindow()
        assertFalse(monitor.sample(0, -3_000, 24_000))
        assertFalse(monitor.sample(1_500, -3_000, null))
        assertFalse(monitor.sample(3_000, -3_000, 24_000))
        assertFalse(monitor.sample(12_000, -3_000, 24_000))
        assertFalse(monitor.sample(13_500, -3_000, 2_000))
        assertFalse(monitor.sample(15_000, Long.MIN_VALUE, 24_000))
        assertFalse(monitor.sample(16_500, -3_000, 24_000))
        monitor.reset()
        assertFalse(monitor.sample(18_000, -3_000, 24_000))
    }

    @Test fun `resume follows the tail of a growing window instead of its pinned start`() {
        assertEquals(116_000L, PlaybackPolicy.liveEdgeTarget(40_000, 120_000, 120_000,
            (0L until 120_000L step 2_000L).toList()))
    }

    @Test fun `resume cannot replay older content when already ahead of safe tail`() {
        assertNull(PlaybackPolicy.liveEdgeTarget(118_000, 120_000, 120_000,
            (0L until 120_000L step 2_000L).toList()))
        assertNull(PlaybackPolicy.liveEdgeTarget(30_101, 6_000, 6_000, listOf(0, 2_000, 4_000)))
    }

    @Test fun `unknown mismatched or malformed snapshots never imply seek to zero`() {
        assertNull(PlaybackPolicy.liveEdgeTarget(0, -1, 6_000, listOf(0, 2_000, 4_000)))
        assertNull(PlaybackPolicy.liveEdgeTarget(0, 8_000, 6_000, listOf(0, 2_000, 4_000)))
        assertNull(PlaybackPolicy.liveEdgeTarget(0, 6_000, 6_000, emptyList()))
        assertNull(PlaybackPolicy.liveEdgeTarget(0, 6_000, 6_000, listOf(0, 4_000, 2_000)))
    }

    @Test fun `rewind cannot seek before start`() {
        assertEquals(0L, PlaybackPolicy.seekTarget(4_000, -10_000, 90_000))
    }
    @Test fun `forward cannot seek beyond duration`() {
        assertEquals(90_000L, PlaybackPolicy.seekTarget(86_000, 10_000, 90_000))
    }
    @Test fun `unknown duration does not block a valid seek`() {
        assertEquals(32_000L, PlaybackPolicy.seekTarget(22_000, 10_000, -1))
    }
    @Test fun `large seek does not overflow into a negative timestamp`() {
        assertEquals(90_000L, PlaybackPolicy.seekTarget(80_000, Long.MAX_VALUE, 90_000))
    }

    @Test fun `completed recording clears its resume position`() {
        assertEquals(0L, PlaybackPolicy.positionToSave(30_000, 30_000, ended = true))
        assertEquals(0L, PlaybackPolicy.positionToSave(29_999, 30_000, ended = true))
    }

    @Test fun `position at or beyond known end cannot reopen at the end`() {
        assertEquals(0L, PlaybackPolicy.positionToSave(30_000, 30_000, ended = false))
        assertEquals(0L, PlaybackPolicy.positionToSave(35_000, 30_000, ended = false))
    }

    @Test fun `unfinished recording retains position even before duration is known`() {
        assertEquals(29_000L, PlaybackPolicy.positionToSave(29_000, 30_000, ended = false))
        assertEquals(29_000L, PlaybackPolicy.positionToSave(29_000, -1, ended = false))
        assertEquals(0L, PlaybackPolicy.positionToSave(-1, 30_000, ended = false))
    }
}
