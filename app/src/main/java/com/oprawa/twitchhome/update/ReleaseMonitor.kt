package com.oprawa.twitchhome.update

import android.content.Context
import androidx.compose.runtime.*
import com.oprawa.twitchhome.BuildConfig
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal fun releaseCheckDue(now: Long, last: Long, failed: Boolean): Boolean {
    val interval = if (failed) 3_600_000L else 86_400_000L
    return last <= 0 || now < last || now - last >= interval
}

/** Owned by the activity. Only the installed version and the public release tag matter. */
internal class ReleaseMonitor(
    context: Context,
    preferences: String = "update_schedule_v1",
    private val installed: String = BuildConfig.VERSION_NAME,
    private val lookup: suspend (String) -> ReleaseCheck = { ReleaseChecker.check(it) },
) {
    private val prefs = context.getSharedPreferences(preferences, Context.MODE_PRIVATE)
    private val checks = Mutex()
    var enabled by mutableStateOf(prefs.getBoolean("enabled", true))
        private set
    var available by mutableStateOf(if (enabled)
        cachedUpdate(prefs.getString("tag", null), installed)?.tag?.removePrefix("v") else null)
        private set

    fun toggle() {
        enabled = !enabled
        available = null
        prefs.edit().clear().putBoolean("enabled", enabled).apply()
    }

    suspend fun checkIfDue() = checks.withLock {
        if (enabled && releaseCheckDue(System.currentTimeMillis(), prefs.getLong("last", 0),
                prefs.getBoolean("failed", false))) fetch()
    }

    suspend fun manual(): ReleaseCheck = checks.withLock { fetch() }

    private suspend fun fetch(): ReleaseCheck {
        val result = lookup(installed)
        if (enabled) {
            val edit = prefs.edit().putLong("last", System.currentTimeMillis())
                .putBoolean("failed", result is ReleaseCheck.Failure)
            // A transient connection failure must not hide a previously announced release.
            if (result is ReleaseCheck.Published || result == ReleaseCheck.Failure.NO_RELEASE) {
                val newer = cachedUpdate((result as? ReleaseCheck.Published)?.tag, installed)
                available = newer?.tag?.removePrefix("v")
                edit.putString("tag", newer?.tag)
            }
            edit.apply()
        }
        return result
    }
}
