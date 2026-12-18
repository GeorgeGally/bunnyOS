package com.bunnyos.friends.face

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * The extra motion of the thinking pose, on top of [FaceState.THINKING]: a quick head-tilt "pop" the instant the
 * finger lifts, then a slow wondering sway, eyes wandering up and aside, and an ear flicking now and then.
 * Arithmetic of the seconds since thinking began; one instance per face, so a frame allocates nothing.
 */
internal class ThinkingLoop {
    var roll = 0f; private set
    var pitch = 0f; private set
    var gazeX = 0f; private set
    var gazeY = 0f; private set
    var earL = 0f; private set

    /** Sets every offset for [seconds] into thinking; zero or less is no motion at all. */
    fun at(seconds: Float): ThinkingLoop {
        if (seconds <= 0f) { roll = 0f; pitch = 0f; gazeX = 0f; gazeY = 0f; earL = 0f; return this }
        val tau = 2f * PI.toFloat()
        // overshoot of the head tilt in the first half second, so the pose reads as a reaction, not a fade
        val pop = exp(-seconds * 7f) * sin(seconds * 14f)
        val sway = sin(seconds / SWAY_S * tau)
        val drift = sin(seconds / (SWAY_S * 1.7f) * tau + 1.3f)
        val phase = (seconds % FLICK_S) / FLICK_S
        val flick = if (seconds > 1f && phase in .62f..0.80f) sin((phase - .62f) / .18f * PI.toFloat()) else 0f
        roll = -.05f * pop + .035f * sway
        pitch = .02f * sway * sway - .015f * pop
        gazeX = .007f * (1f + drift)
        gazeY = -.007f * (1f + sway)
        earL = .14f * flick
        return this
    }

    companion object {
        const val SWAY_S = 2.6f
        const val FLICK_S = 3.4f
    }
}
