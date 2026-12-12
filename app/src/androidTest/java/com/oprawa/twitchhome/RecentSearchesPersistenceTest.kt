package com.oprawa.twitchhome

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.oprawa.twitchhome.data.RecentSearches
import org.json.JSONArray
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RecentSearchesPersistenceTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = app.getSharedPreferences("qa_recent_searches", Context.MODE_PRIVATE)
    private val isolated = object : ContextWrapper(app) {
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = prefs
    }
    private val identity = "qa-account-searches"

    @Before @After fun resetTestProfile() {
        prefs.edit().clear().apply()
    }

    @Test fun reopeningAndClearingAProfileCannotAffectOtherViewers() {
        val viewer = RecentSearches(isolated, identity)
        val guest = RecentSearches(isolated, "qa-guest-searches")
        viewer.add("  Поиск  🐾 ")
        guest.add("Music")
        val reopened = RecentSearches(isolated, identity)
        assertEquals(listOf("Поиск 🐾"), reopened.read())
        assertFalse(prefs.all.toString().contains(identity))
        reopened.clear()
        assertTrue(viewer.read().isEmpty())
        assertEquals(listOf("Music"), guest.read())
        guest.remove(" MUSIC ")
        assertTrue(prefs.all.isEmpty())
    }

    @Test fun repeatSearchMovesToFrontWithoutEvictingAnExtraTerm() {
        val history = RecentSearches(isolated, identity)
        history.add("\u2003\n")
        assertTrue(prefs.all.isEmpty())
        (1..9).forEach { history.add("Игра $it") }
        assertEquals((9 downTo 2).map { "Игра $it" }, history.read())
        history.add(" иГрА\t5 ")
        assertEquals(listOf("иГрА 5") + (9 downTo 2).filterNot { it == 5 }.map { "Игра $it" }, history.read())
        history.remove("ИГРА  5")
        assertEquals((9 downTo 2).filterNot { it == 5 }.map { "Игра $it" }, history.read())
    }

    @Test fun badStorageIsRecoverableAndPartiallyValidRowsAreSanitized() {
        val history = RecentSearches(isolated, identity)
        history.add("seed")
        val key = prefs.all.keys.single()
        val mixed = JSONArray().put(7).put(false).put("  Мир  ").put("мир").put("\t").put("💡".repeat(101))
        prefs.edit().putString(key, mixed.toString()).apply()
        assertEquals(listOf("Мир", "💡".repeat(100)), history.read())
        prefs.edit().putInt(key, 1).apply()
        assertTrue(history.read().isEmpty())
        for (invalid in listOf("[", "{}", " ".repeat(15_000) + "[\"old\"]")) {
            prefs.edit().putString(key, invalid).apply()
            assertTrue(history.read().isEmpty())
        }
        history.add("новый")
        assertEquals(listOf("новый"), history.read())
    }
}
