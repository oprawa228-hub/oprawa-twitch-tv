package com.oprawa.twitchhome

import android.os.SystemClock
import android.graphics.Rect
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.oprawa.twitchhome.data.CatalogPage
import com.oprawa.twitchhome.data.CatalogPager
import com.oprawa.twitchhome.data.Channel
import com.oprawa.twitchhome.data.Video
import com.oprawa.twitchhome.ui.CatalogScreen
import com.oprawa.twitchhome.ui.NavigationRail
import com.oprawa.twitchhome.ui.CatalogNavigationLayout
import com.oprawa.twitchhome.ui.TvAction
import com.oprawa.twitchhome.ui.TwitchTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/** Production Compose controls + real remote input; deterministic page data, no Twitch/network. */
@RunWith(AndroidJUnit4::class)
class CatalogFocusTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)

    @Test fun changingArchiveRestoresSameColumnAndKeepsRemoteWorking() {
        fun video(id: String) = Video(id, "Record $id", "", 60, "vod", "fixture")
        val videos = mutableStateOf(listOf(video("1"), video("2"), video("3")))
        val selected = mutableStateOf<String?>("video:2")
        ActivityScenario.launch(CatalogFocusHostActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    TwitchTheme {
                        CatalogScreen(title = "Home", home = true, channels = channels,
                            videos = videos.value, selectedKey = { selected.value }, busy = false, error = null,
                            onFocused = { selected.value = it }, onChannel = {}, onCategory = {}, onVideo = {}, onRetry = {})
                    }
                }
            }
            fun expect(id: String) {
                if (!device.awaitNode(By.focused(true).descStartsWith("Record $id,"), 5_000)) {
                    throw AssertionError("Expected record $id, selected=${selected.value}, " +
                        "focus=${device.findObject(By.focused(true))?.contentDescription}. ${fixtureHierarchy()}")
                }
            }
            expect("2")
            // Home archive updates do not increment the pager revision.
            scenario.onActivity { videos.value = listOf(video("4"), video("5"), video("6")) }
            expect("5")
            device.pressDPadRight()
            expect("6")
            scenario.onActivity { videos.value = listOf(video("6"), video("7")) }
            expect("6")
            device.pressDPadRight()
            expect("7")
            scenario.onActivity { videos.value = listOf(video("8")) }
            expect("8")
            scenario.onActivity { videos.value = emptyList() }
            assertTrue(device.awaitNode(By.focused(true).descStartsWith("Смотреть эфир · "), 5_000))
        }
    }

    @Test fun archiveReplacedWhileWatchingRestoresFocusOnBack() {
        fun video(id: Int) = Video(id.toString(), "Record $id", "", 60, "vod", "fixture")
        val videos = mutableStateOf((1..3).map(::video))
        val selected = mutableStateOf<String?>("video:2")
        ActivityScenario.launch(CatalogFocusHostActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    val state = rememberSaveableStateHolder()
                    var watching by remember { mutableStateOf(false) }
                    TwitchTheme {
                        if (watching) {
                            BackHandler { watching = false }
                            TvAction("Fixture video", { watching = false })
                        } else state.SaveableStateProvider("home") {
                            CatalogScreen(title = "Home", home = true, channels = channels,
                                videos = videos.value, selectedKey = { selected.value }, busy = false, error = null,
                                onFocused = { selected.value = it }, onChannel = {}, onCategory = {},
                                onVideo = { watching = true }, onRetry = {})
                        }
                    }
                }
            }
            fun expect(id: Int) = assertTrue("Expected record $id",
                device.awaitNode(By.focused(true).descStartsWith("Record $id,"), 5_000))
            expect(2)
            device.pressDPadCenter()
            assertTrue(device.awaitNode(By.text("Fixture video"), 5_000))
            scenario.onActivity { videos.value = (4..6).map(::video) }
            device.pressBack()
            expect(5)
            device.pressDPadLeft()
            expect(4)
            device.pressDPadCenter()
            assertTrue(device.awaitNode(By.text("Fixture video"), 5_000))
        }
    }

    @Test fun delayedCardsDoNotStealFocusAfterManualRailNavigation() = withCatalog { fixture ->
        focusCategoriesInRail()
        fixture.publish(channels = channels)
        awaitFixtureText("Fixture first")
        assertFocusRemains("Категории")
    }

    @Test fun delayedEmptyErrorDoesNotStealFocusAfterManualRailNavigation() = withCatalog { fixture ->
        focusCategoriesInRail()
        fixture.publish(error = "Fixture empty result")
        awaitFixtureText("Fixture empty result")
        assertFocusRemains("Категории")
    }

    @Test fun delayedHomeStreamsLeaveTheManualRailSelectionAlone() = withCatalog(home = true) { fixture ->
        focusCategoriesInRail("Главная")
        fixture.publish(channels = channels)
        assertTrue(device.awaitNode(By.desc("Смотреть эфир · Fixture first"), 5_000))
        assertFocusRemains("Категории")
    }

    @Test fun emptyHomeErrorRecoversToTheFeaturedStream() = withCatalog(home = true) { fixture ->
        fixture.publish(error = "Fixture empty home")
        assertTrue(device.awaitNode(By.text("Fixture empty home"), 5_000))
        assertFalse(device.hasObject(By.descStartsWith("Смотреть эфир · ")))
        fixture.loadingNextGeneration()
        assertTrue(device.awaitNode(By.text("Загружаем…"), 5_000))
        fixture.publish(channels = channels)
        assertTrue("Recovered Home did not focus the featured stream",
            device.awaitNode(By.focused(true).desc("Смотреть эфир · Fixture first"), 5_000))
    }

    @Test fun initialResultRestoresSelectedCardWithoutManualRailInput() = withCatalog("channel:second") { fixture ->
        // Do not manufacture focus with requestFocus or accessibility click: exercise initial entry.
        fixture.publish(channels = channels)
        assertTrue("Initial result did not restore the selected card",
            device.awaitNode(By.focused(true).descStartsWith("Fixture second,"), 5_000))
    }

    @Test fun enteringRailWithOneLeftProtectsFocusDuringNextGeneration() = withCatalog("channel:first") { fixture ->
        fixture.publish(channels = channels)
        assertTrue(device.awaitNode(By.focused(true).descStartsWith("Fixture first,"), 5_000))
        // This key originates in the catalog, so the rail's preview-key handler never receives it.
        device.pressDPadLeft()
        device.waitForIdle(1_000)
        val railDescription = focusedRailDescription()
        assertEquals("One LEFT must enter the current section", "Рекомендации", railDescription)
        fixture.loadingNextGeneration()
        assertTrue(device.awaitNode(By.text("Загружаем…"), 5_000))
        fixture.publish(channels = channels)
        assertTrue(device.awaitNode(By.text("Fixture first"), 5_000))
        assertFocusRemains(requireNotNull(railDescription))
    }

    @Test fun railFocusKeepsSectionAndBackRestoresTheSelectedCard() =
        withCatalog("channel:item7", enableMenu = true) { fixture ->
            val longPage = (1..18).map {
                Channel("item$it", "item$it", "Fixture item$it", "Rail preview fixture", "Test", "")
            }
            fixture.publish(channels = longPage)
            assertTrue(device.awaitNode(By.focused(true).descStartsWith("Fixture item7,"), 5_000))
            val originalTop = awaitStableCardBounds("Fixture item7,").top
            assertFalse("Account must be nested in Settings", device.hasObject(By.desc("Аккаунт")))
            assertFalse("About must be nested in Settings", device.hasObject(By.desc("О приложении")))
            // Item 7 is in the first column for both 3- and 2-column accessibility layouts.
            device.pressDPadLeft()
            val deadline = SystemClock.elapsedRealtime() + 3_000
            while (!fixture.railHasFocus.get() && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(25)
            if (!fixture.railHasFocus.get()) throw AssertionError("Left from item 7: railHasFocus=false. ${fixtureHierarchy()}")
            device.pressDPadUp()
            assertFocusRemains("Категории")
            assertTrue(device.hasObject(By.text("Focus fixture")))
            assertFalse(device.hasObject(By.text("Focus fixture · categories")))
            device.pressBack()
            assertTrue("Back did not return the previous section",
                device.awaitNode(By.text("Focus fixture"), 5_000))
            assertTrue("Back did not restore the selected card",
                device.awaitNode(By.focused(true).descStartsWith("Fixture item7,"), 5_000))
            assertEquals("Back moved the original grid row", originalTop,
                awaitStableCardBounds("Fixture item7,").top)
        }

    @Test fun remoteLoadsSecondPageAndRestoresChannelByIdAfterReordering() = exercisePage(false)

    @Test fun pendingDownMovesToNextRowOnceWhenPageArrives() = exercisePage(true)

    private fun exercisePage(queueDown: Boolean) {
        val channels = (1..60).map { Channel("$it", "item$it", "Fixture $it", "Live", "Test", "") }
        val cursors = CopyOnWriteArrayList<String?>()
        val releasePage = CompletableDeferred<Unit>()
        val pager = CatalogPager<Channel>({ it.id }) { cursor ->
            cursors.add(cursor)
            when {
                cursors.size == 1 -> CatalogPage(channels.take(30), "second")
                cursor == "second" -> {
                    releasePage.await()
                    // A repeated ID updates the focused card while the grid grows.
                    CatalogPage(listOf(channels[24].copy(title = "Updated")) + channels.drop(30), null)
                }
                else -> CatalogPage(channels.toMutableList().apply {
                    // Move channel 37 to slot 43, off its previous viewport in either grid size.
                    this[36] = channels[42]
                    this[42] = channels[36].copy(title = "Moved")
                }, null)
            }
        }
        fun expectCard(id: Int, title: String = "") {
            val prefix = "Fixture $id, $title"
            assertTrue("No remote focus on $prefix (requests $cursors)",
                device.awaitNode(By.focused(true).descStartsWith(prefix), 5_000))
        }
        ActivityScenario.launch(CatalogFocusHostActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    TwitchTheme {
                        val pages by pager.state.collectAsState()
                        val scope = rememberCoroutineScope()
                        val saved = rememberSaveableStateHolder()
                        var selected by remember { mutableStateOf<String?>(null) }
                        var opened by remember { mutableStateOf<Channel?>(null) }
                        LaunchedEffect(pager) { pager.loadNext() }
                        val channel = opened
                        if (channel != null) {
                            BackHandler { opened = null }
                            TvAction("Открыт ${channel.name}", { opened = null })
                        } else saved.SaveableStateProvider("streams") {
                            CatalogScreen(title = "Focus fixture", channels = pages.items,
                                busy = pages.loading || !pages.initialized, error = pages.error,
                                hasMore = pages.hasMore, revision = pages.revision, selectedKey = { selected },
                                onLoadMore = { scope.launch { pager.loadNext() } },
                                onFocused = { selected = it }, onChannel = { opened = it },
                                onCategory = {}, onVideo = {}, onRetry = {})
                        }
                    }
                }
            }
            val columns = if (instrumentation.targetContext.resources.configuration.fontScale > 1.25f) 2 else 3
            expectCard(1)
            for (id in (1 + columns)..25 step columns) {
                device.pressDPadDown()
                expectCard(id)
                if (id < 25) assertEquals("Unexpected prefetch before the last six cards", 1, cursors.size)
            }
            awaitFixtureText("Обновление…")
            assertEquals(listOf(null, "second"), cursors)
            assertEquals(30, pager.state.value.items.size)
            expectCard(25)
            if (queueDown) {
                for (id in (25 + columns)..30 step columns) {
                    device.pressDPadDown()
                    expectCard(id)
                }
                device.pressDPadDown()
                device.pressDPadDown()
                expectCard(31 - columns)
                assertEquals(listOf(null, "second"), cursors)
            }
            releasePage.complete(Unit)
            if (queueDown) expectCard(31) else expectCard(25, "Updated")
            assertEquals(60, pager.state.value.items.size)
            val start = if (queueDown) 31 else 25
            for (id in (start + columns)..37 step columns) {
                device.pressDPadDown()
                expectCard(id)
            }
            val before = awaitStableCardBounds("Fixture 37,")
            device.pressDPadCenter()
            awaitFixtureText("Открыт Fixture 37")
            device.pressBack()
            expectCard(37)
            assertEquals("Back shifted the selected card", before, awaitStableCardBounds("Fixture 37,"))
            assertEquals("Back fetched the catalog again", listOf(null, "second"), cursors)

            device.pressDPadCenter()
            awaitFixtureText("Открыт Fixture 37")
            assertTrue(runBlocking { pager.refreshFeed() })
            device.pressBack()
            expectCard(37, "Moved")
            // Prove actual D-pad ownership and the new ordering, not just a stored selection.
            device.pressDPadRight()
            expectCard(44)
            assertEquals(listOf(null, "second", null), cursors)
        }
    }

    private fun withCatalog(selectedKey: String? = null, enableMenu: Boolean = false,
        home: Boolean = false, check: (Fixture) -> Unit) {
        val fixture = Fixture(selectedKey)
        val initialRoute = if (home) "home" else "streams"
        ActivityScenario.launch(CatalogFocusHostActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    TwitchTheme {
                        val routeState = rememberSaveableStateHolder()
                        var railOwnsFocus by remember { mutableStateOf(false) }
                        var route by remember { mutableStateOf(initialRoute) }
                        var userNavigated by remember { mutableStateOf(false) }
                        val page = fixture.page.value
                        // Host route bookkeeping mirrors MainActivity; the actual rail, grid,
                        // delayed focus restore and every input remain production controls.
                        BackHandler(enabled = enableMenu && railOwnsFocus) {
                            railOwnsFocus = false
                            userNavigated = false
                        }
                        CatalogNavigationLayout(Modifier.onPreviewKeyEvent { event ->
                            if (event.nativeKeyEvent.action == AndroidKeyEvent.ACTION_DOWN &&
                                event.nativeKeyEvent.keyCode in listOf(AndroidKeyEvent.KEYCODE_DPAD_UP,
                                    AndroidKeyEvent.KEYCODE_DPAD_DOWN, AndroidKeyEvent.KEYCODE_DPAD_LEFT,
                                    AndroidKeyEvent.KEYCODE_DPAD_RIGHT)) userNavigated = true
                            false
                        }, waitingForContent = page.channels.isEmpty() && page.busy, rail = { needsFocus ->
                            NavigationRail(selected = route, accountName = "",
                                needsInitialFocus = needsFocus, allowExpand = userNavigated,
                                onSelect = { section ->
                                    userNavigated = false
                                    if (enableMenu) route = section
                                },
                                onFocusOwnership = {
                                    railOwnsFocus = it
                                    fixture.railHasFocus.set(it)
                                })
                        }) {
                            Box(Modifier.fillMaxSize()) {
                                routeState.SaveableStateProvider(route) {
                                key(route) {
                                    CatalogScreen(title = if (route == initialRoute) "Focus fixture" else "Focus fixture · $route",
                                        home = route == "home",
                                        channels = if (route == initialRoute) page.channels else page.channels.map {
                                            it.copy(id = "preview-${it.id}", name = "Preview ${it.login}")
                                        },
                                        busy = page.busy, error = page.error, revision = page.revision,
                                        selectedKey = { if (route == initialRoute) fixture.selected.value else null },
                                        onFocused = { if (route == initialRoute) fixture.selected.value = it },
                                        allowFocusRestore = !railOwnsFocus || !userNavigated,
                                        onChannel = {}, onCategory = {}, onVideo = {}, onRetry = {})
                                }
                                }
                            }
                        }
                    }
                }
            }
            assertTrue(device.awaitNode(By.text("Focus fixture"), 5_000))
            check(fixture)
        }
    }

    private fun awaitFixtureText(text: String) {
        if (!device.awaitNode(By.text(text), 8_000)) {
            throw AssertionError("Missing $text after the page update. ${fixtureHierarchy()}")
        }
    }

    private fun focusCategoriesInRail(initial: String = "Рекомендации") {
        // Wait for the selected route and each key's destination. An absent accessibility
        // node during expansion is not a request for another LEFT or directional key.
        awaitRailFocus(initial)
        var index = railDestinations.indexOf(initial)
        val target = railDestinations.indexOf("Категории")
        val delta = if (index < target) 1 else -1
        while (index != target) {
            if (delta > 0) device.pressDPadDown() else device.pressDPadUp()
            index += delta
            awaitRailFocus(railDestinations[index])
        }
        device.waitForIdle(1_000)
    }

    private fun awaitRailFocus(expected: String) {
        val deadline = SystemClock.elapsedRealtime() + 6_000
        val observed = linkedSetOf<String?>()
        do {
            val current = focusedRailDescription()
            if (current == expected) return
            observed += current
            SystemClock.sleep(40)
        } while (SystemClock.elapsedRealtime() < deadline)
        throw AssertionError("Expected focus on $expected. Observed $observed. ${fixtureHierarchy()}")
    }

    private fun awaitStableCardBounds(descriptionPrefix: String): Rect {
        val deadline = SystemClock.elapsedRealtime() + 5_000
        var previous: Rect? = null
        var stableSince = 0L
        while (SystemClock.elapsedRealtime() < deadline) {
            val focused = device.findObject(By.focused(true).descStartsWith(descriptionPrefix))
            // A lazily composed focused item can still be settling into view.
            // Compare only the same final layout state, without relaxing the exact row assertion.
            val collapsed = !device.hasObject(By.text("Поиск"))
            val bounds = focused?.visibleBounds
            val now = SystemClock.elapsedRealtime()
            if (collapsed && bounds != null && bounds == previous) {
                if (now - stableSince >= 400) return Rect(bounds)
            } else {
                previous = bounds?.let(::Rect)
                stableSince = now
            }
            SystemClock.sleep(40)
        }
        throw AssertionError("Card layout did not settle after rail collapse: $descriptionPrefix, $previous")
    }

    private fun assertFocusRemains(description: String) {
        // Observe beyond the three-frame restoration coroutine; a one-shot assertion can miss it.
        val deadline = SystemClock.elapsedRealtime() + 800
        do {
            assertEquals("Asynchronous catalog result stole focus", description,
                focusedRailDescription())
            SystemClock.sleep(40)
        } while (SystemClock.elapsedRealtime() < deadline)
    }

    private fun focusedRailDescription(): String? = try {
        focusedRailItem(device)?.contentDescription
    } catch (_: StaleObjectException) {
        focusedRailItem(device)?.contentDescription
    }

    private fun fixtureHierarchy(): String {
        val output = ByteArrayOutputStream()
        device.dumpWindowHierarchy(output)
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(ByteArrayInputStream(output.toByteArray())).getElementsByTagName("node")
        return (0 until nodes.length).mapNotNull { index ->
            val node = nodes.item(index) as Element
            val desc = node.getAttribute("content-desc")
            val text = node.getAttribute("text")
            val label = listOf(desc, text).firstOrNull {
                it in railDestinations || it.startsWith("Fixture ") || it.startsWith("Focus fixture") ||
                    it == "Загружаем…" || it.startsWith("Смотреть эфир · Fixture")
            }
            val focused = node.getAttribute("focused") == "true"
            if (label == null && !focused) null else {
                val parent = node.parentNode as? Element
                "${label ?: "<без метки>"}@${node.getAttribute("bounds")} " +
                    "focused=$focused parentFocused=${parent?.getAttribute("focused")}"
            }
        }.joinToString(" | ")
    }

    private inner class Fixture(selectedKey: String?) {
        val railHasFocus = AtomicBoolean()
        val page = mutableStateOf(Page())
        val selected = mutableStateOf(selectedKey)

        fun publish(channels: List<Channel> = emptyList(), error: String? = null) {
            instrumentation.runOnMainSync {
                page.value = page.value.copy(channels = channels, error = error, busy = false)
            }
        }

        fun loadingNextGeneration() {
            instrumentation.runOnMainSync { page.value = Page(revision = page.value.revision + 1) }
        }
    }

    private data class Page(val channels: List<Channel> = emptyList(), val busy: Boolean = true,
        val error: String? = null, val revision: Long = 0)

    private companion object {
        val channels = listOf("first", "second", "third").map {
            Channel(it, it, "Fixture $it", "Focus restoration fixture", "Test", "")
        }
    }
}
