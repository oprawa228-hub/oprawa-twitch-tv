package com.oprawa.twitchhome

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.FileObserver
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import com.oprawa.twitchhome.ui.HomeAvatar
import com.oprawa.twitchhome.ui.TwitchTheme
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChannelAvatarTest {
    @Suppress("DEPRECATION") // The File overload requires API 29.
    @Test fun brokenAvatarRetriesAtSamePathWithoutLosingRemoteFocus() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrumentation)
        val file = File.createTempFile("avatar-", ".png", instrumentation.targetContext.cacheDir)
        val firstRead = CountDownLatch(1)
        val retryRead = CountDownLatch(1)
        val ready = AtomicBoolean()
        val focused = AtomicBoolean()
        val lostFocus = AtomicBoolean()
        val observer = object : FileObserver(file.absolutePath, FileObserver.CLOSE_NOWRITE) {
            override fun onEvent(event: Int, path: String?) {
                if (ready.get()) retryRead.countDown() else firstRead.countDown()
            }
        }
        try {
            file.writeText("not a PNG")
            observer.startWatching()
            ActivityScenario.launch(CatalogFocusHostActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent {
                        TwitchTheme {
                            val requester = remember { FocusRequester() }
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                HomeAvatar("Alpha", Uri.fromFile(file).toString(), Modifier.size(112.dp)
                                    .focusRequester(requester)
                                    .onFocusChanged {
                                        if (focused.getAndSet(it.isFocused) && !it.isFocused) lostFocus.set(true)
                                    }
                                    .semantics { contentDescription = "Avatar" }.focusable())
                            }
                            LaunchedEffect(Unit) { requester.requestFocus() }
                        }
                    }
                }
                assertTrue("Coil did not read the broken file", firstRead.await(5, TimeUnit.SECONDS))
                assertTrue("Initial missing", device.awaitNode(By.text("A"), 3_000))
                assertTrue("Avatar should own remote focus", focused.get())
                // Do not change Compose state, the URL or the focus target. Only a retry can see the PNG.
                val bitmap = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
                try {
                    bitmap.eraseColor(Color.GREEN)
                    file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                } finally {
                    bitmap.recycle()
                }
                ready.set(true)
                assertTrue("No second read at the same path", retryRead.await(10, TimeUnit.SECONDS))
                assertTrue("Initial stayed visible", device.awaitNode(By.text("A"), 4_000, present = false))
                assertTrue(device.awaitNode(By.desc("Avatar"), 2_000))
                val bounds = requireNotNull(device.findObject(By.desc("Avatar"))).visibleBounds
                val deadline = SystemClock.elapsedRealtime() + 2_000
                var green = false
                do {
                    val shot = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
                    try {
                        val color = shot.getPixel(bounds.centerX(), bounds.centerY())
                        green = Color.green(color) > 220 && Color.red(color) < 35 && Color.blue(color) < 35
                    } finally {
                        shot.recycle()
                    }
                    if (!green) SystemClock.sleep(80)
                } while (!green && SystemClock.elapsedRealtime() < deadline)
                assertTrue("Decoded PNG did not reach the screen", green)
                assertTrue("Avatar lost focus while retrying", focused.get() && !lostFocus.get())
            }
        } finally {
            observer.stopWatching()
            file.delete()
        }
    }
}
