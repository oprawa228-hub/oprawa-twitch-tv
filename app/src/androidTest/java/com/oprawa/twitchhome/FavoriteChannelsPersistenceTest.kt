package com.oprawa.twitchhome

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.oprawa.twitchhome.data.Channel
import com.oprawa.twitchhome.data.FavoriteChannels
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FavoriteChannelsPersistenceTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = app.getSharedPreferences("qa_favorite_channels", Context.MODE_PRIVATE)
    private val isolated = object : ContextWrapper(app) {
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = prefs
    }
    private val identity = "qa-account-favorites"
    private fun channel(id: Int) = Channel(
        "$id", "user$id", "Name $id", "Active stream", "Music", "https://cdn.example/frame.jpg",
        viewers = 123, live = true, avatarUrl = "https://cdn.example/$id.jpg?token=private#fragment",
        liveStreamId = "981", description = "Bio", liveMessage = "Message",
    )

    @Before @After fun resetTestProfile() {
        prefs.edit().clear().apply()
    }

    @Test fun separateProfilesReopenWithoutBroadcastOrSignedLinkData() {
        val account = FavoriteChannels(isolated, identity)
        val guest = FavoriteChannels(isolated, "qa-guest-favorites")
        assertTrue(account.add(channel(1)))
        assertTrue(account.add(channel(2).copy(avatarUrl = "https://u:secret@cdn.example/img")))
        assertFalse(account.add(channel(1).copy(login = "newname")))
        assertTrue(guest.read().isEmpty())
        val saved = FavoriteChannels(isolated, identity).read()
        assertEquals(listOf("2", "1"), saved.map { it.id })
        assertEquals("", saved.first().avatarUrl)
        assertEquals(Channel("1", "user1", "Name 1", "", "", "", live = false,
            avatarUrl = "https://cdn.example/1.jpg"), saved.last())
        val raw = prefs.all.values.single() as String
        val fields = JSONArray(raw).getJSONObject(0).keys().asSequence().toSet()
        assertEquals(setOf("id", "login", "name", "avatarUrl"), fields)
        listOf(identity, "private", "secret", "fragment").forEach { assertFalse(prefs.all.toString().contains(it)) }
        assertTrue(guest.add(channel(1)))
        account.remove("1")
        assertEquals("1", guest.read().single().id)
        assertEquals("2", account.read().single().id)
    }

    @Test fun fullListKeepsOldestUntilExplicitRemoval() {
        val favorites = FavoriteChannels(isolated, identity)
        (1..30).forEach { assertTrue(favorites.add(channel(it))) }
        assertFalse(favorites.add(channel(31)))
        assertEquals((30 downTo 1).map(Int::toString), favorites.read().map { it.id })
        favorites.remove("17")
        assertTrue(favorites.add(channel(31)))
        assertEquals((31 downTo 1).filterNot { it == 17 }.map(Int::toString), favorites.read().map { it.id })
    }

    @Test fun corruptStorageAndInvalidRecordsAreIgnored() {
        val favorites = FavoriteChannels(isolated, identity)
        assertFalse(favorites.add(channel(1).copy(login = "../bad")))
        assertFalse(favorites.add(channel(1).copy(id = "bad/url")))
        assertTrue(favorites.add(channel(1)))
        val key = prefs.all.keys.single()
        val valid = JSONArray(prefs.getString(key, null).orEmpty()).getJSONObject(0)
        val mixed = JSONArray().put("invalid").put(JSONObject().put("id", "2")).put(valid).put(valid)
        prefs.edit().putString(key, mixed.toString()).apply()
        assertEquals("1", favorites.read().single().id)
        for (invalid in listOf("[", "not-json", " ".repeat(100_001))) {
            prefs.edit().putString(key, invalid).apply()
            assertTrue(favorites.read().isEmpty())
        }
        assertTrue(favorites.add(channel(3)))
        favorites.remove("3")
        assertTrue(favorites.read().isEmpty())
    }
}
