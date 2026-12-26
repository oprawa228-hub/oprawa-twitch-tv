package com.oprawa.twitchhome.playback

/**
 * Twitch can retain an old commercial tag long after the advertised time. Never use the
 * mere presence of that tag, a discontinuity, a generic Amazon title, or wall clock time.
 * The parser runs once per playlist refresh on Media3's loader thread.
 */
internal object TwitchBreaks {
    data class Range(val fromUs: Long, val untilUs: Long)

    private const val DATERANGE = "#EXT-X-DATERANGE:"
    private const val MAX_DURATION_US = 600_000_000L
    private const val ROUNDING_US = 2_000L
    private val adTitle = Regex("""Amazon\|[0-9]{1,16}(?:\.[0-9]{1,9})?""", RegexOption.IGNORE_CASE)

    // The provider can publish a whole pod at once, with no new sequence until
    // its end. Only actual, parser-marked media counts, never PLANNED-DURATION.
    fun stationaryBudgetMs(markedMs: Long, targetMs: Long): Long {
        if (markedMs !in 1..MAX_DURATION_US / 1_000 || targetMs <= 0L) return 0L
        return (markedMs + minOf(targetMs, 5_000L)).coerceAtMost(45_000L)
    }

    // A standard Twitch reload can take longer than the first post-ad batch.
    // Hold only the deficit, once, and never more than one normal reload.
    fun joinReserveMs(availableMs: Long, targetMs: Long): Long {
        if (targetMs !in 3_000L..7_000L || availableMs <= 0) return 0
        return (targetMs + 2_000 - availableMs).coerceIn(0L, targetMs)
    }

    fun ranges(tags: List<String>, playlistStartUs: Long?, parseDateMs: (String) -> Long?): List<Range> {
        if (playlistStartUs == null) return emptyList()
        val ranges = mutableListOf<Range>()
        for (tag in tags) {
            if (!tag.startsWith(DATERANGE) || !tag.contains("twitch-stitched-ad", true)) continue
            // Split attributes outside quotes only. Tracking fields often contain commas.
            var i = DATERANGE.length
            var marked = false
            var start: String? = null
            var end: String? = null
            var duration: String? = null
            while (i < tag.length) {
                val eq = tag.indexOf('=', i)
                if (eq < 0) break
                val key = tag.substring(i, eq).trim()
                val quoted = tag.getOrNull(eq + 1) == '"'
                val begin = eq + if (quoted) 2 else 1
                val stop = if (quoted) tag.indexOf('"', begin) else tag.indexOf(',', begin)
                if (quoted && stop < 0) break
                val next = if (stop < 0) tag.length else stop
                when (key) {
                    "CLASS" -> marked = tag.substring(begin, next).equals("twitch-stitched-ad", true)
                    "START-DATE" -> start = tag.substring(begin, next)
                    "END-DATE" -> end = tag.substring(begin, next)
                    "DURATION" -> duration = tag.substring(begin, next)
                }
                i = next + if (quoted) 2 else 1
            }
            if (!marked) continue
            val startMs = start?.let(parseDateMs)?.takeIf { it in 0..Long.MAX_VALUE / 1_000 } ?: continue
            val lengthUs = if (end != null) {
                val endMs = parseDateMs(end)?.takeIf { it >= startMs && it - startMs <= MAX_DURATION_US / 1_000 }
                    ?: continue
                (endMs - startMs) * 1_000
            } else {
                val seconds = duration?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 } ?: continue
                (seconds * 1_000_000).toLong()
            }
            if (lengthUs !in 1..MAX_DURATION_US) continue
            val from = startMs * 1_000 - playlistStartUs
            if (from > Long.MAX_VALUE - lengthUs || from + lengthUs <= 0) continue
            ranges += Range(from, from + lengthUs)
        }
        return ranges
    }

    fun isCommercial(title: String, startUs: Long, durationUs: Long, ranges: List<Range>): Boolean {
        if (durationUs <= 0 || startUs < 0 || startUs > Long.MAX_VALUE - durationUs) return false
        // Twitch marks ad and slate segments "Amazon|<timestamp>". A real live segment
        // wins even when a provider ends a pod earlier than its declared DURATION.
        if (title.equals("live", true) || title.startsWith("live|", true)) return false
        if (title.length in 8..33 && adTitle.matches(title)) return true
        return ranges.any {
            startUs >= it.fromUs - ROUNDING_US && startUs + durationUs - ROUNDING_US <= it.untilUs
        }
    }
}
