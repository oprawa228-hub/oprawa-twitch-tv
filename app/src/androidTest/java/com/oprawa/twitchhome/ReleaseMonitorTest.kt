package com.oprawa.twitchhome

import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import com.oprawa.twitchhome.ui.*
import com.oprawa.twitchhome.update.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReleaseMonitorTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val context = instrumentation.targetContext
    private val firstReleaseNote get() = context.assets.open(NOTES_FILE).bufferedReader().use { it.readLine()!! }
    private val prefs = "test_release_schedule"
    private val newer = ReleaseCheck.Published("v99.1.0", VersionStatus.UPDATE_AVAILABLE)
    private fun reset() { context.getSharedPreferences(prefs, 0).edit().clear().commit() }

    @Test fun startupUsesCacheUntilManualRefreshAndHonorsOptOut() = runBlocking {
        reset()
        var calls = 0
        val first = ReleaseMonitor(context, prefs) { calls++; newer }
        first.checkIfDue()
        first.checkIfDue()
        assertEquals(1, calls)
        val again = ReleaseMonitor(context, prefs) { calls++; ReleaseCheck.Failure.CONNECTION }
        again.checkIfDue()
        assertEquals(1, calls)
        assertEquals("99.1.0", again.available)
        assertNull(ReleaseMonitor(context, prefs, "99.1.0").available)
        again.manual()
        assertEquals("99.1.0", again.available)
        again.toggle()
        assertNull(again.available)
        val off = ReleaseMonitor(context, prefs) { calls++; newer }
        assertFalse(off.enabled)
        off.checkIfDue()
        assertEquals(2, calls)
        assertEquals(newer, off.manual())
        assertNull(off.available)
        assertEquals(3, calls)
        reset()
    }

    private fun focus(label: String) {
        val deadline = SystemClock.elapsedRealtime() + 5000
        do {
            refreshAccessibility()
            try {
                if (device.findObjects(By.text(label)).any(::ownsRemoteFocus)) return
            } catch (_: StaleObjectException) { }
            SystemClock.sleep(60)
        } while (SystemClock.elapsedRealtime() < deadline)
        fail("No focus on $label")
    }

    @Test fun offlineNotesAndToggleWorkWithRemote() {
        reset()
        val monitor = ReleaseMonitor(context, prefs) { newer }
        runBlocking { monitor.checkIfDue() }
        ActivityScenario.launch(CatalogFocusHostActivity::class.java).use { scenario ->
            scenario.onActivity { activity -> activity.setContent {
                TwitchTheme { CompositionLocalProvider(LocalReleaseMonitor provides monitor) { AuthorScreen {} } }
            } }
            focus("Проверить обновления")
            assertTrue(device.awaitNode(By.textContains("99.1.0"), 5000))
            device.pressDPadRight()
            focus("Что нового")
            device.pressDPadCenter()
            assertTrue(device.awaitNode(By.text(firstReleaseNote), 5000))
            device.pressBack()
            focus("Что нового")
            device.pressDPadRight()
            focus("Автопроверка · Вкл.")
            device.pressDPadCenter()
            focus("Автопроверка · Выкл.")
            assertFalse(ReleaseMonitor(context, prefs).enabled)
            assertFalse(device.hasObject(By.textContains("99.1.0")))
        }
        reset()
    }

    @Test fun currentReleaseNotesRestoreRemoteFocus() {
        ActivityScenario.launch(CatalogFocusHostActivity::class.java).use { scenario ->
            scenario.onActivity { activity -> activity.setContent {
                TwitchTheme {
                    ReleaseScreen(check = { ReleaseCheck.Published("v" + BuildConfig.VERSION_NAME.removeSuffix("-dev"), VersionStatus.CURRENT) }) {}
                }
            } }
            assertTrue(device.awaitNode(By.text("Проверить снова"), 5000))
            focus("Назад")
            device.pressDPadRight()
            focus("Проверить снова")
            device.pressDPadRight()
            focus("Что нового")
            device.pressDPadCenter()
            assertTrue(device.awaitNode(By.text(firstReleaseNote), 5000))
            device.pressBack()
            focus("Что нового")
        }
    }
}
