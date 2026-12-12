package com.bunnyos.eightball

/** One throw per wrist flick. Re-arm only after the watch has settled near gravity. */
internal class ShakeGesture {
    private var calmSince: Long? = null
    private var ready = false

    fun sample(timeNanos: Long, x: Float, y: Float, z: Float): Boolean {
        val magnitudeSquared = x * x + y * y + z * z
        if (magnitudeSquared in 7f * 7f..13f * 13f) {
            val start = calmSince ?: timeNanos
            calmSince = start
            if (timeNanos - start >= 400_000_000L) ready = true
        } else {
            calmSince = null
            if (ready && magnitudeSquared >= 18f * 18f) {
                ready = false
                return true
            }
        }
        return false
    }
}
