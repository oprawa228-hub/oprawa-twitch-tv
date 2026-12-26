package com.oprawa.twitchhome.playback

import com.oprawa.twitchhome.settings.AppSettings
import com.oprawa.twitchhome.settings.SettingsCodec
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class TwitchBreaksTest {
    @Test fun `return from short live batch reserves only a bounded reload deficit`() {
        assertEquals(3_000L, TwitchBreaks.joinReserveMs(4_000, 5_000))
        assertEquals(1_000L, TwitchBreaks.joinReserveMs(6_000, 5_000))
        assertEquals(0L, TwitchBreaks.joinReserveMs(7_000, 5_000))
        assertEquals(0L, TwitchBreaks.joinReserveMs(15_000, 6_000))
        assertEquals(5_000L, TwitchBreaks.joinReserveMs(1, 5_000))
        assertEquals(0L, TwitchBreaks.joinReserveMs(0, 5_000))
        assertEquals(0L, TwitchBreaks.joinReserveMs(500, 2_000))
        assertEquals(0L, TwitchBreaks.joinReserveMs(1, Long.MAX_VALUE))
    }

    private val date = "2026-04-04T00:00:00.000Z"
    private val first = Instant.parse(date).toEpochMilli() * 1_000L
    private val marker = """#EXT-X-DATERANGE:ID="break",CLASS="twitch-stitched-ad",START-DATE="$date""""
    private fun ranges(vararg tags: String, start: Long? = first) =
        TwitchBreaks.ranges(tags.toList(), start) { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
    private fun ad(title: String, from: Long, length: Long, ranges: List<TwitchBreaks.Range> = emptyList()) =
        TwitchBreaks.isCommercial(title, from * 1_000, length * 1_000, ranges)

    @Test fun recognizesExactTwitchMediaTitleWithoutTimeAnchor() {
        assertTrue(ad("Amazon|1784355184322.0", 0, 2_000))
        for (title in listOf("Amazon", "Amazon|Prime", "Amazon|NaN", "Amazon|123e5", "Amazon|+34",
            "Amazon| 120", "Amazon|17.2f", "NotAmazon|124", "live", "live|1234", "")) {
            assertFalse(title, ad(title, 0, 2_000))
        }
        assertFalse(ad("Amazon|1223", 0, 0))
    }

    @Test fun timestampsDoNotHideRealContentOrTrustStaleRanges() {
        val tags = ranges("""$marker,URL="foo,bar",DURATION=30.235""")
        assertTrue(ad("", 0, 2_000, tags))
        assertTrue(ad("", 30_000, 235, tags))
        assertFalse(ad("", 30_235, 2_000, tags))
        assertFalse(ad("", 30_000, 2_000, tags))
        assertFalse(ad("live", 2_000, 2_000, tags))
        assertFalse(ad("live|17440721", 2_000, 2_000, tags))
        assertTrue(ranges("$marker,DURATION=5", start = first + 12_000_000).isEmpty())
    }

    @Test fun respectsMovingWindowAndEndDate() {
        val tags = ranges("""$marker,END-DATE="2026-04-04T00:00:12Z"""", start = first + 8_000_000)
        assertTrue(ad("", 2_000, 2_000, tags))
        assertFalse(ad("", 4_000, 2_000, tags))
        val upcoming = ranges("$marker,DURATION=4", start = first - 2_000_000)
        assertFalse(ad("", 0, 2_000, upcoming))
        assertTrue(ad("", 2_000, 2_000, upcoming))
    }

    @Test fun rejectsPlannedUnboundedGenericAndCorruptTags() {
        for (tag in listOf("$marker,PLANNED-DURATION=40", "$marker,DURATION=Infinity", "$marker,DURATION=-0.1",
            "$marker,DURATION=99999", "$marker,DURATION=NaN", "$marker,DURATION=oops",
            marker.replace("twitch-stitched-ad", "other") + ",X-TV-TWITCH-AD-QUARTILE=1,DURATION=3",
            marker.replace(date, "bad-date") + ",DURATION=2",
            "#EXT-X-DISCONTINUITY", "#EXT-X-DATERANGE:ID=\"twitch-stitched-ad\",DURATION=2")) {
            assertTrue(tag, ranges(tag).isEmpty())
        }
        assertTrue(ranges("$marker,DURATION=12", start = null).isEmpty())
    }

    @Test fun skipEnabledForExistingSettingsAndCanBeDisabled() {
        assertTrue(SettingsCodec.decode(emptyMap<String, Any>()).skipCommercials)
        assertTrue(SettingsCodec.decode(mapOf("skipCommercials" to "invalid")).skipCommercials)
        val settings = AppSettings(previewSoundEnabled = true, skipCommercials = false)
        assertEquals(settings, SettingsCodec.decode(SettingsCodec.encode(settings)))
    }
}
