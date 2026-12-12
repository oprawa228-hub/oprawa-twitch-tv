package com.oprawa.twitchhome.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateVerifierTest {
    private val appId = "com.oprawa.twitchhome"
    private val signer = byteArrayOf(1, 2, 3)
    private val release = ReleaseCheck.Published("v1.4.0", VersionStatus.UPDATE_AVAILABLE)
    private val installed = UpdateVerifier.Identity(appId, "1.3.1", 5L, listOf(signer))

    private fun accepts(
        name: String = appId,
        version: String = "1.4.0",
        code: Long = 6L,
        signers: List<ByteArray> = listOf(signer.clone()),
        from: UpdateVerifier.Identity = installed,
        target: ReleaseCheck.Published = release,
    ) = UpdateVerifier.accepts(appId, from, UpdateVerifier.Identity(name, version, code, signers), target)

    @Test fun acceptsSameCertificateAndNewerReleaseWithExactTag() {
        assertTrue(accepts())
        assertTrue(accepts(code = 1L shl 33))
    }

    @Test fun bothPackagesMustMatchTheRunningApplication() {
        assertFalse(accepts(name = "$appId.debug"))
        assertFalse(accepts(name = ""))
        assertFalse(accepts(from = UpdateVerifier.Identity("$appId.debug", "1.3.1", 5, listOf(signer))))
    }

    @Test fun cannotDowngradeOrReinstallByChangingTheVersionName() {
        listOf(5L, 4L, 0L, -1L).forEach { assertFalse(accepts(code = it)) }
    }

    @Test fun candidateMustMatchTheReleaseExactly() {
        listOf("", "v1.4.0", "1.4.0-dev", "1.4.1", "1.4.0 ").forEach { assertFalse(accepts(version = it)) }
        assertFalse(accepts(target = release.copy(status = VersionStatus.CURRENT)))
        assertFalse(accepts(target = release.copy(status = VersionStatus.LOCAL_AHEAD)))
    }

    @Test fun newerCodeCannotOverrideAnOldOrMalformedTag() {
        listOf("1.3.1", "1.2.0", "01.4.0", "1.4.0-alpha", "invalid").forEach {
            assertFalse(accepts(version = it, target = release.copy(tag = "v$it")))
        }
    }

    @Test fun requireOneMatchingNonemptyCertificateOnEachSide() {
        val invalid = listOf(emptyList(), listOf(byteArrayOf()), listOf(signer, signer), listOf(byteArrayOf(1, 2, 4)))
        for (signers in invalid) {
            assertFalse(accepts(signers = signers))
            assertFalse(accepts(from = UpdateVerifier.Identity(appId, "1.3.1", 5, signers)))
        }
    }
}
