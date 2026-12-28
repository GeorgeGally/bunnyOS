package com.bunnyos.friends.face

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * The extra motion of the thinking pose, on top of [FaceState.THINKING]: a quick head-tilt "pop" the instant the
 * finger lifts, then the eyes looking up and from one side to the other, the head turning and tilting after them
 * with a little "hmm" bob, a blink as the eyes cross over, both ears flicking in turn, and one paw held up under
 * the chin that rises and falls a little with the breath.
 * Arithmetic of the seconds since thinking began; one instance per face, so a frame allocates nothing.
 */
internal class ThinkingLoop {
    var roll = 0f; private set
    var pitch = 0f; private set
    var yaw = 0f; private set
    /** Up is negative, as on the rig. */
    var bob = 0f; private set
    var gazeX = 0f; private set
    var gazeY = 0f; private set
    /** How shut the lids are, 0..1. */
    var blink = 0f; private set
    var earL = 0f; private set
    var earR = 0f; private set
    /** The thinking arm, at full pose: swung forward and in until its paw rests under the chin. */
    var armX = 0f; private set
    var armZ = 0f; private set
    var armLift = 0f; private set
    var armOut = 0f; private set

    /** Sets every offset for [seconds] into thinking; zero or less is no motion at all. */
    fun at(seconds: Float): ThinkingLoop {
        if (seconds <= 0f) {
            roll = 0f; pitch = 0f; yaw = 0f; bob = 0f; gazeX = 0f; gazeY = 0f; blink = 0f; earL = 0f; earR = 0f
            armX = 0f; armZ = 0f; armLift = 0f; armOut = 0f
            return this
        }
        val pi = PI.toFloat()
        val tau = 2f * pi
        // overshoot of the head tilt in the first half second, so the pose reads as a reaction, not a fade
        val pop = exp(-seconds * 7f) * sin(seconds * 14f)
        // the look starts from the pose's own side and eases in, so the first second is the pop alone
        val settle = 1f - exp(-seconds * 1.5f)
        val angle = seconds / LOOK_S * tau
        val side = cos(angle) * settle
        // the eyes trace a loop over the top, highest as they cross from one side to the other
        val up = sin(2f * angle) * settle
        gazeX = GAZE_SIDE * side
        gazeY = -GAZE_UP * (1f + up) * .5f
        // the head follows the eyes, a little behind them
        val follow = cos(angle - .5f) * settle
        yaw = .07f * follow
        roll = -.05f * pop + .05f * follow
        pitch = .025f * (1f - up) * .5f * settle - .015f * pop
        // a soft "hmm" dip each time the head arrives at a side
        bob = -.006f * (1f - cos(2f * angle - 1f)) * .5f * settle
        // people blink as the eyes jump: one quick blink as the look crosses back the other way
        val crossing = ((seconds - LOOK_S * .75f) % LOOK_S + LOOK_S) % LOOK_S
        blink = if (seconds > LOOK_S * .5f && crossing < BLINK_S) sin(crossing / BLINK_S * pi) else 0f
        earL = .16f * flick(seconds, 1f, 0f)
        earR = .12f * flick(seconds, 2f, .5f)
        val breath = sin(seconds / BREATH_S * tau)
        armX = ARM_FORWARD + .03f * breath
        armZ = ARM_IN + .025f * breath
        armLift = ARM_UP + .02f * breath
        armOut = ARM_OUT
        return this
    }

    /** A quick out-and-back of one ear, once a [FLICK_S] cycle, not before [after] seconds, [offset] of a cycle late. */
    private fun flick(seconds: Float, after: Float, offset: Float): Float {
        if (seconds <= after) return 0f
        val phase = ((seconds / FLICK_S + 1f - offset) % 1f)
        return if (phase in .62f..0.80f) sin((phase - .62f) / .18f * PI.toFloat()) else 0f
    }

    companion object {
        /** One full look, from one side to the other and back. */
        const val LOOK_S = 4.2f
        const val BLINK_S = .16f
        const val GAZE_SIDE = .024f
        const val GAZE_UP = .014f
        const val FLICK_S = 3.4f
        const val BREATH_S = 3.1f
        // the sleeve is too short to reach the chin by turning alone, so the shoulder also lifts and steps forward
        const val ARM_FORWARD = 1.3f
        const val ARM_IN = 1.2f
        const val ARM_UP = -.45f
        const val ARM_OUT = .3f
    }
}
