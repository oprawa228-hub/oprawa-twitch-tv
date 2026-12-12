package com.oprawa.twitchhome.data

import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeLoadingTest {
    @Test fun guestHomeRequestsOnlyItsShareOfEachArchiveAndKeepsChannelPageIntact() = runTest {
        val requests = CopyOnWriteArrayList<Pair<String, Int>>()
        val repository = TwitchRepository(OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val body = JSONObject(Buffer().also { request.body!!.writeTo(it) }.readUtf8())
            val login = body.getJSONObject("variables").getString("login")
            val limit = Regex("videos[(]first:([0-9]+),sort:TIME[)]").find(body.getString("query"))
                ?.groupValues?.get(1)?.toInt() ?: 0
            requests.add(login to limit)
            val edges = (1..limit).joinToString(",") { """{"node":{"id":"$login$it"}}""" }
            val json = """{"data":{"user":{"videos":{"edges":[$edges]}}}}"""
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(json.toResponseBody("application/json".toMediaType())).build()
        }.build())

        val logins = listOf("a", "b", "c", "d", "e")
        val channels = logins.map { Channel(it, it, it, "", "", "", live = true) }
        val home = recentBroadcasts(channels, repository::homeVideos)
        assertEquals(logins.take(4).map { it to 5 }, requests.sortedBy { it.first })
        assertEquals((1..5).flatMap { n -> logins.take(4).map { "$it$n" } }, home.map { it.id })
        assertEquals(30, repository.videos("a").size)
        assertEquals("a" to 30, requests.last())
    }
}
