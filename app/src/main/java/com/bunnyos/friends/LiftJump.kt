package com.bunnyos.friends

import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Spots a quick lift of the watch, like snapping the arm up or a small hop, from raw accelerometer samples.
 *
 * Gravity is tracked with a slow low-pass; the lift is the part of each sample along that gravity direction, minus
 * gravity itself. Turning the wrist only swings the sample around at the same length, so along gravity it can
 * never rise above 1 g: rotation alone cannot read as a lift. A jump is one clean upward spike (above [UP]) that
 * ends within [MAX_RISE] in a clear drop (below −[DROP]) as the arm stops, out of a quiet spell of [QUIET], and at
 * least [COOLDOWN] after the last jump. Slow raises are too gentle, steady walking never has a quiet spell, and
 * the caller holds it off while walking, shaking or in conversation by passing `blocked`.
 */
class LiftJump {
    private var gx = 0f
    private var gy = 0f
    private var gz = 0f
    private var primed = false
    private var time = 0f
    private var up = 0f
    private var busyAt = -10f
    private var firedAt = -10f
    private var risingAt = -1f
    private var peak = 0f

    /** The smoothed acceleration along the world vertical, m/s², positive upward. */
    val lift: Float get() = up

    fun reset() { primed = false; up = 0f; risingAt = -1f; busyAt = -10f }

    /** One accelerometer sample, [dt] seconds after the previous. True when this sample completes a jump. */
    fun sample(ax: Float, ay: Float, az: Float, dt: Float, blocked: Boolean = false): Boolean {
        time += dt
        if (!primed) {
            gx = ax; gy = ay; gz = az; primed = true; up = 0f
            return false
        }
        val g = sqrt(gx * gx + gy * gy + gz * gz)
        if (g < 4f) { gx = ax; gy = ay; gz = az; return false }
        val raw = (ax * gx + ay * gy + az * gz) / g - g
        up += (raw - up) * (1f - exp(-dt / SMOOTH_TAU))
        // gravity follows slowly, and not at all while something is clearly pushing the watch
        if (kotlin.math.abs(raw) < FOLLOW_BELOW) {
            val a = 1f - exp(-dt / GRAVITY_TAU)
            gx += (ax - gx) * a; gy += (ay - gy) * a; gz += (az - gz) * a
        }

        if (blocked) { busyAt = time; risingAt = -1f; return false }
        if (risingAt < 0f) {
            if (kotlin.math.abs(up) > ACTIVE) {
                val quiet = time - busyAt >= QUIET
                busyAt = time
                if (up > ACTIVE && quiet && time - firedAt >= COOLDOWN) { risingAt = time; peak = up }
            }
            return false
        }
        if (up > peak) peak = up
        busyAt = time
        if (time - risingAt > MAX_RISE) { risingAt = -1f; return false }
        if (up < -DROP) {
            val jumped = peak >= UP
            risingAt = -1f
            if (jumped) { firedAt = time; return true }
        }
        return false
    }

    companion object {
        /** Upward push (m/s²) a lift must reach, the drop that must follow it, and the push that starts watching. */
        const val UP = 4.2f
        const val DROP = 2.2f
        const val ACTIVE = 1.8f
        const val MAX_RISE = .45f
        const val QUIET = .5f
        const val COOLDOWN = 1f
        const val SMOOTH_TAU = .025f
        const val GRAVITY_TAU = .6f
        const val FOLLOW_BELOW = 3f
    }
}
