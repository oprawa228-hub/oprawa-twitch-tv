package com.oprawa.twitchhome

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.oprawa.twitchhome.update.*
import java.io.File
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PendingUpdateTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val release = ReleaseCheck.Published("v99.0.0", VersionStatus.UPDATE_AVAILABLE)
    private val update = ReadyUpdate(release, File(UpdateInstaller.directory(app), "twitch-99.0.0-1000.apk"), "0".repeat(64))

    @After fun reset() = UpdateInstaller.forget(app)

    @Test fun permissionReturnKeepsOnlyPrivateMetadataAndRequiresReverification() {
        UpdateInstaller.rememberPermissionRequest(app, update)
        assertEquals(update, UpdateInstaller.pending(app))
        try {
            UpdateInstaller.recheck(app, update)
            fail("Missing file cannot install")
        } catch (_: UntrustedUpdate) { }
        UpdateInstaller.forget(app)
        assertNull(UpdateInstaller.pending(app))
    }

    @Test fun stalePermissionReturnIsNotRestored() {
        UpdateInstaller.rememberPermissionRequest(app, update)
        app.getSharedPreferences("update_return", 0).edit().putLong("time", 1).apply()
        assertNull(UpdateInstaller.pending(app))
        assertFalse(app.getSharedPreferences("update_return", 0).contains("tag"))
    }

    @Test fun outsidePathsAndOldTagsAreRejected() {
        for (pair in listOf("twitch-../../other.apk" to "v99.0.0", "twitch-verified.apk" to "v1.0.0")) {
            UpdateInstaller.rememberPermissionRequest(app, update)
            app.getSharedPreferences("update_return", 0).edit().putString("name", pair.first)
                .putString("tag", pair.second).apply()
            assertNull(UpdateInstaller.pending(app))
        }
    }
}
