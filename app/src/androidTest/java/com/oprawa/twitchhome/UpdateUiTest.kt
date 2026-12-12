package com.oprawa.twitchhome

import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import com.oprawa.twitchhome.ui.ReleaseScreen
import com.oprawa.twitchhome.ui.TwitchTheme
import com.oprawa.twitchhome.update.ReleaseCheck
import com.oprawa.twitchhome.update.UntrustedUpdate
import com.oprawa.twitchhome.update.VersionStatus
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Drive the real controls with local responses. No test returns an APK to the installer. */
@RunWith(AndroidJUnit4::class)
class UpdateUiTest {
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val exited = CountDownLatch(1)
    private val available = ReleaseCheck.Published("v99.0.0", VersionStatus.UPDATE_AVAILABLE)

    private fun withScreen(
        release: ReleaseCheck.Published = available,
        download: suspend (ReleaseCheck.Published, (Long, Long?) -> Unit) -> File,
        test: () -> Unit,
    ) {
        ActivityScenario.launch(CatalogFocusHostActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    TwitchTheme {
                        ReleaseScreen(check = { release }, download = download, onBack = { exited.countDown() })
                    }
                }
            }
            test()
        }
    }

    private fun expectFocus(label: String) {
        val deadline = SystemClock.elapsedRealtime() + 5_000
        do {
            refreshAccessibility()
            try {
                if (device.findObjects(By.text(label)).any(::ownsRemoteFocus) ||
                    device.findObjects(By.desc(label)).any(::ownsRemoteFocus)) return
            } catch (_: StaleObjectException) {
                // Compose can replace the selected button while switching download states.
            }
            SystemClock.sleep(40)
        } while (SystemClock.elapsedRealtime() < deadline)
        throw AssertionError("Expected remote focus on $label")
    }

    @Test fun backCancelsTransferBeforeLeavingUpdates() {
        val cancelled = CountDownLatch(1)
        withScreen(download = { _, progress ->
            try {
                progress(1024L, 2048L)
                awaitCancellation()
            } finally {
                cancelled.countDown()
            }
        }) {
            expectFocus("Скачать обновление")
            device.pressDPadCenter()
            assertTrue(device.awaitNode(By.textContains("50%"), 5_000))
            assertTrue(device.awaitNode(By.textContains("Отменить"), 5_000))
            device.pressBack()
            assertTrue("Download still running", cancelled.await(5, TimeUnit.SECONDS))
            expectFocus("Скачать обновление")
            assertEquals("First Back left the screen", 1L, exited.count)
            device.pressBack()
            assertTrue("Second Back did not leave the screen", exited.await(5, TimeUnit.SECONDS))
        }
    }

    @Test fun rejectedUpdateOffersFocusedRetryAndAcceptsAnotherOk() {
        val attempts = CountDownLatch(2)
        withScreen(download = { _, _ ->
            attempts.countDown()
            throw UntrustedUpdate()
        }) {
            expectFocus("Скачать обновление")
            device.pressDPadCenter()
            expectFocus("Повторить загрузку")
            assertTrue(device.awaitNode(By.textContains("Обновление отклонено"), 5_000))
            assertEquals("Unexpected automatic retry", 1L, attempts.count)
            device.pressDPadCenter()
            assertTrue("Retry did not start", attempts.await(5, TimeUnit.SECONDS))
            expectFocus("Повторить загрузку")
            assertTrue(device.awaitNode(By.textContains("Обновление отклонено"), 5_000))
        }
    }

    @Test fun currentVersionKeepsBackFocusedAndHidesDownload() {
        val current = ReleaseCheck.Published("v" + BuildConfig.VERSION_NAME.removeSuffix("-dev"), VersionStatus.CURRENT)
        withScreen(current, download = { _, _ -> error("Current build must not download") }) {
            assertTrue(device.awaitNode(By.text("Проверить снова"), 5_000))
            expectFocus("Назад")
            assertFalse(device.hasObject(By.text("Скачать обновление")))
        }
    }
}
