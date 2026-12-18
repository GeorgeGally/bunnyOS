package com.bunnyos.game

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * The sleeping Friend's answer to a tap: one slow hop in moon gravity that lands with a soft squash. A tap in mid-air lifts it
 * back to the same height and no further, so any number of taps stays one smooth movement.
 */
internal class SleepyHop {
    /** Height above the seat, 0 to 1. */
    var height = 0f
        private set

    /** Stretched tall above 0, squashed flat below it. */
    var stretch = 0f
        private set

    /** How bright the tap has made the stars, 0 to 1. */
    var glow = 0f
        private set

    /** Seconds each drifting z (or little star) has been in the air; [DRIFT] or more is gone. */
    val drifts = FloatArray(4) { DRIFT }

    /** Seconds since the last hop was over, for what the Friend does at rest. */
    var rested = 0f
        private set

    private var speed = 0f
    private var stretching = 0f
    private var lit = 0f

    /** In the air or still wobbling. */
    val moving get() = height > 0f || speed != 0f || stretch != 0f

    fun tap() {
        speed = sqrt(2f * GRAVITY * (1f - height).coerceAtLeast(0f))
        lit = LIT
        // one at a time, so quick taps make a trail and not a heap
        if (drifts.all { it >= DRIFT || it > GAP }) drifts.indexOfFirst { it >= DRIFT }.let { if (it >= 0) drifts[it] = 0f }
    }

    fun step(dt: Float) {
        var left = dt
        while (left > 0f) {
            move(minOf(left, STEP))
            left -= STEP
        }
        for (i in drifts.indices) drifts[i] = (drifts[i] + dt).coerceAtMost(DRIFT)
        lit = (lit - dt).coerceAtLeast(0f)
        glow += ((if (lit > 0f) 1f else 0f) - glow) * (dt * 7f).coerceAtMost(1f)
        rested = if (moving) 0f else rested + dt
    }

    private fun move(dt: Float) {
        val airborne = height > 0f || speed > 0f
        if (airborne) {
            speed -= GRAVITY * dt
            height = (height + speed * dt).coerceAtMost(1f)
            if (height <= 0f) {
                stretching += speed * THUD
                height = 0f
                speed = 0f
            }
        }
        val rest = if (height > 0f) speed * LEAN else 0f
        stretching += ((rest - stretch) * SPRING - stretching * DAMPING) * dt
        stretch = (stretch + stretching * dt).coerceIn(-MOST, MOST)
        if (height == 0f && speed == 0f && abs(stretch) < .002f && abs(stretching) < .02f) {
            stretch = 0f
            stretching = 0f
        }
    }

    companion object {
        /** Seconds a z takes to float up and fade. */
        const val DRIFT = 1.6f
        const val MOST = .2f
        private const val GAP = .45f
        private const val LIT = .7f
        private const val STEP = .008f
        private const val GRAVITY = 14f
        private const val LEAN = .022f
        private const val THUD = .4f
        private const val SPRING = 260f
        private const val DAMPING = 15f
    }
}
