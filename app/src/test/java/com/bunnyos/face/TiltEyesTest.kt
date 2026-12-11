package com.bunnyos.face

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class TiltEyesTest {
    private val g = 9.81f

    /** Feed a steady reading for [seconds] at 50 Hz, stepping the spring as a 60 Hz frame clock would. */
    private fun TiltEyes.hold(ax: Float, ay: Float, az: Float, seconds: Float): TiltEyes {
        var t = 0f
        while (t < seconds) { sample(ax, ay, az, 0.02f); step(0.02f); t += 0.02f }
        return this
    }

    /** Tilted by [deg] towards the screen direction (dx, dy): x right, y down. */
    private fun tilted(deg: Double, dx: Float, dy: Float): FloatArray {
        val s = sin(deg * PI / 180).toFloat() * g
        val c = cos(deg * PI / 180).toFloat() * g
        // gravity pulls towards (dx, dy) on screen; the sensor reports the opposite push
        return floatArrayOf(-dx * s, dy * s, c)
    }

    @Test fun flatHasNoPull() {
        val t = TiltEyes().hold(0f, 0f, g, 1f)
        assertEquals(0f, t.x, 1e-3f); assertEquals(0f, t.y, 1e-3f)
    }

    @Test fun eyesSlideTowardsGravity() {
        for ((dx, dy) in listOf(-1f to 0f, 1f to 0f, 0f to -1f, 0f to 1f)) {
            val a = tilted(30.0, dx, dy)
            val t = TiltEyes().hold(0f, 0f, g, 0.5f).hold(a[0], a[1], a[2], 0.8f)
            assertTrue("x for $dx,$dy was ${t.x}", if (dx == 0f) kotlin.math.abs(t.x) < 0.05f else t.x * dx > 0.4f)
            assertTrue("y for $dx,$dy was ${t.y}", if (dy == 0f) kotlin.math.abs(t.y) < 0.05f else t.y * dy > 0.4f)
        }
    }

    @Test fun overshootsThenSettles() {
        val a = tilted(30.0, 1f, 0f)
        val t = TiltEyes().hold(0f, 0f, g, 0.5f)
        var peak = 0f
        var s = 0f
        while (s < 1.5f) { t.sample(a[0], a[1], a[2], 0.02f); t.step(0.02f); peak = maxOf(peak, t.x); s += 0.02f }
        assertTrue("spring should overshoot: peak $peak vs ${t.x}", peak > t.x * 1.05f)
    }

    @Test fun tinyTremorStaysInDeadZone() {
        val a = tilted(2.5, 1f, 0f)
        val t = TiltEyes().hold(0f, 0f, g, 0.3f).hold(a[0], a[1], a[2], 1f)
        assertEquals(0f, t.x, 1e-3f)
    }

    @Test fun pendantRestsWithOnlyALean() {
        // hung screen out: gravity points to 6 o'clock in the screen plane
        val t = TiltEyes().hold(0f, g, 0f, 30f)
        assertTrue("lean ${t.y}", t.y > 0.2f && t.y < 0.7f)
        assertEquals(0f, t.x, 1e-3f)
    }

    @Test fun joltAndShake() {
        val t = TiltEyes().hold(0f, 0f, g, 0.5f)
        assertEquals(TiltEyes.Event.JOLT, t.sample(16f, 0f, g, 0.02f))
        t.hold(0f, 0f, g, 0.3f)
        assertEquals(TiltEyes.Event.JOLT, t.sample(-16f, 0f, g, 0.02f))
        t.hold(0f, 0f, g, 0.3f)
        assertEquals(TiltEyes.Event.SHAKE, t.sample(16f, 0f, g, 0.02f))
    }

    @Test fun leavingAPoseNeverLooksTheOtherWay() {
        // held upright for a while, then laid flat: the eyes come back to centre, not past it
        val t = TiltEyes().hold(0f, g, 0f, 20f)
        var s = 0f
        while (s < 3f) { t.sample(0f, 0f, g, 0.02f); t.step(0.02f); assertTrue("y ${t.y}", t.y > -0.2f); s += 0.02f }
    }

    @Test fun shapeKeepsDirectionAndLimit() {
        val (x, y) = TiltEyes.shape(3f, 4f)
        assertEquals(0.6f, x, 1e-4f); assertEquals(0.8f, y, 1e-4f)
    }
}
