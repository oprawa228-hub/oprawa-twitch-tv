package com.oprawa.twitchhome.playback

import android.os.SystemClock
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import com.oprawa.twitchhome.data.LiveSource

/** Program bytes can already be present while Media3 is filling its safety buffer. */
enum class LiveWait { COMMERCIAL, REJOINING, STALLED }

/** Main-thread controller shared by the preview and the full-screen owner. */
@androidx.annotation.OptIn(UnstableApi::class)
internal class LiveBreakPlayback {
    private var lastSeekSequence: Long? = null
    private var latestSequence = Long.MIN_VALUE
    private var latestChangeMs = 0L
    private var initialBudgetMs = 0L
    private var startedMs: Long? = null
    private var joiningUntilMs = 0L
    @Volatile private var reserveUntilMs = 0L
    var waiting = false
        private set

    fun reason(nowMs: Long): LiveWait? = when {
        !waiting -> null
        nowMs < joiningUntilMs -> LiveWait.REJOINING
        progressing(nowMs) -> LiveWait.COMMERCIAL
        else -> LiveWait.STALLED
    }

    fun reset() {
        startedMs = null
        initialBudgetMs = 0L
        joiningUntilMs = 0
        reserveUntilMs = 0
        lastSeekSequence = null
        latestSequence = Long.MIN_VALUE
        waiting = false
    }

    /** Read from Media3's playback thread. Never pause or resume on the user's behalf. */
    fun readyToStart(): Boolean = SystemClock.elapsedRealtime() >= reserveUntilMs

    /** A still-visible preroll can pin START to zero after the preview has already
     * joined live video. Record the last displayed program time, never a wall clock
     * estimate. Another channel, a retry or an expired preview cannot use it. */
    fun rememberPreview(player: Player, source: LiveSource) {
        val window = (player.currentManifest as? HlsManifest)?.mediaPlaylist ?: return
        if (!window.hasProgramDateTime || window.segments.firstOrNull()?.isCommercialGap() != true ||
            !player.isPlaying || waiting) return
        val position = player.currentPosition
        if (position !in 0 until window.durationUs / 1_000) return
        val at = window.segments.lastOrNull { it.relativeStartTimeUs / 1_000 <= position } ?: return
        if (!at.hasGapTag && at.title.equals("live", true)) {
            source.rememberPreviewTime(window.startTimeUs / 1_000 + position)
        }
    }

    private fun HlsMediaPlaylist.continuation(player: Player, first: Int): Int {
        if (!hasProgramDateTime || hasEndTag || partTargetDurationUs != C.TIME_UNSET ||
            !segments.first().isCommercialGap() || targetDurationUs !in 1..7_000_000L) return first
        val source = player.currentMediaItem?.localConfiguration?.tag as? LiveSource ?: return first
        val preview = source.takePreviewTime() ?: return first
        val position = preview - startTimeUs / 1_000
        if (position !in 0 until durationUs / 1_000) return first
        // Never skip an unseen segment or cross a second break. Keep one reload
        // and a safety margin ahead of the decoder on the new rendition.
        val lastStart = minOf(position, (durationUs - targetDurationUs) / 1_000 - 2_000)
        var target = first
        for (i in first until segments.size) {
            val part = segments[i]
            if (part.hasGapTag || !part.title.equals("live", true) ||
                part.relativeDiscontinuitySequence != segments[first].relativeDiscontinuitySequence ||
                (part.relativeStartTimeUs + 999) / 1_000 > lastStart) break
            target = i
        }
        if (target > first) Log.i("TwitchPlayback", "handoff_program_segments=${target - first}")
        return target
    }

    /** Give a progressing commercial window time to finish, never mask a stalled connection. */
    fun progressing(nowMs: Long): Boolean {
        val started = startedMs ?: return false
        val elapsed = nowMs - started
        return waiting && elapsed in 0..600_000 &&
            (nowMs - latestChangeMs in 0..15_000 || elapsed < initialBudgetMs)
    }

    fun update(player: Player): Boolean {
        val playlist = (player.currentManifest as? HlsManifest)?.mediaPlaylist
        if (playlist == null || player.playerError != null || player.playbackState == Player.STATE_ENDED ||
            player.playbackState == Player.STATE_IDLE) {
            reset()
            return false
        }
        val segments = playlist.segments
        val now = SystemClock.elapsedRealtime()
        // Negative time is a real buffered position *before* this playlist. Its
        // first segment cannot tell us whether the old frame is an advert.
        if (player.currentPosition < 0 && player.isPlaying && !waiting) return false
        val positionMs = player.currentPosition.coerceAtLeast(0)
        val positionUs = positionMs * 1_000
        var index = segments.indexOfLast { it.relativeStartTimeUs <= positionUs + 999L }
        // Audio and video can drain before EXTINF ends. Real decoders can stop up
        // to 250 ms early. Only bridge a *buffered*, known gap while playback is
        // starved. Never cut into a playing program or skip a short first segment.
        if (index >= 0 && !segments[index].hasGapTag && player.playbackState == Player.STATE_BUFFERING) {
            val next = segments.getOrNull(index + 1)
            if (next != null && next.isCommercialGap() && positionUs > segments[index].relativeStartTimeUs &&
                next.relativeStartTimeUs - positionUs in 1..350_000L &&
                player.bufferedPosition > next.relativeStartTimeUs / 1_000) index++
        }
        if (index < 0 || !segments[index].isCommercialGap()) {
            // Report the short buffer separately from the break. Never extend the
            // progress timeout on this path or cover a rendered program frame.
            if (waiting && player.playWhenReady && player.playbackState == Player.STATE_BUFFERING &&
                now < joiningUntilMs) return true
            if (waiting) Log.i("TwitchPlayback", "break_waiting=0")
            reset()
            return false
        }
        val next = (index + 1 until segments.size).firstOrNull { !segments[it].hasGapTag }
            ?.let { if (player.playWhenReady) playlist.continuation(player, it) else it }
        val targetMs = next?.let { (segments[it].relativeStartTimeUs + 999) / 1_000 }
        // Twitch can publish 4 s of program before a 5 s reload. A jump immediately
        // after the pod would play those frames, then rebuffer. Keep the same first
        // program segment, but allow for the shortfall once, including a jitter margin.
        // No changes to the polling rate, low-latency, complete or buffered windows.
        val shortfallMs = if (next != null && targetMs != null && !playlist.hasEndTag &&
            playlist.partTargetDurationUs == C.TIME_UNSET && playlist.trailingParts.isEmpty() &&
            playlist.serverControl.holdBackUs == C.TIME_UNSET && !playlist.serverControl.canBlockReload) {
            TwitchBreaks.joinReserveMs(playlist.durationUs / 1_000 - targetMs,
                playlist.targetDurationUs / 1_000)
        } else 0L
        if (next != null && targetMs != null && player.playWhenReady && targetMs > positionMs &&
            player.isCurrentMediaItemSeekable && targetMs < player.duration) {
            val sequence = playlist.mediaSequence + next
            if (sequence != lastSeekSequence) {
                lastSeekSequence = sequence
                if (shortfallMs > 0) {
                    if (!waiting) {
                        startedMs = now
                        latestChangeMs = now
                        waiting = true
                    }
                    reserveUntilMs = now + shortfallMs
                    Log.i("TwitchPlayback", "gap_reserve_ms=$shortfallMs")
                }
                if (waiting) joiningUntilMs = now + maxOf(6_000L, shortfallMs + 2_000)
                Log.i("TwitchPlayback", "break_skip_ms=${targetMs - positionMs}")
                player.seekTo(targetMs)
            }
            return waiting && now < joiningUntilMs && !player.isPlaying
        }
        // A new commercial tail may follow immediately after a very short return.
        joiningUntilMs = 0L
        val sequence = playlist.mediaSequence + segments.size
        if (sequence != latestSequence) {
            latestSequence = sequence
            latestChangeMs = now
        }
        if (!waiting) {
            startedMs = now
            initialBudgetMs = TwitchBreaks.stationaryBudgetMs(playlist.commercialTailMs(),
                playlist.targetDurationUs / 1_000)
            Log.i("TwitchPlayback", "break_waiting=1")
        }
        waiting = true
        // Stay near the last complete gap during a long pod, even if Media3 has no
        // samples and its playhead cannot advance. Never move a paused playhead.
        val tailMs = segments.last().relativeStartTimeUs / 1_000
        if (next == null && tailMs - positionMs >= 12_000 && player.playWhenReady &&
            player.isCurrentMediaItemSeekable && tailMs < player.duration && sequence - 1 != lastSeekSequence) {
            lastSeekSequence = sequence - 1
            player.seekTo(tailMs)
        }
        return true
    }
}
