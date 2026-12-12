package com.oprawa.twitchhome.update

import org.junit.Assert.*
import org.junit.Test

class ReleaseScheduleTest {
    @Test fun successfulLookupLastsOneDay() {
        assertTrue(releaseCheckDue(1, 0, false))
        assertFalse(releaseCheckDue(86400000, 1, false))
        assertTrue(releaseCheckDue(86400001, 1, false))
    }

    @Test fun failuresBackOffAndClockCorrectionsCannotBlockForever() {
        assertFalse(releaseCheckDue(3600000, 1, true))
        assertTrue(releaseCheckDue(3600001, 1, true))
        assertTrue(releaseCheckDue(20, 100, false))
    }

    @Test fun cachedTagsNeverAdvertiseCurrentOrOlderReleases() {
        assertNull(cachedUpdate("v1.4.0", "1.5.0"))
        assertNull(cachedUpdate("v1.5.0", "1.5.0-dev"))
        assertNull(cachedUpdate("v2.0.0/../main", "1.5.0"))
        assertEquals("v1.10.0", cachedUpdate("v1.10.0", "1.5.0")?.tag)
    }

    @Test fun notesRemainBriefAndReadable() {
        assertEquals(listOf("Плеер", "Меню"), parseReleaseNotes("  Плеер\r\n\nМеню\n"))
        listOf("", "a".repeat(146), "a\n".repeat(6), "<img>", "https://example.com", "\u202Eabc").forEach {
            assertNull(parseReleaseNotes(it))
        }
    }
}
