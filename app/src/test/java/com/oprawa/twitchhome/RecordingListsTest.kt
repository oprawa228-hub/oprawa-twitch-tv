package com.oprawa.twitchhome

import com.oprawa.twitchhome.data.Video
import com.oprawa.twitchhome.ui.adjacentVideoKey
import com.oprawa.twitchhome.ui.knownLength
import com.oprawa.twitchhome.ui.recordingProgress
import org.junit.Assert.*
import org.junit.Test

class RecordingListsTest {
    private val rows = (1..3).map { Video(it.toString(), "Title $it", "", 60, "vod", "test") }

    @Test fun differentShelvesHaveDifferentFocusKeys() {
        assertEquals("video:2", adjacentVideoKey(rows,"1"))
        assertEquals("later:3", adjacentVideoKey(rows,"2","later:"))
        assertEquals("video:2", adjacentVideoKey(rows,"3"))
        assertNull(adjacentVideoKey(rows.take(1),"1"))
        assertNull(adjacentVideoKey(rows,"6"))
    }

    @Test fun growingOrUnknownArchiveDoesNotLookCompleted() {
        assertEquals(0L, knownLength(60100L, 60))
        assertEquals(0f, recordingProgress(60100L, 60), 0f)
        assertEquals(0f, recordingProgress(1000L, 0), 0f)
        assertEquals(0f, recordingProgress(60000L, 60), 0f)
        assertEquals(0.5f, recordingProgress(42000L, 84), 0f)
        assertEquals(84L, knownLength(42000L, 84))
    }
}
