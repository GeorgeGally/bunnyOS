package com.bunnyos.friends

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class LiftJumpTest {
    private val g = 9.81f
    private val dt = .02f

    /** Feeds [seconds] of a watch whose up-axis tilts by [tilt] (rad) and swings by [swing] (rad, at [swingHz]); [push] is extra vertical acceleration. */
    private fun run(
        detector: LiftJump, seconds: Float, tilt: Float = .4f, swing: Float = 0f, swingHz: Float = 0f,
        from: Float = 0f, blocked: Boolean = false, push: (Float) -> Float = { 0f },
    ): Int {
        var jumps = 0
        var t = 0f
        while (t < seconds) {
            val at = from + t
            val a = tilt + swing * sin(2f * PI.toFloat() * swingHz * at)
            // up, in sensor axes: x right, z out of the screen
            val m = g + push(at)
            if (detector.sample(sin(a) * m, 0f, cos(a) * m, dt, blocked)) jumps++
            t += dt
        }
        return jumps
    }

    /** A quick lift: up by [peak] for [rise] s, then the arm stops and it pushes down by [stop] for [fall] s. */
    private fun lift(at: Float, peak: Float = 8f, rise: Float = .14f, stop: Float = 6f, fall: Float = .14f): (Float) -> Float = { t ->
        val x = t - at
        when {
            x < 0f -> 0f
            x < rise -> peak * sin(PI.toFloat() * x / rise)
            x < rise + fall -> -stop * sin(PI.toFloat() * (x - rise) / fall)
            else -> 0f
        }
    }

    @Test fun quickLiftJumps() {
        val d = LiftJump()
        assertEquals(1, run(d, 2.5f, push = lift(1.2f)))
    }

    @Test fun quickLiftJumpsWhateverTheTilt() {
        for (tilt in listOf(0f, .8f, 1.5f, -1.2f)) assertEquals("tilt $tilt", 1, run(LiftJump(), 2.5f, tilt = tilt, push = lift(1.2f)))
    }

    @Test fun smallHopJumps() {
        assertEquals(1, run(LiftJump(), 2.5f, push = lift(1.2f, peak = 6f, rise = .12f, stop = 4f, fall = .12f)))
    }

    @Test fun slowRaiseDoesNot() {
        // lifting the arm over a second and a half: gentle push, gentle stop
        val slow = lift(1f, peak = 2f, rise = .8f, stop = 1.5f, fall = .7f)
        assertEquals(0, run(LiftJump(), 4f, push = slow))
    }

    @Test fun softBumpDoesNot() {
        assertEquals(0, run(LiftJump(), 2.5f, push = lift(1.2f, peak = 3.5f, stop = 3f)))
    }

    @Test fun pushWithNoStopDoesNot() {
        // a sustained upward push that never stops is a ride, not a leap
        assertEquals(0, run(LiftJump(), 3f, push = { t -> if (t > 1f) 6f else 0f }))
    }

    @Test fun steadyWalkDoesNot() {
        // arm swing and heel strikes at two steps a second, after a settled start
        val walk: (Float) -> Float = { t -> if (t < 1f) 0f else 4f * sin(2f * PI.toFloat() * 2f * t) }
        assertEquals(0, run(LiftJump(), 12f, swing = .5f, swingHz = 1f, push = walk))
    }

    @Test fun hardWalkIsHeldOffWhileBlocked() {
        val stomp: (Float) -> Float = { t -> 8f * sin(2f * PI.toFloat() * 2f * t) }
        assertEquals(0, run(LiftJump(), 8f, blocked = true, push = stomp))
    }

    @Test fun wristTurnsAndTiltsDoNot() {
        // rolling the wrist hard and fast through a big angle changes no more than the direction of gravity
        assertEquals(0, run(LiftJump(), 6f, tilt = 0f, swing = 1.4f, swingHz = 1.5f))
        assertEquals(0, run(LiftJump(), 6f, tilt = 1f, swing = 1.0f, swingHz = 3f))
    }

    @Test fun typingDoesNot() {
        val taps: (Float) -> Float = { t -> if ((t * 6f) % 1f < .08f) 2.5f else 0f }
        assertEquals(0, run(LiftJump(), 6f, push = taps))
    }

    @Test fun cooldownHoldsSecondLiftForASecond() {
        val d = LiftJump()
        val both: (Float) -> Float = { t -> lift(1.2f)(t) + lift(1.9f)(t) + lift(3.4f)(t) }
        // the second falls inside the cooldown and the quiet spell, the third is clear of both
        assertEquals(2, run(d, 5f, push = both))
    }

    @Test fun blockedLiftDoesNotJumpAndDoesNotQueueOne() {
        val d = LiftJump()
        assertEquals(0, run(d, 2.5f, blocked = true, push = lift(1.2f)))
        // after the block clears, a fresh lift works again
        assertEquals(1, run(d, 2.5f, from = 0f, push = lift(1.2f)))
    }

    @Test fun liftIsSignedUpward() {
        val d = LiftJump()
        run(d, 1f)
        var peak = 0f
        var t = 0f
        while (t < .3f) {
            val m = g + lift(0f)(t)
            d.sample(sin(.4f) * m, 0f, cos(.4f) * m, dt)
            peak = maxOf(peak, d.lift); t += dt
        }
        assertTrue("peak $peak", peak > 3f)
        assertTrue(sqrt(peak * peak) < 9f)
    }
}
