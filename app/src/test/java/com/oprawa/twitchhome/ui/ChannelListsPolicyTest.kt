package com.oprawa.twitchhome.ui

import com.oprawa.twitchhome.data.Channel
import org.junit.Assert.*
import org.junit.Test

class ChannelListsPolicyTest {
    @Test fun guestAlwaysSeesLocalChannelsOnly() {
        listOf("", "live", "favorites", "unknown").forEach { value ->
            assertEquals(ChannelList.Favorites, ChannelList.from(value,false))
        }
        assertEquals(ChannelList.All, ChannelList.from("",true))
        assertEquals(ChannelList.Live, ChannelList.from("live",true))
        assertEquals(ChannelList.Favorites, ChannelList.from("favorites",true))
    }

    @Test fun removalPrefersTheNextCardThenThePreviousOne() {
        val channels = listOf("1","2","3").map { Channel(it,"login$it",it,"","","") }
        assertEquals("channel:2", nextFavoriteKey(channels,"1"))
        assertEquals("channel:3", nextFavoriteKey(channels,"2"))
        assertEquals("channel:2", nextFavoriteKey(channels,"3"))
        assertNull(nextFavoriteKey(channels.take(1),"1"))
        assertNull(nextFavoriteKey(channels,"4"))
    }
}
