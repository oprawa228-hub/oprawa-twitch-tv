package com.oprawa.twitchhome

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.oprawa.twitchhome.update.ReleaseCheck
import com.oprawa.twitchhome.update.UntrustedUpdate
import com.oprawa.twitchhome.update.UpdateVerifier
import com.oprawa.twitchhome.update.VersionStatus
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UpdateVerifierDeviceTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext

    @Suppress("DEPRECATION")
    @Test fun packageManagerReturnsTheSameSignerForTheInstalledAppAndItsArchive() {
        val pm = app.packageManager
        val installed = UpdateVerifier.identity(pm.getPackageInfo(app.packageName, UpdateVerifier.signingFlags))
        val archive = UpdateVerifier.identity(checkNotNull(
            pm.getPackageArchiveInfo(app.applicationInfo.sourceDir, UpdateVerifier.signingFlags)
        ))
        assertEquals(app.packageName, archive.packageName)
        assertEquals(installed.version, archive.version)
        assertEquals(installed.code, archive.code)
        assertTrue(installed.signers.single().isNotEmpty())
        assertArrayEquals(installed.signers.single(), archive.signers.single())
    }

    @Test fun malformedApkCannotPassTheInstallationGate() {
        val directory = File(app.cacheDir, "updates").apply { mkdirs() }
        val apk = File.createTempFile("invalid-", ".apk", directory)
        try {
            apk.writeText("not an APK")
            val release = ReleaseCheck.Published("v99.0.0", VersionStatus.UPDATE_AVAILABLE)
            try {
                UpdateVerifier.verify(app, apk, release)
                fail("Invalid package accepted")
            } catch (_: UntrustedUpdate) {
                // Only the expected application-level rejection is accepted.
            }
        } finally {
            apk.delete()
        }
    }
}
