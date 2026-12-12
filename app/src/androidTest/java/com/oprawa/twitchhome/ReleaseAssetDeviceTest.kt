package com.oprawa.twitchhome

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.oprawa.twitchhome.update.*
import kotlinx.coroutines.runBlocking
import okio.ByteString.Companion.toByteString
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Real GitHub redirects and checksum, with a known older release. Never launches an installer. */
@RunWith(AndroidJUnit4::class)
class ReleaseAssetDeviceTest {
    @Test fun previousPublicAssetDownloadsIntactButCannotReplaceThisApp() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val release = ReleaseCheck.Published("v1.3.0", VersionStatus.UPDATE_AVAILABLE)
        val apk = runBlocking {
            UpdateDownload.fetch(release, UpdateInstaller.directory(app)) { _, _ -> }
        }
        try {
            assertEquals("a997c636513238f065fca7ffe6893fb6b0c160934160de29c111dbd7e2134301",
                apk.readBytes().toByteString().sha256().hex())
            try {
                UpdateInstaller.prepare(app, release, apk)
                fail("An older package was accepted")
            } catch (_: UntrustedUpdate) {
                // Older release APK and different applicationId are never installable from debug.
            }
        } finally {
            apk.delete()
        }
    }
}
