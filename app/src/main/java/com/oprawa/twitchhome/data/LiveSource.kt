package com.oprawa.twitchhome.data

/**
 * One resolved Twitch session. A second request to the same entry URL can create
 * another session and repeat the preroll. Keep only the index and a preview time in RAM,
 * never media or a sliding playlist. No shared URL map, account or disk storage.
 */
class LiveSource internal constructor(
    internal val url: String,
    private val nowMs: () -> Long,
) {
    internal class Request(val id: Long, val index: ByteArray?)

    private var generation = 0L
    private var index: ByteArray? = null
    private var offeredAt: Long? = null
    private data class PreviewTime(val programMs: Long, val observedMs: Long)
    private var preview: PreviewTime? = null
    private var handedOff: PreviewTime? = null

    @Synchronized internal fun rememberPreviewTime(programMs: Long?) {
        if (offeredAt != null) return
        preview = if (index != null && programMs != null) PreviewTime(programMs, nowMs()) else null
    }

    @Synchronized internal fun takePreviewTime(): Long? {
        val saved = handedOff ?: return null
        handedOff = null
        return saved.programMs.takeIf { nowMs() - saved.observedMs in 0..5_000L }
    }

    // Only validated preview handoff, a recent ON_STOP or an expired media window
    // within this session may arm a reuse.
    // A normal retry, decoder repair or channel change must open a fresh source.
    @Synchronized internal fun offer(fromPreview: Boolean = false) {
        offeredAt = nowMs()
        if (!fromPreview) preview = null
        handedOff = null
    }

    @Synchronized internal fun begin(): Request {
        val reusable = offeredAt?.let { nowMs() - it in 0..MAX_IDLE_MS } == true
        offeredAt = null
        if (!reusable) index = null
        handedOff = if (index != null) preview else null
        preview = null
        return Request(++generation, index)
    }

    @Synchronized internal fun loaded(id: Long, bytes: ByteArray) {
        if (id != generation || bytes.isEmpty() || bytes.size > MAX_MASTER_BYTES) return
        val data = bytes.toString(Charsets.UTF_8)
        if (!data.startsWith("#EXTM3U") || !data.contains("\n#EXT-X-STREAM-INF:") ||
            data.contains("\n#EXTINF:") || data.contains("\n#EXT-X-TARGETDURATION:")) return
        index = bytes
    }

    @Synchronized internal fun discard() {
        generation++
        index = null
        offeredAt = null
        preview = null
        handedOff = null
    }

    internal companion object {
        const val MAX_MASTER_BYTES = 128 * 1024
        const val MAX_IDLE_MS = 60_000L
    }
}
