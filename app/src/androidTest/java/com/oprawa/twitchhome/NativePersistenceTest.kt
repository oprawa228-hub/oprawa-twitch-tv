package com.oprawa.twitchhome

import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.oprawa.twitchhome.auth.StoredSession
import com.oprawa.twitchhome.auth.TokenVault
import com.oprawa.twitchhome.data.ContinueWatching
import com.oprawa.twitchhome.data.PlaybackHistory
import com.oprawa.twitchhome.data.Video
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class NativePersistenceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun encryptedTestSessionReopensAndCorruptionFailsClosed() {
        // Unique test namespace and private directory. Never use the active app session.
        val isolated = object : ContextWrapper(context) {
            override fun getPackageName() = super.getPackageName() + ".vaultfixture"
            override fun getNoBackupFilesDir() = File(cacheDir, "qa-vault").apply { mkdirs() }
        }
        val record = StoredSession("sample", "test-only-a-123456", "test-only-r-654321", "example", "100")
        val vault = TokenVault(isolated)
        val file = File(isolated.noBackupFilesDir, "twitch-session.enc")
        try {
            vault.write(record)
            val first = file.readBytes()
            assertFalse(String(first, Charsets.ISO_8859_1).contains(record.accessToken))
            assertFalse(String(first, Charsets.ISO_8859_1).contains(record.refreshToken))
            assertEquals(record, TokenVault(isolated).read())
            vault.write(record)
            val second = file.readBytes()
            assertFalse(first.contentEquals(second))
            second[second.lastIndex] = (second.last().toInt() xor 1).toByte()
            file.writeBytes(second)
            assertNull(TokenVault(isolated).read())
            assertFalse(file.exists())
            vault.write(record)
            vault.clear()
            assertNull(TokenVault(isolated).read())
        } finally {
            vault.clear()
        }
    }

    @Test fun guestAndAccountHaveSeparateShelvesSpeedAndResumePosition() {
        val viewer = "qa-account-fixture"
        val guest = "qa-guest-fixture"
        val video = Video("43001", "Example", "https://cdn.example/43001.jpg?tmp=private", 600, "vod", "test")
        val history = PlaybackHistory(context, viewer)
        val shelf = ContinueWatching(context, viewer)
        try {
            history.save("vod", video.id, 65_000)
            history.saveSpeed(video.id, 1.5f)
            shelf.update(video, 65_000)
            assertTrue(ContinueWatching(context, guest).read().isEmpty())
            assertEquals(0L, PlaybackHistory(context, guest).read("vod", video.id))
            assertEquals(1f, PlaybackHistory(context, guest).readSpeed(video.id), 0f)
            assertEquals(65_000L, PlaybackHistory(context, viewer).read("vod", video.id))
            assertEquals(1.5f, PlaybackHistory(context, viewer).readSpeed(video.id), 0f)
            assertEquals("https://cdn.example/43001.jpg", ContinueWatching(context, viewer).read().single().imageUrl)
            shelf.update(video, 0)
            assertTrue(ContinueWatching(context, viewer).read().isEmpty())
        } finally {
            shelf.update(video, 0)
            history.save("vod", video.id, 0)
            history.saveSpeed(video.id, 1f)
        }
    }
}
