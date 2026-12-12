package com.oprawa.twitchhome

import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import com.oprawa.twitchhome.data.Category
import com.oprawa.twitchhome.ui.SearchFilter
import com.oprawa.twitchhome.ui.SearchHeader
import com.oprawa.twitchhome.ui.SearchLanding
import com.oprawa.twitchhome.ui.TwitchTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/** Drive the real search field, filters and landing page without using a viewer's history. */
@RunWith(AndroidJUnit4::class)
class SearchLandingTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val recent = listOf("dota", "chess")
    private val games = listOf(Category("29595", "Dota 2", ""), Category("743", "Chess", ""))
    private val actions = CopyOnWriteArrayList<String>()

    private fun withSearch(terms: List<String> = recent, test: () -> Unit) {
        ActivityScenario.launch(CatalogFocusHostActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    TwitchTheme {
                        val field = remember { FocusRequester() }
                        val first = remember { FocusRequester() }
                        var history by remember { mutableStateOf(terms) }
                        LaunchedEffect(field) {
                            withFrameNanos { }
                            field.requestFocus()
                        }
                        Column(Modifier.fillMaxSize()) {
                            SearchHeader(query = "", onQueryChange = {}, onSearch = { actions.add("field:$it") },
                                onVoice = {}, fieldFocus = field, filter = SearchFilter.All,
                                onFilterChange = {}, onFilterFocus = {}, landingFocus = first,
                                modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 112.dp,
                                    top = 16.dp, bottom = 8.dp))
                            SearchLanding(terms = history, categories = games, fieldFocus = field, entryFocus = first,
                                onSubmit = { actions.add("submit:$it") },
                                onRemove = { actions.add("remove:$it"); history = history - it },
                                onClear = { actions.add("clear"); history = emptyList() },
                                onCategory = { actions.add("category:${it.id}") })
                        }
                    }
                }
            }
            expectFocus("Поиск по Twitch")
            device.pressDPadDown()
            expectFocus("Все")
            device.pressDPadDown()
            expectFocus(if (terms.isEmpty()) "Категория · Dota 2" else "Искать · dota")
            test()
        }
    }

    private fun expectFocus(label: String) {
        val deadline = SystemClock.elapsedRealtime() + 4_000
        do {
            refreshAccessibility()
            try {
                // Some Android versions expose the empty field only as the single EditText.
                if (label == "Поиск по Twitch" && device.hasObject(By.focused(true).clazz("android.widget.EditText"))) return
                // Buttons may expose their label on the child of the focused Compose node.
                if (device.findObjects(By.desc(label)).any(::ownsRemoteFocus) ||
                    device.findObjects(By.text(label)).any(::ownsRemoteFocus)) return
            } catch (_: StaleObjectException) {
                // A deletion or dialog dismissal can replace a node between lookup and read.
            }
            SystemClock.sleep(40)
        } while (SystemClock.elapsedRealtime() < deadline)
        val current = device.findObject(By.focused(true))
        throw AssertionError("Expected focus on $label. Actual ${current?.contentDescription} " +
            "${current?.text} ${current?.children?.map { it.text }}, actions=$actions")
    }

    private fun openClearDialog() {
        device.pressDPadRight()
        expectFocus("Очистить историю")
        device.pressDPadCenter()
        expectFocus("Отмена")
        assertTrue("Opening the dialog changed the history", actions.isEmpty())
    }

    @Test fun shortOkSubmitsOnlyTheFocusedQuery() = withSearch {
        device.pressDPadCenter()
        instrumentation.waitForIdleSync()
        assertEquals(listOf("submit:dota"), actions)
    }

    @Test fun heldOkRemovesOneQueryAndFocusMovesToNeighborThenField() = withSearch {
        device.executeShellCommand("input keyevent --longpress KEYCODE_DPAD_CENTER")
        expectFocus("Искать · chess")
        assertTrue(device.awaitNode(By.desc("Искать · dota"), 3_000, present = false))
        assertEquals(listOf("remove:dota"), actions)
        device.executeShellCommand("input keyevent --longpress KEYCODE_DPAD_CENTER")
        expectFocus("Поиск по Twitch")
        assertTrue(device.awaitNode(By.desc("Искать · chess"), 3_000, present = false))
        assertEquals(listOf("remove:dota", "remove:chess"), actions)
    }

    @Test fun emptyHistoryLeadsToCategoryAndOkOpensIt() = withSearch(emptyList()) {
        device.pressDPadCenter()
        instrumentation.waitForIdleSync()
        assertEquals(listOf("category:29595"), actions)
    }

    @Test fun cancelAndBackLeaveHistoryIntactAndRestoreClearButton() = withSearch {
        openClearDialog()
        device.pressDPadCenter()
        expectFocus("Очистить историю")
        device.pressDPadCenter()
        expectFocus("Отмена")
        device.pressDPadRight()
        expectFocus("Очистить")
        device.pressBack()
        expectFocus("Очистить историю")
        assertTrue(actions.isEmpty())
        recent.forEach { assertTrue(device.awaitNode(By.desc("Искать · $it"), 3_000)) }
    }

    @Test fun clearFromSecondRowRequiresConfirmationAndReturnsToField() = withSearch {
        device.pressDPadDown()
        expectFocus("Искать · chess")
        openClearDialog()
        device.pressDPadRight()
        expectFocus("Очистить")
        assertTrue(actions.isEmpty())
        device.pressDPadCenter()
        expectFocus("Поиск по Twitch")
        assertEquals(listOf("clear"), actions)
        assertTrue(device.awaitNode(By.descStartsWith("Искать · "), 3_000, present = false))
        device.pressDPadDown()
        expectFocus("Все")
        device.pressDPadDown()
        expectFocus("Категория · Dota 2")
    }
}
