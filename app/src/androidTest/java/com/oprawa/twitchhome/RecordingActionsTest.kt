package com.oprawa.twitchhome

import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import com.oprawa.twitchhome.data.Video
import com.oprawa.twitchhome.ui.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class RecordingActionsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val sample = Video("205", "Архив теста", "", 84, "vod", "demo")

    private fun withArchive(test: (AtomicReference<String>) -> Unit) {
        val action = AtomicReference("")
        ActivityScenario.launch(CatalogFocusHostActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    TwitchTheme {
                        var show by remember { mutableStateOf(false) }
                        var saved by remember { mutableStateOf(false) }
                        var tab by remember { mutableStateOf(RecordingList.Continue) }
                        val bookmarks = if (saved) listOf(sample) else emptyList()
                        key(tab) {
                            CatalogScreen("Записи", channels=emptyList(),
                                videos=if (tab == RecordingList.Later) bookmarks else listOf(sample),
                                busy=false, error=null, selectedKey={ null }, onChannel={}, onCategory={},
                                onVideo={ action.set("play") }, onVideoOptions={ show=true },
                                onRetry={}, onFocused={}, savedVideos=bookmarks,
                                playbackPositions=mapOf("205" to 42000L),
                                recordingHeader={ RecordingTabs(tab, 1, bookmarks.size) { tab=it } })
                        }
                        if (show) RecordingOptions(sample,42000L,true,saved,
                            onPlay={ action.set(if (it) "start" else "resume"); show=false },
                            onSave={ saved=!saved; show=false; true },
                            onHide={action.set("hide"); show=false},
                            onChannel={action.set("channel"); show=false},onClose={show=false})
                    }
                }
            }
            assertTrue(device.awaitNode(By.descStartsWith("Архив теста,").focused(true), 5000))
            device.executeShellCommand("input keyevent --longpress KEYCODE_DPAD_CENTER")
            assertTrue(device.awaitNode(By.text("Продолжить с 0:42"), 4000))
            assertEquals("",action.get())
            test(action)
        }
    }

    @Test fun backOnlyClosesActionsAndReturnsToRecording() = withArchive { action ->
        device.pressBack()
        assertTrue(device.awaitNode(By.text("Действия с записью"),3000,false))
        assertTrue(device.awaitNode(By.descStartsWith("Архив теста,").focused(true),3000))
        device.pressDPadCenter()
        instrumentation.waitForIdleSync()
        assertEquals("play",action.get())
    }

    @Test fun fromBeginningIsNotResume() = withArchive { action ->
        device.pressDPadDown()
        device.pressDPadCenter()
        assertTrue(device.awaitNode(By.text("Действия с записью"),3000,false))
        assertEquals("start",action.get())
    }

    @Test fun bookmarkViaRemoteUpdatesCountWithoutStartingVideo() = withArchive { action ->
        device.pressDPadDown()
        device.pressDPadDown()
        device.pressDPadCenter()
        assertTrue(device.awaitNode(By.text("Смотреть позже · 1"),4000))
        assertTrue(device.awaitNode(By.descStartsWith("Архив теста,").focused(true),3000))
        assertEquals("",action.get())
    }
}
