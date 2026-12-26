package com.oprawa.twitchhome.data

import org.junit.Assert.*
import org.junit.Test

class WatchLaterTest {
    private fun vod(id: Int) = Video(
        "$id", "Я".repeat(300), "https://cdn.example/" + "p".repeat(935) + "?token=private#more",
        180, "vod", "test",
    )

    @Test fun fullBookmarkAndResumeShelvesRoundTripAndRespectTheirLimits() {
        val videos = (1..110).map(::vod)
        val raw = ResumeCards.toJson(videos, WatchLater.LIMIT)
        assertTrue(raw.length > 100_000)
        assertFalse(raw.contains("private"))
        val decoded = ResumeCards.fromJson(raw, WatchLater.LIMIT)
        assertEquals((1..100).map(Int::toString), decoded.map { it.id })
        assertEquals(HistoryPolicy.LIMIT, ResumeCards.fromJson(ResumeCards.toJson(videos)).size)
        assertTrue(ResumeCards.fromJson(raw, 24).isEmpty())
    }

    @Test fun duplicateIdsClipsAndInvalidIdsDoNotConsumeBookmarkSlots() {
        val invalid = listOf(vod(1), vod(1), vod(2).copy(kind = "clip"), vod(3).copy(id = "../bad"))
        val raw = ResumeCards.toJson(invalid + (2..101).map(::vod), WatchLater.LIMIT)
        val decoded = ResumeCards.fromJson(raw, WatchLater.LIMIT)
        assertEquals((1..100).map(Int::toString), decoded.map { it.id })
        assertTrue(ResumeCards.fromJson("[", WatchLater.LIMIT).isEmpty())
        assertTrue(ResumeCards.fromJson(null, WatchLater.LIMIT).isEmpty())
    }
}
