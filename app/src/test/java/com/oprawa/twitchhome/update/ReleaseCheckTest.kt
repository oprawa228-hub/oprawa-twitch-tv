package com.oprawa.twitchhome.update

import org.junit.Assert.assertEquals
import org.junit.Test

class ReleaseCheckTest {
    private val base = "https://github.com/oprawa228-hub/oprawa-twitch-tv/releases/tag"
    private fun read(tag: String, installed: String = "1.1.0") =
        parseLatestRelease(302, "$base/$tag", installed)

    @Test fun comparesNumericallyInsteadOfLexically() {
        val result = read("v1.10.0", "1.9.9") as ReleaseCheck.Published
        assertEquals(VersionStatus.UPDATE_AVAILABLE, result.status)
        assertEquals("$base/v1.10.0", result.pageUrl)
        assertEquals(VersionStatus.UPDATE_AVAILABLE, (read("v2.0.0", "1.99.99") as ReleaseCheck.Published).status)
        assertEquals(VersionStatus.UPDATE_AVAILABLE, (read("v1.1.1") as ReleaseCheck.Published).status)
    }

    @Test fun neverOffersAnOlderReleaseAsAnUpgrade() {
        assertEquals(VersionStatus.LOCAL_AHEAD, (read("v1.0.0") as ReleaseCheck.Published).status)
        assertEquals(VersionStatus.LOCAL_AHEAD, (read("v1.0.0", "1.1.0-dev") as ReleaseCheck.Published).status)
        assertEquals(VersionStatus.CURRENT, (read("v1.1.0") as ReleaseCheck.Published).status)
        assertEquals(VersionStatus.CURRENT, (read("1.1.0", "1.1.0-dev") as ReleaseCheck.Published).status)
    }

    @Test fun noLocationDoesNotCreateALink() {
        assertEquals(ReleaseCheck.Failure.INVALID, parseLatestRelease(302, null, "1.1.0"))
        assertEquals(ReleaseCheck.Failure.NO_RELEASE, parseLatestRelease(302, base.removeSuffix("/tag"), "1.1.0"))
    }

    @Test fun qrCannotPointOutsideTheExactTagInThisRepository() {
        for (url in listOf(
            "$base/v1.0.0?next=external", "$base/v1.0.0#extra",
            "$base/v1.0.0".replace("github.com", "github.com.example.com"),
            "$base/v1.0.0".replace("oprawa-twitch-tv", "twitch-tv-2.0"),
            "$base/v1.0.0".replace("https:", "http:"),
        )) {
            assertEquals(url, ReleaseCheck.Failure.INVALID, parseLatestRelease(302, url, "1.1.0"))
        }
    }

    @Test fun rejectsMalformedOrUnsupportedVersionData() {
        for (tag in listOf("", "v", "v2", "v2.0", "v1.2.3-beta", "01.0.0", "v3.0.0/../1", "v2147483648.1.1")) {
            assertEquals(tag, ReleaseCheck.Failure.INVALID, read(tag))
        }
        assertEquals(ReleaseCheck.Failure.INVALID, read("v1.0.0","preview"))
    }

    @Test fun unsuccessfulResponsesNeverYieldReleaseLinks() {
        for ((code, expected) in mapOf(
            200 to ReleaseCheck.Failure.SERVICE,
            403 to ReleaseCheck.Failure.RATE_LIMIT,
            404 to ReleaseCheck.Failure.NO_RELEASE,
            429 to ReleaseCheck.Failure.RATE_LIMIT,
            503 to ReleaseCheck.Failure.SERVICE,
        )) {
            assertEquals(expected, parseLatestRelease(code, "$base/v1.0.0", "1.0.0"))
        }
    }
}
