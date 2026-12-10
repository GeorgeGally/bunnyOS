package com.bunnyos.face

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
