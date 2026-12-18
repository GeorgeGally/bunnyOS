package com.bunnyos

import com.bunnyos.face.TiltEyes

/**
 * The Friend's shake, turned into "next note": the same [TiltEyes] jolt counting (firm jolts only,
 * so walking and small wrist movements do not count), with at most one change per [GAP] seconds.
 */
internal class ShakeToNext {
    private val tilt = TiltEyes()
    private var time = 0f
    private var lastNext = -GAP

    /** One accelerometer sample, [dt] seconds after the previous; true when the note should change. */
    fun sample(ax: Float, ay: Float, az: Float, dt: Float): Boolean {
        time += dt
        if (tilt.sample(ax, ay, az, dt) != TiltEyes.Event.SHAKE || time - lastNext < GAP) return false
        lastNext = time
        return true
    }

    companion object {
        const val GAP = 1f
    }
}
