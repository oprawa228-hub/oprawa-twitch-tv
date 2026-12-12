package com.oprawa.twitchhome.data

import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class HelixHomeTest {
    private fun channel(id: String, login: String) = Channel(id, login, login, "", "", "", live = true)

    @Test fun streamSnapshotSuppliesIdsWithoutExtraUserRequests() = runTest {
        val requests = mutableListOf<String>()
        val repo = HelixCatalogRepository(get = { endpoint, params ->
            assertEquals("videos", endpoint)
            val id = params.getValue("user_id")
            requests += id
            assertEquals(mapOf("user_id" to id, "first" to "5", "sort" to "time", "type" to "all"), params)
            JSONObject("""{"data":[{"id":"$id","duration":"5m"}],"pagination":{}}""")
        })
        val channels = (1..5).map { channel("$it", "user$it") }
        val videos = recentChannelBroadcasts(channels, repo::homeVideos)
        assertEquals(listOf("1", "2", "3", "4"), requests.sorted())
        assertEquals(channels.take(4).map { it.login }, videos.map { it.channelLogin })
    }

    @Test fun placeholderOrMalformedIdUsesFreshLookupEvenForNumericLogins() = runTest {
        for (row in listOf(channel("123", "123"), channel("", "a"), channel("0", "b"), channel("bad", "c"))) {
            val calls = mutableListOf<String>()
            val repo = HelixCatalogRepository(get = { endpoint, params ->
                calls += endpoint
                if (endpoint == "users") {
                    assertEquals(row.login, params["login"])
                    JSONObject("""{"data":[{"id":"42"}]}""")
                } else {
                    assertEquals("42", params["user_id"])
                    JSONObject("""{"data":[],"pagination":{}}""")
                }
            })
            repo.homeVideos(row)
            assertEquals(listOf("users", "videos"), calls)
        }
    }

    @Test fun fullChannelKeepsItsOwnPageSizeAndCursor() = runTest {
        val repo = HelixCatalogRepository(get = { endpoint, params ->
            if (endpoint == "users") JSONObject("""{"data":[{"id":"99"}]}""")
            else {
                assertEquals("99", params["user_id"])
                assertEquals("30", params["first"])
                assertEquals("next", params["after"])
                JSONObject("""{"data":[],"pagination":{"cursor":"more"}}""")
            }
        })
        assertEquals("more", repo.videosPage("user", "next").nextCursor)
    }
}
