package com.oprawa.twitchhome.playback

import org.junit.Assert.*
import org.junit.Test

class VodAccessTest {
    private fun classify(status: Int, json: String, id: String = "vod:123") =
        vodAccessFailure(id, status, json.toByteArray())

    @Test fun restrictedManifestDoesNotRetry() {
        val body = """[{"error":"Manifest is restricted"}]"""
        assertEquals(VodAccess.RESTRICTED, classify(403, body))
        assertEquals(VodAccess.RESTRICTED, classify(403, """{"message":"Manifest is restricted"}"""))
        assertFalse(shouldRefreshVod(classify(403, body), 0))
    }

    @Test fun onlyOneRenewalForExpiredLinks() {
        for (code in listOf(401, 403)) {
            val access = classify(code, """{"error":"invalid token"}""")
            assertTrue(shouldRefreshVod(access, 0))
            assertFalse(shouldRefreshVod(access, 1))
            assertFalse(shouldRefreshVod(access, 2))
        }
    }

    @Test fun errorsOutsideRecordedVideoPlaybackAreNotChanged() {
        for (id in listOf("live:test", "clip:hello", "")) assertNull(classify(403, "", id))
        for (code in listOf(400, 404, 429, 500)) assertNull(classify(code, ""))
        assertNull(vodAccessFailure("vod:12", 200, byteArrayOf()))
        assertEquals(VodAccess.REFRESH, classify(403, "<html>error</html>"))
        assertEquals(VodAccess.REFRESH, classify(403, "x".repeat(8193)))
    }

    @Test fun externalLinkCannotCarryCredentialsOrQueryParameters() {
        assertEquals("https://www.twitch.tv/videos/1234", publicVodUrl("1234"))
        listOf("", "12?token=redacted", "12/34", "-1", "123#more", "8".repeat(21)).forEach {
            assertNull(publicVodUrl(it))
        }
    }
}
