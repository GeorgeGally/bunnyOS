package com.bunnyos.voice

/** Lets one warm-up through per [everyMs]; the first always passes. Not thread-safe on purpose: only the page calls it. */
internal class WarmGate(private val everyMs: Long) {
    private var last = Long.MIN_VALUE

    fun allow(now: Long): Boolean {
        if (last != Long.MIN_VALUE && now - last < everyMs) return false
        last = now
        return true
    }
}
