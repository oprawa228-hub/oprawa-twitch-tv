package com.oprawa.twitchhome.data

import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class ChannelAvatarsTest {
    private val first = "https://cdn.example/first.png"
    private val next = "https://cdn.example/next.png"
    private val row = Channel("7", "example", "Example", "", "", "https://cdn.example/live.jpg")
    private fun response(url: String) = JSONArray("""[{"id":"7","profile_image_url":"$url"}]""")

    @Test fun cacheDeduplicatesUpdatesAndRetainsLastImageAcrossPartialResponses() {
        val cache = ProfileImageCache()
        val ids = listOf("7", "8")
        val batch = cache.missing(listOf("7", "8", "7"), 1, 0)
        assertEquals(ids, batch)
        cache.update(batch, response(first), 0)
        assertTrue(cache.missing(ids, 1, 30_000).isEmpty())
        assertEquals(listOf("8"), cache.missing(ids, 1, 120_000))
        val expiry = 21_600_000L
        assertEquals(ids, cache.missing(ids, 1, expiry))
        cache.update(ids, JSONArray("""[{"id":"7","profile_image_url":null},{"id":"9","profile_image_url":"$next"}]"""), expiry)
        assertEquals(first, cache.attach(listOf(row)).single().avatarUrl)
        assertEquals("", cache.attach(listOf(row.copy(id = "9"))).single().avatarUrl)
        assertTrue(cache.missing(ids, 1, expiry + 60_000).isEmpty())
        assertEquals(ids, cache.missing(ids, 1, expiry + 120_000))
        cache.update(ids, response(next), expiry + 120_000)
        assertEquals(next, cache.attach(listOf(row)).single().avatarUrl)
    }

    @Test fun cacheResetsOnAccountChangeAndDoesNotOverrideExplicitMetadata() {
        val cache = ProfileImageCache()
        cache.update(cache.missing(listOf("7"), 1, 0), response(first), 0)
        assertEquals(next, cache.attach(listOf(row.copy(avatarUrl = next))).single().avatarUrl)
        assertEquals(listOf("7"), cache.missing(listOf("7"), 2, 1))
        assertEquals("", cache.attach(listOf(row)).single().avatarUrl)
    }

    @Test fun updatedStatusWinsWhileAnotherSourceSuppliesOnlyArtwork() {
        val pin = row.copy(avatarUrl = first)
        val guest = row.copy(avatarUrl = next, live = true, viewers = 400)
        val followed = row.copy(name = "Renamed", live = false, imageUrl = "", avatarUrl = "null")
        assertEquals(followed.copy(avatarUrl = next),
            favoriteChannelsWithStatus(listOf(pin), listOf(guest, followed)).single())
        val unknown = favoriteChannelsWithStatus(listOf(pin), emptyList(), listOf(guest)).single()
        assertFalse(unknown.live)
        assertEquals("", unknown.imageUrl)
        assertEquals(next, unknown.avatarUrl)
    }

    @Test fun fallbackNeverBorrowsAnotherAccountOrUsesStreamPictures() {
        val other = row.copy(id = "8", avatarUrl = first)
        val partial = row.copy(login = "newname", avatarUrl = "http://cdn.example/image")
        val invalid = row.copy(avatarUrl = "https://private@cdn.example/bad")
        assertEquals(row, channelsWithAvatars(listOf(row), listOf(other, partial, invalid)).single())
        val source = row.copy(login = "oldname", avatarUrl = first)
        assertEquals(row.copy(avatarUrl = first), channelsWithAvatars(listOf(row), listOf(source)).single())
    }

    @Test fun refreshPreservesPhotoButDoesNotRestoreRemovedChannels() = runTest {
        var rows = listOf(row.copy(avatarUrl = first), row.copy(id = "8", avatarUrl = next))
        val monitor = FollowingMonitor { rows }
        monitor.refresh()
        rows = listOf(row.copy(title = "Next stream", liveStreamId = "2"))
        monitor.refresh()
        assertEquals(rows.single().copy(avatarUrl = first), monitor.state.value.channels.single())
        rows = listOf(row, row.copy(avatarUrl = next, viewers = 7))
        monitor.refresh()
        assertEquals(row.copy(avatarUrl = next), monitor.state.value.channels.single())
    }

    @Test fun guestPhotoFailureDoesNotDiscardValidStatus() {
        val raw = """{"errors":[{"path":["users",0,"profileImageURL"]}],"data":{"users":[
            {"id":"7","login":"example","profileImageURL":null,"stream":{"id":"55","title":"Live"}}
        ]}}"""
        val status = TwitchJson.favoriteStatuses(raw, listOf("example"))
        val result = favoriteChannelsWithStatus(listOf(row.copy(avatarUrl = first)), status).single()
        assertTrue(result.live)
        assertEquals("55", result.liveStreamId)
        assertEquals(first, result.avatarUrl)
    }
}
