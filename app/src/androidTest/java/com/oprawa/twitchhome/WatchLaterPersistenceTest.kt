package com.oprawa.twitchhome

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.oprawa.twitchhome.data.ResumeCards
import com.oprawa.twitchhome.data.Video
import com.oprawa.twitchhome.data.WatchLater
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WatchLaterPersistenceTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val testPrefs = app.getSharedPreferences("qa_watch_later", Context.MODE_PRIVATE)
    private val isolated = object : ContextWrapper(app) {
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = testPrefs
    }
    private val fixture = "qa-account-bookmarks"
    private fun vod(id: Int) = Video(
        "$id", "Запись $id", "https://cdn.example/$id.jpg?token=private#fragment", 300, "vod", "test",
    )

    @Before @After fun resetTestProfile() {
        testPrefs.edit().clear().apply()
    }

    @Test fun bookmarksSurviveReopeningAndStayPrivateToTheProfile() {
        val viewer = WatchLater(isolated, fixture)
        assertTrue(viewer.toggle(vod(1)))
        assertTrue(viewer.toggle(vod(2).copy(imageUrl = "https://user:secret@cdn.example/2.jpg")))
        val reopened = WatchLater(isolated, fixture)
        assertEquals(listOf("2", "1"), reopened.read().map { it.id })
        assertEquals("https://cdn.example/1.jpg", reopened.read().last().imageUrl)
        assertTrue(reopened.read().first().imageUrl.isEmpty())
        assertTrue(WatchLater(isolated, "qa-guest-bookmarks").read().isEmpty())
        val raw = testPrefs.all.toString()
        listOf(fixture, "private", "fragment", "secret").forEach { assertFalse(raw.contains(it)) }
        assertFalse(reopened.toggle(vod(1).copy(kind = "clip")))
        assertFalse(reopened.toggle(vod(3).copy(id = "bad/url")))
        assertEquals(2, viewer.read().size)
        assertFalse(reopened.toggle(vod(1).copy(title = "Updated title")))
        assertEquals("2", viewer.read().single().id)
        assertFalse(viewer.toggle(vod(2)))
        assertTrue(reopened.read().isEmpty())
    }

    @Test fun fullListDoesNotEvictAndFreesOneSlotOnRemoval() {
        val viewer = WatchLater(isolated, fixture)
        assertTrue(viewer.toggle(vod(1)))
        val key = testPrefs.all.keys.single()
        val full = (1..100).map(::vod)
        testPrefs.edit().putString(key, ResumeCards.toJson(full, WatchLater.LIMIT)).apply()
        assertFalse(viewer.toggle(vod(101)))
        assertEquals(full.map { it.id }, viewer.read().map { it.id })
        assertFalse(viewer.toggle(vod(1)))
        assertTrue(viewer.toggle(vod(101)))
        assertEquals(listOf("101") + (2..100).map(Int::toString), viewer.read().map { it.id })
    }
}
