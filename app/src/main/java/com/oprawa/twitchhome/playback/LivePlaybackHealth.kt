package com.oprawa.twitchhome.playback

/**
 * Sample normal playback only. A single seek, initial render, pause, background interval,
 * role change or burst of late frames must not permanently downgrade the user's stream.
 */
internal class LivePlaybackHealth {
    private var healthySinceMs: Long? = null
    private var lastRenderAtMs = 0L
    private var lastCount = -1
    private var previousHeight = -1
    private var sampleStartMs = 0L
    private var sampleRendered = 0
    private var sampleDrops = 0
    private var overloads = 0
    private var lastDowngradeMs: Long? = null

    enum class Event { NONE, FROZEN, OVERLOADED, STABLE }

    fun reset() {
        lastDowngradeMs = null
        suspendSampling()
    }

    fun suspendSampling() {
        healthySinceMs = null
        lastCount = -1
        overloads = 0
    }

    fun sample(nowMs: Long, height: Int, rendered: Int, dropped: Int, auto: Boolean): Event {
        if (height <= 0 || rendered < 0 || dropped < 0) {
            suspendSampling()
            return Event.NONE
        }
        if (lastCount < 0 || rendered < lastCount || previousHeight != height || dropped < sampleDrops) {
            healthySinceMs = nowMs
            lastRenderAtMs = nowMs
            lastCount = rendered
            previousHeight = height
            overloads = 0
            startWindow(nowMs, rendered, dropped)
            return Event.NONE
        }
        if (lastCount != rendered) {
            lastRenderAtMs = nowMs
            lastCount = rendered
        } else if (nowMs - lastRenderAtMs >= 12_000) {
            suspendSampling()
            return Event.FROZEN
        }
        if (nowMs - sampleStartMs >= 4_000) {
            val late = (dropped - sampleDrops).toLong()
            val total = late + rendered - sampleRendered
            startWindow(nowMs, rendered, dropped)
            val bad = late >= 24 && late * 4 >= total
            overloads = if (auto && bad) overloads + 1 else 0
            if (bad || (late >= 8 && late * 10 >= total)) healthySinceMs = nowMs
            if (overloads >= 2 && lastDowngradeMs?.let { nowMs - it >= 25_000 } != false) {
                lastDowngradeMs = nowMs
                overloads = 0
                return Event.OVERLOADED
            }
        }
        if (nowMs - (healthySinceMs ?: nowMs) >= 120_000 && nowMs - lastRenderAtMs < 2_000) {
            healthySinceMs = nowMs
            return Event.STABLE
        }
        return Event.NONE
    }

    private fun startWindow(nowMs: Long, rendered: Int, dropped: Int) {
        sampleStartMs = nowMs
        sampleRendered = rendered
        sampleDrops = dropped
    }
}
