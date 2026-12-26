package com.oprawa.twitchhome

import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.onSizeChanged
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import androidx.tv.material3.Text
import com.oprawa.twitchhome.data.Category
import com.oprawa.twitchhome.data.Channel
import com.oprawa.twitchhome.data.Video
import com.oprawa.twitchhome.ui.CatalogNavigationLayout
import com.oprawa.twitchhome.ui.CatalogScreen
import com.oprawa.twitchhome.ui.FollowingSidebarState
import com.oprawa.twitchhome.ui.NavigationRail
import com.oprawa.twitchhome.ui.TwitchTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger

/** Production sidebar + catalog, real D-pad, controlled subscription updates; no Twitch I/O. */
@RunWith(AndroidJUnit4::class)
class SidebarNavigationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)

    @Test fun movingAcrossDestinationsKeepsTheCatalogUntilOk() = withSidebar { _ ->
        listOf("Каналы", "Главная", "Поиск", "Записи", "Категории").forEach { label ->
            focus(label)
            SystemClock.sleep(350)
            assertFocused(label)
            assertTrue("Focus changed the section at $label", device.hasObject(By.text("Каталог streams")))
        }
        device.pressDPadCenter()
        assertTrue(device.awaitNode(By.text("Каталог categories"), 3_000))
        assertTrue(device.awaitNode(By.focused(true).descStartsWith("Body card,"), 5_000))
        assertFalse(device.hasObject(By.desc("Аккаунт")))
        assertFalse(device.hasObject(By.desc("О приложении")))
    }

    @Test fun homeControlsSwitchTheFeaturedStreamAndSeparateLongOk() = withSidebar { fixture ->
        focus("Главная")
        device.pressDPadRight()
        assertFocused("Смотреть эфир · Body card")
        listOf("Канал · Body card", "Мои каналы", "Предыдущий эфир", "Следующий эфир").forEach {
            device.pressDPadRight()
            assertFocused(it)
        }
        device.pressDPadCenter()
        assertTrue(device.awaitNode(By.desc("Смотреть эфир · Body card 1"), 3_000))
        assertFocused("Следующий эфир")
        repeat(4) { device.pressDPadLeft() }
        assertFocused("Смотреть эфир · Body card 1")
        device.pressDPadCenter()
        instrumentation.waitForIdleSync()
        assertEquals("body1", fixture.played.value)
        assertEquals(1, fixture.shortActions.get())
        device.executeShellCommand("input keyevent --longpress KEYCODE_DPAD_CENTER")
        instrumentation.waitForIdleSync()
        assertEquals(1, fixture.shortActions.get())
        assertEquals(1, fixture.longActions.get())
        assertEquals("body1", fixture.details.value)
    }

    private fun focusStartedRecording() {
        focus("Главная")
        device.pressDPadRight()
        assertFocused("Смотреть эфир · Body card")
        device.pressDPadDown()
        assertFocused("Эфир 1,", prefix = true)
        device.pressDPadDown()
        assertFocused("Тестовая категория")
        device.pressDPadDown()
        assertFocused("Тестовая запись,", prefix = true)
        assertTrue(device.hasObject(By.text("Продолжить просмотр")))
    }

    @Test fun homeShelvesReturnToTheLastFocusedRecordingAfterRailEntry() = withSidebar { fixture ->
        focusStartedRecording()
        device.pressDPadLeft()
        assertFocused("Главная")
        device.pressDPadRight()
        assertFocused("Тестовая запись,", prefix = true)
        device.pressDPadCenter()
        instrumentation.waitForIdleSync()
        assertEquals("record", fixture.played.value)
        device.pressDPadRight()
        assertFocused("Все · Продолжить просмотр")
        device.pressDPadCenter()
        assertTrue(device.awaitNode(By.text("Каталог continue"), 3_000))
        assertFocused("Body card,", prefix = true)
    }

    @Test fun allRecordingsStillOpensTheRegularArchive() = withSidebar { _ ->
        focusStartedRecording()
        device.pressDPadDown()
        assertFocused("Новая запись,", prefix = true)
        device.pressDPadRight()
        assertFocused("Все · Записи")
        device.pressDPadCenter()
        assertTrue(device.awaitNode(By.text("Каталог recordings"), 3_000))
        assertFocused("Body card,", prefix = true)
    }

    @Test fun longOkOnRecordingOnlyOpensOptionsAndShortOkOnlyPlays() = withSidebar { fixture ->
        focusStartedRecording()
        device.executeShellCommand("input keyevent --longpress KEYCODE_DPAD_CENTER")
        instrumentation.waitForIdleSync()
        assertEquals("record", fixture.details.value)
        assertEquals(1, fixture.longActions.get())
        assertEquals(0, fixture.shortActions.get())
        assertFocused("Тестовая запись,", prefix = true)
        device.pressDPadCenter()
        instrumentation.waitForIdleSync()
        assertEquals("record", fixture.played.value)
        assertEquals(1, fixture.shortActions.get())
        assertEquals(1, fixture.longActions.get())
    }

    @Test fun leftFromLowerCatalogRowReturnsToItsSection() = withSidebar { _ ->
        focus("Категории")
        device.pressDPadCenter()
        assertTrue(device.awaitNode(By.text("Каталог categories"), 3_000))
        assertFocused("Body card,", prefix = true)
        device.pressDPadDown()
        device.pressDPadDown()
        assertFocused("Body card 6,", prefix = true)
        device.pressDPadLeft()
        assertFocused("Категории")
        assertTrue(device.hasObject(By.text("Каталог categories")))
        device.pressDPadRight()
        assertFocused("Body card 6,", prefix = true)
    }

    @Test fun expandingMenuMakesRoomAndClosingRestoresCatalog() = withSidebar { fixture ->
        val (before, compactRail) = awaitMenuLayout()
        val initialSizes = fixture.catalogSizeChanges.get()
        assertTrue(initialSizes > 0)
        assertTrue("The first card is underneath the compact menu", before.left > compactRail.right)
        device.pressDPadLeft()
        assertFocused("Рекомендации")
        val (open, openRail) = awaitMenuLayout { it.width() > compactRail.width() }
        assertTrue("The menu did not expand", openRail.width() > compactRail.width())
        assertEquals("Rail must not scale a catalog card", before.width(), open.width())
        assertEquals("Rail must keep the original text baseline", before.top, open.top)
        // Android extends the accessible 41 dp icon to a 48 dp touch target on both
        // sides. Its centre, unlike the right bound, still reflects the actual layout.
        val displacement = open.left - before.left
        val railDelta = openRail.left + openRail.right - compactRail.left - compactRail.right
        assertEquals("The card and menu must move together", railDelta.toDouble(), displacement.toDouble(), 1.0)
        assertEquals("The menu expands by 198 dp", 198.0 * instrumentation.targetContext.resources.displayMetrics.density,
            displacement.toDouble(), 1.0)
        assertTrue("The catalog did not move with the opening menu", open.left > before.left)
        assertTrue("The first card is underneath the menu", open.left > openRail.right)
        device.pressDPadRight()
        assertFocused("Body card,", prefix = true)
        assertTrue(device.awaitNode(By.text("Поиск"), 3_000, present = false))
        val (after, _) = awaitMenuLayout { it == compactRail }
        assertEquals(before, after)
        assertEquals(1, fixture.returns.get())
        assertEquals(0, fixture.confirmations.get())
        assertEquals("Rail animation must reuse the catalog layout", initialSizes, fixture.catalogSizeChanges.get())
        device.pressDPadLeft()
        assertFocused("Рекомендации")
        device.pressDPadCenter()
        assertFocused("Body card,", prefix = true)
        assertEquals(1, fixture.returns.get())
        assertEquals(1, fixture.confirmations.get())
    }

    @Test fun leavingALiveShortcutRestoresContentWithoutSelectingSettings() = withSidebar { _ ->
        focus("Charlie, в эфире", prefix = true)
        assertTrue(device.awaitNode(By.text("Предпросмотр Charlie"), 3_000))
        device.pressDPadDown()
        assertFocused("Настройки")
        assertTrue(device.awaitNode(By.text("Каталог streams"), 3_000))
        focus("Категории")
        SystemClock.sleep(350)
        assertTrue(device.hasObject(By.text("Каталог streams")))
    }

    @Test fun refreshKeepsLiveFocusThenHandsOffToNeighbourAndBackRestoresOrigin() = withSidebar { fixture ->
        focus("Bravo, в эфире", prefix = true)
        assertTrue(device.awaitNode(By.text("Предпросмотр Bravo"), 3_000))
        fixture.update(listOf(charlie, bravo.copy(viewers = 900), alpha, offline))
        assertTrue("The reordered subscription snapshot was not rendered",
            device.awaitNode(By.desc("Bravo, в эфире, 900 зрителей"), 3_000))
        assertFocused("Bravo, в эфире", prefix = true)
        assertFalse("Offline subscriptions must not occupy the live sidebar", device.hasObject(By.descStartsWith("Offline,")))
        fixture.update(listOf(charlie, bravo.copy(live = false), alpha, offline))
        assertFocused("Charlie, в эфире", prefix = true)
        assertFalse(device.hasObject(By.descStartsWith("Bravo,")))
        assertTrue(device.awaitNode(By.text("Предпросмотр Charlie"), 3_000))
        assertEquals(0, fixture.shortActions.get())
        assertEquals(0, fixture.longActions.get())
        device.pressBack()
        assertTrue("A transient focus loss discarded the original catalog",
            device.awaitNode(By.text("Каталог streams"), 5_000))
        assertTrue(device.awaitNode(By.focused(true).descStartsWith("Body card,"), 5_000))
    }

    @Test fun onlyConfirmedLiveFavoritesLeadBothCompactAndExpandedLists() = withSidebar { fixture ->
        instrumentation.runOnMainSync {
            fixture.following.value = fixture.following.value.copy(
                favoriteIds = setOf(offline.id, bravo.id, charlie.id), unknownStatusIds = setOf(bravo.id))
        }
        assertTrue(device.awaitNode(By.descStartsWith("Bravo,"), 3_000, present = false))
        assertFalse(device.hasObject(By.descStartsWith("Offline,")))
        val first = requireNotNull(device.findObject(By.descStartsWith("Charlie, в эфире"))).visibleBounds
        val second = requireNotNull(device.findObject(By.descStartsWith("Alpha, в эфире"))).visibleBounds
        assertTrue("Online favorite should precede other streams in compact mode", first.top < second.top)
        assertFocused("Body card,", prefix = true)
        device.pressDPadLeft()
        assertFocused("Рекомендации")
        device.pressDPadDown()
        assertFocused("Charlie, в эфире", prefix = true)
        assertFalse(device.hasObject(By.descStartsWith("Bravo,")))
        assertFalse(device.hasObject(By.descStartsWith("Offline,")))
        device.pressDPadDown()
        assertFocused("Alpha, в эфире", prefix = true)
        device.pressDPadDown()
        assertFocused("Настройки")
        device.pressDPadUp()
        device.pressDPadUp()
        assertFocused("Charlie, в эфире", prefix = true)
        device.pressDPadCenter()
        assertTrue(device.awaitNode(By.text("Открыт эфир charlie"), 3_000))
        assertEquals(1, fixture.shortActions.get())
        assertEquals(0, fixture.longActions.get())
    }

    @Test fun lastStreamEndingMovesFocusToSettingsAndEmptyRailSkipsTheGap() = withSidebar { fixture ->
        focus("Charlie, в эфире", prefix = true)
        fixture.update(listOf(alpha, bravo, charlie.copy(live = false), offline))
        assertFocused("Bravo, в эфире", prefix = true)
        instrumentation.runOnMainSync {
            fixture.following.value = fixture.following.value.copy(
                channels = listOf(bravo, alpha.copy(live = false), offline),
                unknownStatusIds = setOf(bravo.id))
        }
        assertFocused("Настройки")
        listOf(alpha, bravo, charlie, offline).forEach {
            assertFalse(device.hasObject(By.descStartsWith("${it.name},")))
        }
        assertFalse(device.hasObject(By.text("Нет подписок")))
        device.pressDPadUp()
        assertFocused("Рекомендации")
        device.pressDPadDown()
        assertFocused("Настройки")
        fixture.update(listOf(alpha, offline))
        assertTrue(device.awaitNode(By.descStartsWith("Alpha, в эфире"), 3_000))
        assertFocused("Настройки")
        device.pressDPadUp()
        assertFocused("Alpha, в эфире", prefix = true)
        assertEquals(0, fixture.shortActions.get())
        assertEquals(0, fixture.longActions.get())
    }

    @Test fun endingStreamDuringOkDoesNotOpenItsReplacement() = withSidebar { fixture ->
        focus("Bravo, в эфире", prefix = true)
        val downTime = SystemClock.uptimeMillis()
        instrumentation.sendKeySync(AndroidKeyEvent(downTime, downTime,
            AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_CENTER, 0))
        try {
            fixture.update(listOf(alpha, charlie))
            assertFocused("Charlie, в эфире", prefix = true)
        } finally {
            instrumentation.sendKeySync(AndroidKeyEvent(downTime, SystemClock.uptimeMillis(),
                AndroidKeyEvent.ACTION_UP, AndroidKeyEvent.KEYCODE_DPAD_CENTER, 0))
        }
        instrumentation.waitForIdleSync()
        assertEquals(0, fixture.shortActions.get())
        assertEquals(0, fixture.longActions.get())
        device.pressDPadCenter()
        assertTrue(device.awaitNode(By.text("Открыт эфир charlie"), 3_000))
        assertEquals(1, fixture.shortActions.get())
    }

    @Test fun quickChannelOkAndLongOkHaveSeparateActions() = withSidebar { fixture ->
        focus("Alpha, в эфире", prefix = true)
        device.pressDPadCenter()
        assertTrue(device.awaitNode(By.text("Открыт эфир alpha"), 3_000))
        assertEquals(1, fixture.shortActions.get())
        assertEquals(0, fixture.longActions.get())
        // The harness retains the real rail so both physical actions can be observed independently.
        focus("Alpha, в эфире", prefix = true)
        device.executeShellCommand("input keyevent --longpress KEYCODE_DPAD_CENTER")
        assertTrue("Long OK did not invoke channel details",
            device.awaitNode(By.text("Открыт канал alpha"), 3_000))
        assertEquals("Long OK also performed the short action", 1, fixture.shortActions.get())
        assertEquals("Long OK must invoke details exactly once", 1, fixture.longActions.get())
    }

    private fun withSidebar(check: (Fixture) -> Unit) {
        val fixture = Fixture()
        ActivityScenario.launch(CatalogFocusHostActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    TwitchTheme {
                        var route by remember { mutableStateOf("streams") }
                        var origin by remember { mutableStateOf<String?>(null) }
                        var railOwnsFocus by remember { mutableStateOf(false) }
                        var userNavigated by remember { mutableStateOf(false) }
                        var generation by remember { mutableLongStateOf(0L) }
                        var preview by remember { mutableStateOf<Channel?>(null) }
                        var action by remember { mutableStateOf("") }
                        val selections = remember { mutableStateMapOf<String, String>() }
                        BackHandler(enabled = origin != null) {
                            route = requireNotNull(origin)
                            origin = null
                            preview = null
                            userNavigated = false
                            railOwnsFocus = false
                            generation++
                        }
                        CatalogNavigationLayout(Modifier.onPreviewKeyEvent {
                            if (it.nativeKeyEvent.action == AndroidKeyEvent.ACTION_DOWN &&
                                it.nativeKeyEvent.keyCode in listOf(AndroidKeyEvent.KEYCODE_DPAD_UP,
                                    AndroidKeyEvent.KEYCODE_DPAD_DOWN, AndroidKeyEvent.KEYCODE_DPAD_LEFT,
                                    AndroidKeyEvent.KEYCODE_DPAD_RIGHT)) userNavigated = true
                            false
                        }, rail = { needsFocus ->
                            NavigationRail(selected = preview?.let { "live:${it.id}" } ?: route,
                                needsInitialFocus = needsFocus, allowExpand = userNavigated,
                                accountName = "Fixture", following = fixture.following.value,
                                onFocusOwnership = { railOwnsFocus = it },
                                onChannelFocusChanged = { if (it == null) preview = null },
                                onReturnToSelected = {
                                    fixture.returns.incrementAndGet()
                                    userNavigated = false
                                    origin = null
                                    preview = null
                                    generation++
                                },
                                onSelect = { section ->
                                    fixture.confirmations.incrementAndGet()
                                    userNavigated = false
                                    origin = null
                                    preview = null
                                    route = section
                                    generation++
                                },
                                onChannelPreview = { channel ->
                                    if (userNavigated) {
                                        if (origin == null) origin = route
                                        preview = channel
                                    }
                                },
                                onChannelSelect = { fixture.shortActions.incrementAndGet(); action = "Открыт эфир ${it.id}" },
                                onChannelDetails = { fixture.longActions.incrementAndGet(); action = "Открыт канал ${it.id}" })
                        }) {
                            Column(Modifier.fillMaxSize().onSizeChanged { fixture.catalogSizeChanges.incrementAndGet() }) {
                                if (action.isNotBlank()) Text(action)
                                val channel = preview
                                if (channel != null) Text("Предпросмотр ${channel.name}")
                                else key(route) {
                                    val home = route == "home"
                                    CatalogScreen(title = "Каталог $route", channels = if (home) homeCards else bodyCards,
                                        home = home, homeFollowing = fixture.following.value.channels,
                                        categories = if (home) listOf(Category("one", "Тестовая категория", "")) else emptyList(),
                                        videos = if (home) listOf(
                                            Video("record", "Тестовая запись", "", 120, "vod", "body"),
                                            Video("fresh", "Новая запись", "", 180, "vod", "body"),
                                        ) else emptyList(),
                                        historyKeys = setOf("record"), playbackPositions = mapOf("record" to 60_000L),
                                        onHomeFollowing = { route = "following" },
                                        onHomeContinue = { route = "continue" },
                                        onHomeRecords = { route = "recordings" },
                                        busy = false, error = null, selectedKey = { selections[route] },
                                        onFocused = { selections[route] = it }, revision = generation,
                                        allowFocusRestore = !railOwnsFocus || !userNavigated,
                                        onChannel = { fixture.shortActions.incrementAndGet(); fixture.played.value = it.id },
                                        onChannelDetails = { fixture.longActions.incrementAndGet(); fixture.details.value = it.id },
                                        onCategory = {},
                                        onVideo = { fixture.shortActions.incrementAndGet(); fixture.played.value = it.id },
                                        onVideoOptions = { fixture.longActions.incrementAndGet(); fixture.details.value = it.id },
                                        onRetry = {})
                                }
                            }
                        }
                    }
                }
            }
            assertTrue(device.awaitNode(By.focused(true).descStartsWith("Body card,"), 5_000))
            check(fixture)
        }
    }

    private fun awaitMenuLayout(ready: (Rect) -> Boolean = { true }): Pair<Rect, Rect> {
        // UiAutomator's idle signal may arrive before Compose starts the first animation frame.
        val deadline = SystemClock.elapsedRealtime() + 6_000
        var stableSince = 0L
        var previous: Pair<Rect, Rect>? = null
        while (SystemClock.elapsedRealtime() < deadline) {
            try {
                refreshAccessibility()
                val card = device.findObject(By.descStartsWith("Body card,"))?.visibleBounds
                val rail = device.findObject(By.desc("Рекомендации"))?.visibleBounds
                if (card != null && rail != null) {
                    val layout = card to rail
                    if (layout != previous) {
                        previous = layout
                        stableSince = SystemClock.elapsedRealtime()
                    } else if (ready(rail) && SystemClock.elapsedRealtime() - stableSince >= 250) {
                        return layout
                    }
                }
            } catch (_: StaleObjectException) {
                previous = null
            }
            SystemClock.sleep(40)
        }
        throw AssertionError("The menu layout did not settle. Last card and rail bounds: $previous")
    }

    private fun focus(description: String, prefix: Boolean = false) {
        val visited = mutableListOf<String>()
        repeat(20) {
            refreshAccessibility()
            val target = device.findObject(if (prefix) By.descStartsWith(description) else By.desc(description))
                ?: throw AssertionError("No sidebar target $description")
            if (ownsRemoteFocus(target)) return
            // Enter with Left, then navigate using the actual focused rail item.
            val current = focusedRailItem(device)
            val before = current?.contentDescription
            visited += before ?: "<каталог>"
            when {
                current == null -> device.pressDPadLeft()
                current.visibleBounds.centerY() > target.visibleBounds.centerY() -> device.pressDPadUp()
                else -> device.pressDPadDown()
            }
            // Accessibility focus is updated asynchronously, even when the main looper is idle.
            val start = SystemClock.elapsedRealtime()
            while (SystemClock.elapsedRealtime() - start < 600) {
                if (focusedRailItem(device)?.contentDescription != before) break
                SystemClock.sleep(25)
            }
        }
        throw AssertionError("D-pad did not reach $description. Visited $visited")
    }

    private fun assertFocused(description: String, prefix: Boolean = false) {
        val deadline = SystemClock.elapsedRealtime() + 4_000
        while (SystemClock.elapsedRealtime() < deadline) {
            refreshAccessibility()
            val target = device.findObject(if (prefix) By.descStartsWith(description) else By.desc(description))
            if (target != null && ownsRemoteFocus(target)) return
            SystemClock.sleep(40)
        }
        assertTrue("Focus did not stay/restore on $description", false)
    }

    private inner class Fixture {
        val returns = AtomicInteger()
        val confirmations = AtomicInteger()
        val catalogSizeChanges = AtomicInteger()
        val shortActions = AtomicInteger()
        val longActions = AtomicInteger()
        val played = mutableStateOf("")
        val details = mutableStateOf("")
        val following = mutableStateOf(FollowingSidebarState(listOf(alpha, bravo, charlie, offline),
            signedIn = true, initialized = true))
        fun update(channels: List<Channel>) = instrumentation.runOnMainSync {
            following.value = following.value.copy(channels = channels)
        }
    }

    private companion object {
        val alpha = Channel("alpha", "alpha", "Alpha", "One", "Game", "", viewers = 10)
        val bravo = Channel("bravo", "bravo", "Bravo", "Two", "Game", "", viewers = 20)
        val charlie = Channel("charlie", "charlie", "Charlie", "Three", "Game", "", viewers = 30)
        val offline = Channel("offline", "offline", "Offline", "", "", "", live = false)
        val body = Channel("body", "body", "Body card", "Navigation fixture", "Game", "")
        val bodyCards = listOf(body) + (1..8).map { index ->
            body.copy(id = "body$index", login = "body$index", name = "Body card $index")
        }
        val homeCards = bodyCards.mapIndexed { index, card -> card.copy(title = "Эфир $index") }
    }
}
