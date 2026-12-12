package com.oprawa.twitchhome.data

import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class FavoriteStatusTest {
    private val requests = CopyOnWriteArrayList<Request>()

    private fun repository(reply: String, status: Int = 200) = TwitchRepository(
        OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests.add(request)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(status).message("Fixture").body(reply.toResponseBody()).build()
        }.build(),
    )

    @Test fun noNetworkCallForEmptyOrInvalidLogins() = runTest {
        val repository = repository("unexpected")
        assertTrue(repository.favoriteStatuses(emptyList()).isEmpty())
        assertTrue(repository.favoriteStatuses(listOf("", " ", "name-with-dashes", "x".repeat(26), "quote\"")).isEmpty())
        assertTrue(requests.isEmpty())
    }

    @Test fun sendsOneAnonymousQueryWithAtMostThirtyUniqueLoginsAsVariables() = runTest {
        val names = listOf(" example ", "EXAMPLE", "bad/name") + (1..40).map { "user_$it" }
        val result = repository("""{"data":{"users":[null]}}""").favoriteStatuses(names)
        assertTrue(result.isEmpty())
        val request = requests.single()
        assertEquals("https://gql.twitch.tv/gql", request.url.toString())
        assertNull(request.header("Authorization"))
        assertNull(request.header("Cookie"))
        val json = JSONObject(Buffer().also { request.body!!.writeTo(it) }.readUtf8())
        val query = json.getString("query")
        assertTrue(query.contains("users(logins:\$logins)"))
        assertFalse(query.contains("example"))
        val logins = json.getJSONObject("variables").getJSONArray("logins")
        assertEquals(listOf("example") + (1..29).map { "user_$it" },
            (0 until logins.length()).map { logins.getString(it) })
    }

    @Test fun liveAndOfflineResponsesAreMatchedByLoginInLocalOrder() = runTest {
        val reply = """{"data":{"users":[
            {"id":"2","login":"offline","displayName":"Offline","profileImageURL":"avatar2","stream":null},
            null,
            {"id":"3","login":"unrequested","stream":null},
            {"id":"1","login":"LIVE","displayName":"Live","profileImageURL":"avatar1","stream":{
                "id":"stream1","viewersCount":42,"title":"Broadcast","game":{"name":"Music"},"previewImageURL":"poster"
            }},
            {"id":"1","login":"live","stream":null}
        ]}}"""
        val result = repository(reply).favoriteStatuses(listOf("live", "missing", "Offline", "LIVE"))
        assertEquals(listOf("live", "offline"), result.map { it.login })
        val stream = result.first()
        assertTrue(stream.live)
        assertEquals("stream1", stream.liveStreamId)
        assertEquals("Music", stream.category)
        assertEquals("Broadcast", stream.title)
        assertEquals("avatar1", stream.avatarUrl)
        assertEquals("poster", stream.imageUrl)
        assertEquals(42, stream.viewers)
        assertFalse(result.last().live)
        assertEquals("avatar2", result.last().imageUrl)
    }

    @Test fun invalidRowsDoNotTurnIntoFalseOfflineOrHideValidNeighbours() {
        val raw = """{"data":{"users":[
            {"login":"a","stream":null},
            {"id":"1","login":"b"},
            {"id":"2","login":"c","stream":false},
            {"id":"3","login":"d","stream":{}},
            {"id":"4","login":"e","stream":null}
        ]}}"""
        val result = TwitchJson.favoriteStatuses(raw, listOf("a", "b", "c", "d", "e"))
        assertEquals(listOf("e"), result.map { it.login })
    }

    @Test fun graphQlErrorScopedToOneUserDoesNotInvalidateOtherStatuses() {
        val raw = """{"errors":[{"path":["users",1,"stream"]}],"data":{"users":[
            {"id":"1","login":"a","stream":null},{"id":"2","login":"b","stream":null}
        ]}}"""
        val result = TwitchJson.favoriteStatuses(raw, listOf("a", "b"))
        assertEquals(listOf("a"), result.map { it.login })
        // Ordinary catalogue and playback responses remain strict.
        assertEquals(TwitchError.SERVICE, assertThrows(TwitchException::class.java) { TwitchJson.data(raw) }.reason)
    }

    @Test fun malformedOrWhollyFailedResponsesAreNotSuccessfulRefreshes() {
        for (raw in listOf(
            "<html>", """{"data":{"users":null}}""", """{"data":{"users":{}}}""",
            """{"data":{"users":[{"id":"1","login":"a"}]}}""",
            """{"errors":[{"path":["users",0]}],"data":{"users":[null]}}""",
            """{"errors":[{"message":"down"}],"data":{"users":[{"id":"1","login":"a","stream":null}]}}""",
            """{"errors":[{"path":["users",10]}],"data":{"users":[]}}""",
        )) {
            val failure = assertThrows(TwitchException::class.java) { TwitchJson.favoriteStatuses(raw, listOf("a")) }
            assertEquals(TwitchError.SERVICE, failure.reason)
        }
    }

    @Test fun accessDeniedAndRateLimitsRetainSafeTypedErrors() = runTest {
        val reply = """{"errors":[{"message":"PRIVATE","extensions":{"code":"FORBIDDEN"}}],"data":null}"""
        val denied = assertThrows(TwitchException::class.java) { TwitchJson.favoriteStatuses(reply, listOf("a")) }
        assertEquals(TwitchError.ACCESS_DENIED, denied.reason)
        assertFalse(denied.message.orEmpty().contains("PRIVATE"))
        val limited = runCatching { repository("PRIVATE", 429).favoriteStatuses(listOf("a")) }.exceptionOrNull()
        assertEquals(TwitchError.RATE_LIMITED, (limited as TwitchException).reason)
    }
}
