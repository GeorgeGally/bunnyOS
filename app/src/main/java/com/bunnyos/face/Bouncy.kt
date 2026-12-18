package com.bunnyos.face

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * A one-dimensional spring that rests at [target]. [kick] pushes it off target; low damping makes
 * it overshoot and wobble before settling, which is where the toy bounce comes from.
 */
class Bouncy(private val k: Float, private val z: Float, start: Float = 0f) {
    var x = start; private set
    private var v = 0f
    var target = start

    /** Jump `amount` away from the target and let the spring bring it back. */
    fun kick(amount: Float) { x = target + amount; v = 0f }

    /** Come to rest on the target at once. */
    fun rest() { x = target; v = 0f }

    /** Too close to its target and too slow to see. */
    val settled get() = abs(x - target) < 0.001f && abs(v) < 0.01f

    fun step(dt: Float) {
        var rem = dt.coerceAtMost(0.1f)
        while (rem > 0f) {
            val st = minOf(rem, 1f / 240f)
            v += (k * (target - x) - 2f * z * sqrt(k) * v) * st
            x += v * st
            rem -= st
        }
    }
}
