package com.oprawa.twitchhome.data

import org.junit.Assert.*
import org.junit.Test

class FavoriteChannelsTest {
    private fun pin(id: String) = Channel(
        id, "user$id", "User $id", "", "", "", live = false, avatarUrl = "https://cdn.example/$id.jpg",
    )

    @Test fun liveStatusesPreserveFavoriteOrderAndExcludeUnrelatedChannels() {
        val saved = listOf(pin("3"), pin("1"), pin("2"))
        val live = pin("2").copy(live = true, liveStreamId = "20", viewers = 42, title = "Live")
        val updated = pin("3").copy(login = "renamed", name = "New name", avatarUrl = "https://cdn.example/new.jpg")
        val results = favoriteChannelsWithStatus(saved, listOf(live, pin("4"), updated))
        assertEquals(listOf(updated, pin("1"), live), results)
    }

    @Test fun missingMetadataFallsBackToSavedIdentity() {
        val saved = pin("1")
        val status = saved.copy(live = true, title = "Game", avatarUrl = "", name = "", login = "")
        val result = favoriteChannelsWithStatus(listOf(saved), listOf(status)).single()
        assertEquals(saved.copy(live = true, title = "Game"), result)
    }

    @Test fun recycledLoginCannotResurrectAnOldStream() {
        val old = pin("2").copy(live = true, liveStreamId = "42", title = "Old stream", viewers = 42, imageUrl = "old")
        val other = pin("3").copy(live = true, login = old.login)
        assertEquals(pin("2"), favoriteChannelsWithStatus(listOf(old), listOf(other)).single())
        assertEquals(pin("2"), favoriteChannelsWithStatus(listOf(old), emptyList()).single())
    }
}
