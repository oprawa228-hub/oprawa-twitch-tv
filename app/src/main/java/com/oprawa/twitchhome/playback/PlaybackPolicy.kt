package com.oprawa.twitchhome.playback

internal object PlaybackPolicy {
    // Let network ABR use any supported variant. Decoder pressure alone should
    // never lock the TV into a tiny 160p thumbnail, especially after a UI spike.
    fun lowerDecoderLimit(heights: List<Int>, current: Int, limit: Int): Int? =
        heights.asSequence().filter { it >= 360 && it < minOf(current, limit) }.maxOrNull()

    // Compare against a playable segment, not the device clock or estimated stream
    // age. Hysteresis keeps the focused badge stable over normal playlist refreshes.
    fun offerCatchUp(positionMs: Long, targetMs: Long?, alreadyOffered: Boolean): Boolean {
        if (targetMs == null || targetMs < 0L || positionMs !in -3_600_000L..targetMs) return false
        return targetMs - positionMs >= if (alreadyOffered) 7_000L else 15_000L
    }

    /** An explicit return to live follows available complete segments, not EXT-X-START. */
    fun liveEdgeTarget(positionMs: Long, timelineDurationMs: Long, playlistDurationMs: Long,
        segmentStartsMs: List<Long>, reloadIntervalMs: Long = 0L): Long? {
        if (timelineDurationMs <= 0 || timelineDurationMs != playlistDurationMs || segmentStartsMs.isEmpty()) return null
        var previous = -1L
        for (start in segmentStartsMs) {
            if (start <= previous || start >= playlistDurationMs) return null
            previous = start
        }
        // Two 2s segments run dry before a 5s playlist poll. Reserve a poll and
        // a small network margin when the window is large enough.
        val tail = (segmentStartsMs.size - 2).coerceAtLeast(0)
        val reserve = (reloadIntervalMs.coerceIn(0L, 7_000L) + 1_000L)
        val target = segmentStartsMs.lastOrNull { it <= segmentStartsMs[tail] &&
            playlistDurationMs - it >= reserve } ?: segmentStartsMs[tail]
        // A stale/slate manifest may describe less media than the decoder has played.
        // Neither resume nor the live button should replay old segments in that case.
        return target.takeIf { it > positionMs.coerceAtLeast(0) }
    }

    fun positionToSave(positionMs: Long, durationMs: Long, ended: Boolean): Long =
        if (ended || (durationMs > 0 && positionMs >= durationMs)) 0L else positionMs.coerceAtLeast(0)

    fun foregroundState(previous: PlaybackState, resumePlayback: Boolean): PlaybackState =
        previous.copy(status = PlaybackStatus.Buffering, error = null, liveUrlRejected = false,
            isPlaying = false, playWhenReady = resumePlayback)

    fun qualitySwitchState(previous: PlaybackState, id: String, label: String): PlaybackState =
        previous.copy(status = PlaybackStatus.Buffering, error = null, isPlaying = false,
            selectedQualityId = id, activeQuality = label)

    fun seekTarget(positionMs: Long, deltaMs: Long, durationMs: Long): Long {
        val position = positionMs.coerceAtLeast(0)
        val target = when {
            deltaMs > 0 && position > Long.MAX_VALUE - deltaMs -> Long.MAX_VALUE
            deltaMs < 0 && deltaMs < -position -> 0L
            else -> position + deltaMs
        }
        return if (durationMs > 0) target.coerceIn(0, durationMs) else target.coerceAtLeast(0)
    }
}

/**
 * Media3 can keep showing old buffered frames long after the manifest has dropped
 * them. At that point even a normal variant switch can hit BehindLiveWindowException.
 * Let the viewer decide about ordinary latency. Intervene only for a sustained
 * position outside the actual window, never based on wall time or chat activity.
 */
internal class ExpiredLiveWindow {
    private var firstSeenMs: Long? = null
    private var lastSeekMs: Long? = null

    fun reset() {
        firstSeenMs = null
        lastSeekMs = null
    }

    fun sample(nowMs: Long, positionMs: Long, targetMs: Long?): Boolean {
        if (positionMs !in -3_600_000L..-2_000L || targetMs == null || targetMs < 0 ||
            targetMs - positionMs < 8_000L || lastSeekMs?.let { nowMs - it < 25_000L } == true) {
            firstSeenMs = null
            return false
        }
        val since = firstSeenMs
        if (since == null || nowMs - since !in 0L..4_000L) {
            firstSeenMs = nowMs
            return false
        }
        if (nowMs - since < 1_500L) return false
        firstSeenMs = null
        lastSeekMs = nowMs
        return true
    }
}
