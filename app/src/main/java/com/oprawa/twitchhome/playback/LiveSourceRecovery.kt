package com.oprawa.twitchhome.playback

/** One restart per incident. Only explicit play/retry or two healthy minutes renew it. */
internal class LiveSourceRecovery {
    private var used = false

    fun reset() { used = false }

    fun claim(isLive: Boolean, isRecoverable: Boolean, foreground: Boolean, hasItem: Boolean): Boolean {
        if (used || !isLive || !isRecoverable || !foreground || !hasItem) return false
        used = true
        return true
    }
}

/** Bounded even for cyclic causes. Exception messages can contain signed media URIs. */
internal fun playbackErrorCauses(error: Throwable): List<Throwable> =
    generateSequence(error) { it.cause }.take(8).toList()

internal fun safePlaybackErrorCauseNames(error: Throwable): String =
    playbackErrorCauses(error).joinToString(">") { it.javaClass.simpleName.ifBlank { "Throwable" } }
