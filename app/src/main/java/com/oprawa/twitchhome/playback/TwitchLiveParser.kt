package com.oprawa.twitchhome.playback

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParserFactory
import androidx.media3.exoplayer.upstream.ParsingLoadable

private const val BREAK_GAP = "oprawa:commercial-gap"

/**
 * Supply a startup hint only for ordinary Twitch broadcasts without explicit timing.
 * Mark a known commercial as an HLS gap. The chunk loader then skips its media bytes
 * (including audio) and never feeds an ad's codec or resolution to the renderer.
 * Keep sequence numbers, time, discontinuities, encryption and rendition reports intact.
 * The tracker can continue reloading even when the entire first window is a preroll.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal class TwitchLiveParser(
    private val delegate: HlsPlaylistParserFactory,
    private val skipCommercials: Boolean,
) : HlsPlaylistParserFactory {
    override fun createPlaylistParser() = wrap(delegate.createPlaylistParser())
    override fun createPlaylistParser(multivariantPlaylist: HlsMultivariantPlaylist,
        previousMediaPlaylist: HlsMediaPlaylist?) =
        wrap(delegate.createPlaylistParser(multivariantPlaylist, previousMediaPlaylist))

    private fun wrap(parser: ParsingLoadable.Parser<HlsPlaylist>) =
        ParsingLoadable.Parser<HlsPlaylist> { uri, stream ->
            val playlist = parser.parse(uri, stream)
            if (playlist is HlsMediaPlaylist) configureLive(playlist) else playlist
        }

    private fun configureLive(source: HlsMediaPlaylist): HlsMediaPlaylist = with(source) {
        if (segments.isEmpty() || playlistType == HlsMediaPlaylist.PLAYLIST_TYPE_VOD) return source
        val join = twitchJoinUs()
        // The fast path is limited to segments positively identified as live.
        val filtered = if (skipCommercials && join == null) markedSegments() else null
        if (filtered == null && join == null) return source
        // HlsMediaPlaylist resolves negative offsets in its constructor. Reconstruct the
        // original sign for playlists whose start was relative to the live edge.
        val offsetUs = join ?: if (hasPositiveStartOffset || startOffsetUs == C.TIME_UNSET) startOffsetUs
            else startOffsetUs - durationUs
        HlsMediaPlaylist(playlistType, baseUri, tags, offsetUs, preciseStart, startTimeUs,
            hasDiscontinuitySequence, discontinuitySequence, mediaSequence, version, targetDurationUs,
            partTargetDurationUs, hasIndependentSegments, hasEndTag, hasProgramDateTime, protectionSchemes,
            filtered ?: segments, trailingParts, serverControl, renditionReports, interstitials, lastSeenInitSegment)
    }

    /**
     * Standard Twitch playlists often declare a 6 s reload interval but contain
     * 2 s chunks. The generic three-target fallback then starts 18 s behind chat.
     * Keep a whole reload and at least 4 s of media, aligned to a complete segment.
     * This is only an initial position hint. Never move a running playhead, override
     * explicit Twitch timing, or change short, mixed or low-latency playlists.
     */
    private fun HlsMediaPlaylist.twitchJoinUs(): Long? {
        if (startOffsetUs != C.TIME_UNSET || hasEndTag || !hasProgramDateTime ||
            playlistType != HlsMediaPlaylist.PLAYLIST_TYPE_UNKNOWN || mediaSequence <= 0 ||
            targetDurationUs != 6_000_000L || durationUs < 24_000_000L ||
            partTargetDurationUs != C.TIME_UNSET || trailingParts.isNotEmpty() ||
            serverControl.holdBackUs != C.TIME_UNSET || serverControl.partHoldBackUs != C.TIME_UNSET ||
            tags.none { it.startsWith("#EXT-X-TWITCH-LIVE-SEQUENCE:") } ||
            segments.any { it.hasGapTag || !it.title.equals("live", true) || it.parts.isNotEmpty() ||
                it.durationUs !in 1..targetDurationUs || it.relativeDiscontinuitySequence != 0 }) return null
        val reserve = targetDurationUs + 4_000_000L
        val index = segments.indexOfLast { it.relativeStartTimeUs <= durationUs - reserve }
        if (index !in 1..segments.size - 3) return null
        return segments[index].relativeStartTimeUs.takeIf { it > 0 && durationUs - it < 3 * targetDurationUs }
    }

    private fun HlsMediaPlaylist.markedSegments(): List<HlsMediaPlaylist.Segment>? {
        val ranges = TwitchBreaks.ranges(tags, startTimeUs.takeIf { hasProgramDateTime }) { text ->
            try { Util.parseXsDateTime(text) } catch (_: Exception) { null }
        }
        var changed: MutableList<HlsMediaPlaylist.Segment>? = null
        for ((i, segment) in segments.withIndex()) {
            if (segment.hasGapTag || !TwitchBreaks.isCommercial(segment.title, segment.relativeStartTimeUs,
                    segment.durationUs, ranges)) continue
            if (changed == null) changed = segments.toMutableList()
            changed[i] = with(segment) {
                HlsMediaPlaylist.Segment(url, initializationSegment, BREAK_GAP, durationUs,
                    relativeDiscontinuitySequence, relativeStartTimeUs, drmInitData, fullSegmentEncryptionKeyUri,
                    encryptionIV, byteRangeOffset, byteRangeLength, true, parts.map { it.asGap() })
            }
        }
        return changed
    }

    private fun HlsMediaPlaylist.Part.asGap() = HlsMediaPlaylist.Part(url, initializationSegment,
        durationUs, relativeDiscontinuitySequence, relativeStartTimeUs, drmInitData,
        fullSegmentEncryptionKeyUri, encryptionIV, byteRangeOffset, byteRangeLength, true, isIndependent, isPreload)
}

@androidx.annotation.OptIn(UnstableApi::class)
internal fun HlsMediaPlaylist.Segment.isCommercialGap(): Boolean = hasGapTag && title == BREAK_GAP

/** Duration of complete, continuously marked segments at the head of the live feed. */
@androidx.annotation.OptIn(UnstableApi::class)
internal fun HlsMediaPlaylist.commercialTailMs(): Long {
    if (hasEndTag || trailingParts.isNotEmpty()) return 0L
    var totalUs = 0L
    for (index in segments.indices.reversed()) {
        val segment = segments[index]
        if (!segment.isCommercialGap()) break
        if (segment.durationUs !in 1..600_000_000L - totalUs) return 0L
        totalUs += segment.durationUs
    }
    return totalUs / 1_000
}
