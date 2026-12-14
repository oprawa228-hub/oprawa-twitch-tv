package com.oprawa.twitchhome

import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import com.oprawa.twitchhome.data.Channel
import com.oprawa.twitchhome.ui.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger

/** Real TV focus with a synthetic followed feed. No user login, no network. */
@RunWith(AndroidJUnit4::class)
class ChannelListsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val channels = (1..6).map { Channel("$it", "test$it", "Test $it", "Broadcast", "Test", "", live = it <= 3) }

    private fun expectCard(id: Int) {
        if (!device.awaitNode(By.focused(true).descStartsWith("Test $id,"), 4_000)) {
            val current = device.findObject(By.focused(true))
            fail("Card $id should have focus. Actual ${current?.contentDescription} ${current?.children?.map { it.text }}")
        }
    }

    private fun expectButton(label: String) {
        assertTrue("Remote focus expected on $label",
            device.awaitNode(By.focused(true).hasDescendant(By.text(label)), 4_000))
    }

    private fun withScreen(content: @Composable () -> Unit, check: () -> Unit) {
        ActivityScenario.launch(CatalogFocusHostActivity::class.java).use { scenario ->
            scenario.onActivity { activity -> activity.setContent { TwitchTheme { content() } } }
            check()
        }
    }

    @Test fun liveFilterExcludesOfflineAndDoesNotLoseFocusWhenAnEventEnds() {
        val feed = mutableStateOf(channels)
        withScreen({
            var tab by remember { mutableStateOf(ChannelList.All) }
            val rows = feed.value
            val live = rows.filter { it.live }
            val visible = when(tab) {
                ChannelList.All -> rows
                ChannelList.Live -> live
                ChannelList.Favorites -> listOf(channels.last())
            }
            key(tab) {
                var selected by remember { mutableStateOf<String?>(null) }
                CatalogScreen("Каналы", channels=visible, selectedKey={ selected }, busy=false, error=null,
                    onFocused={selected=it}, onCategory={}, onVideo={}, onChannel={}, onRetry={},
                    previewEnabled=false, channelHeader={
                        ChannelTabs(tab,true,rows.size,live.size,1,visible.isEmpty(),{tab=it},{})
                    })
            }
        }) {
            expectCard(1)
            device.pressDPadUp()
            expectButton("Все · 6")
            device.pressDPadRight()
            expectButton("В эфире · 3")
            device.pressDPadCenter()
            expectCard(1)
            assertFalse(device.hasObject(By.descStartsWith("Test 4,")))
            device.pressDPadRight()
            expectCard(2)
            instrumentation.runOnMainSync { feed.value = channels.map { if(it.id=="2") it.copy(live=false) else it } }
            expectCard(3)
            instrumentation.runOnMainSync { feed.value = channels.map { it.copy(live=false) } }
            expectButton("В эфире · 0")
            device.pressDPadRight()
            expectButton("Избранное · 1")
            device.pressDPadCenter()
            expectCard(6)
            assertTrue(device.hasObject(By.descContains("Не в эфире")))
        }
    }

    @Test fun retryReturnsToTheSameFavoriteWithNoChangeOfIds() {
        withScreen({
            var error by remember { mutableStateOf<String?>("Нет данных") }
            var selected by remember { mutableStateOf<String?>("channel:3") }
            CatalogScreen("Каналы",channels=channels.take(3),busy=false,error=error,selectedKey={ selected },
                onChannel={}, onCategory={}, onVideo={}, onFocused={selected=it}, onRetry={error=null},
                channelHeader={ ChannelTabs(ChannelList.Favorites,false,0,0,3,false,{},{}) })
        }) {
            expectCard(3)
            device.pressDPadUp()
            expectButton("Повторить")
            device.pressDPadCenter()
            expectCard(3)
        }
    }

    @Test fun homeHeartDistinguishesShortAndHeldOkAndTracksTheSelectedHero() {
        val opened = AtomicInteger()
        val toggled = mutableListOf<String>()
        withScreen({
            var ids by remember { mutableStateOf(emptySet<String>()) }
            CatalogScreen("Главная",home=true,channels=channels,selectedKey={ null },busy=false,error=null,
                onFocused={},onChannel={},onCategory={},onVideo={},onRetry={},previewEnabled=false,
                onHomeFollowing={opened.incrementAndGet()},favoriteIds=ids,onFavorite={ch ->
                    toggled += ch.id
                    ids = if(ch.id in ids) ids - ch.id else ids + ch.id
                })
        }) {
            assertTrue(device.awaitNode(By.focused(true).desc("Смотреть эфир · Test 1"),4000))
            device.pressDPadRight()
            device.pressDPadRight()
            assertTrue(device.awaitNode(By.focused(true).desc("Избранное"),4000))
            device.executeShellCommand("input keyevent --longpress KEYCODE_DPAD_CENTER")
            assertTrue(device.awaitNode(By.textContains("убрать канал из избранного"),4000))
            assertEquals(0, opened.get())
            assertEquals(listOf("1"), toggled)
            device.pressDPadCenter()
            instrumentation.waitForIdleSync()
            assertEquals(1,opened.get())
            device.pressDPadRight()
            device.pressDPadRight()
            device.pressDPadCenter()
            assertTrue(device.awaitNode(By.desc("Смотреть эфир · Test 2"),4000))
            device.pressDPadLeft()
            device.pressDPadLeft()
            assertTrue(device.awaitNode(By.textContains("добавить канал в избранное"),4000))
            device.executeShellCommand("input keyevent --longpress KEYCODE_DPAD_CENTER")
            assertTrue(device.awaitNode(By.textContains("убрать канал из избранного"),4000))
            assertEquals(listOf("1","2"), toggled)
            assertEquals(1, opened.get())
        }
    }

    @Test fun emptyGuestListOffersSearchAndSignInWithoutOpeningAnAccountByItself() {
        val searches = AtomicInteger()
        val signIns = AtomicInteger()
        withScreen({
            CatalogScreen("Каналы", channels=emptyList(), selectedKey={ null }, busy=false, error=null,
                onFocused={}, onCategory={}, onVideo={}, onChannel={}, onRetry={}, previewEnabled=false,
                channelHeader={ ChannelTabs(ChannelList.Favorites,false,0,0,0,false,{},{signIns.incrementAndGet()}) },
                emptyContent={ EmptyFavorites(true) { searches.incrementAndGet() } })
        }) {
            expectButton("Найти канал")
            device.pressDPadCenter()
            instrumentation.waitForIdleSync()
            assertEquals(1,searches.get())
            assertEquals(0,signIns.get())
            device.pressDPadUp()
            if (device.awaitNode(By.focused(true).hasDescendant(By.text("Избранное · 0")),500))
                device.pressDPadRight()
            expectButton("Войти в Twitch")
            device.pressDPadCenter()
            instrumentation.waitForIdleSync()
            assertEquals(1,signIns.get())
        }
    }
}
