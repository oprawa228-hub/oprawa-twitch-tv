package com.oprawa.twitchhome.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class HomeFeedTest {
    private fun channel(id: String, live: Boolean = true) = Channel(id, id, id, "", "", "", live=live)
    private fun vod(id: String) = Video(id, "Запись $id", "https://cdn.example/$id.jpg?token=private#more", 180, "vod", "test")

    @Test fun liveFollowsComeFirstWithoutDuplicates() {
        val own = listOf(channel("a"), channel("b", false), channel("c"))
        assertEquals(listOf("a", "c", "d"), homeStreams(own, listOf(channel("c"), channel("d"))).map { it.id })
    }

    @Test fun guestHomeSpreadsSimultaneousTournamentFeedsAcrossTheRow() {
        val feeds = listOf("CS", "CS", "Dota", "CS", "Art", "Dota").mapIndexed { i, topic ->
            channel(i.toString()).copy(category = topic)
        }
        assertEquals(listOf("0","2","4","1","3","5"), homeStreams(emptyList(), feeds).map { it.id })
        assertEquals("1", homeStreams(listOf(feeds[1]), feeds).first().id)
    }

    @Test fun oneUnavailableArchiveDoesNotHideTheOthers() = runTest {
        val channels = listOf("a", "a", "b", "c", "d", "e").map { channel(it) }
        val calls = mutableListOf<String>()
        val rows = recentBroadcasts(channels) { login ->
            calls += login
            if (login=="c") error("unavailable")
            listOf(vod("clip").copy(kind="clip"), vod(login+"1"), vod("common"))
        }
        assertEquals(setOf("a", "b", "c", "d"), calls.toSet())
        assertEquals(4, calls.size)
        assertEquals(listOf("a1", "b1", "d1", "common"), rows.map { it.id })
    }

    @Test fun cancellationIsNeverPresentedAsEmpty() = runTest {
        try {
            recentBroadcasts(listOf(channel("a"))) { throw CancellationException() }
            fail("Cancellation should propagate")
        } catch (_: CancellationException) { }
    }

    @Test fun persistedPostersDoNotContainPlaybackParameters() {
        val raw = ResumeCards.toJson(listOf(vod("1"), vod("1"), vod("2").copy(kind="clip"), vod("3")))
        assertFalse(raw.contains("private"))
        val result = ResumeCards.fromJson(raw)
        assertEquals(listOf("1","3"),result.map { it.id })
        assertEquals("https://cdn.example/1.jpg",result.first().imageUrl)
        assertEquals(180,result.first().durationSeconds)
        assertEquals("Запись 1",result.first().title)
    }

    @Test fun shelfIsBoundedAndToleratesCorruption() {
        assertTrue(ResumeCards.fromJson("{").isEmpty())
        assertTrue(ResumeCards.fromJson(null).isEmpty())
        val cards = ResumeCards.fromJson(ResumeCards.toJson((1..120).map { vod(it.toString()) }))
        assertEquals((1..100).map(Int::toString), cards.map { it.id })
        assertEquals(100, HistoryPolicy.LIMIT)
    }

    @Test fun credentialsAndInvalidLoginsAreNotSavedOrReopened() {
        val raw = ResumeCards.toJson(listOf(vod("1").copy(
            channelLogin = "some@user", imageUrl = "https://guest:secret@cdn.example/art.jpg")))
        assertFalse(raw.contains("secret"))
        assertFalse(raw.contains("@"))
        val card = ResumeCards.fromJson(raw).single()
        assertEquals("", card.imageUrl)
        assertEquals("", card.channelLogin)
    }
}
