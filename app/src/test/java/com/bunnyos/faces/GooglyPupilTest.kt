package com.bunnyos.faces

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The captain: "googly eyes now erratic and not smooth". The pupils of the Googly and the Egg in the app, rolled by real
 * frame time on a trembling sensor: smooth, loose, following the watch, and always inside the white.
 */
class GooglyPupilTest {
    private val room = LiveGoogly.GOOGLY_ROOMS[0]
    private var seed = 7
    /** A still wrist's sensor: a few hundredths of a m/s² of trembling. */
    private fun tremble(): Float { seed = seed * 1103515245 + 12345; return ((seed ushr 8 and 0xFFFF) / 65536f - 0.5f) * 0.12f }

    /** Frames of [frame] seconds for [seconds], the sensor read at 50 a second; each frame's place, returned. */
    private fun GooglyPupil.run(seconds: Float, frame: Float, x: (Float) -> Float, y: (Float) -> Float = { 6f }): List<Pair<Float, Float>> {
        val out = ArrayList<Pair<Float, Float>>()
        var t = 0f
        var read = 0f
        while (t < seconds) {
            while (read <= t) { feel(x(read) + tremble(), y(read) + tremble(), 7.75f); read += 0.02f }
            step(frame)
            t += frame
            out += this.x to this.y
        }
        return out
    }

    @Test fun `held up they fall to the bottom, lean they roll to the side, and a trembling wrist does not twitch them`() {
        val pupil = GooglyPupil(room)
        val held = pupil.run(3f, 1 / 60f, { 0f })
        assertTrue("at the bottom: ${held.last()}", held.last().second > 0.95f * room)
        // held still, with the sensor trembling: they lie still, no twitching
        val still = held.takeLast(60)
        assertTrue(still.zipWithNext().all { (a, b) -> hypot(b.first - a.first, b.second - a.second) < 0.3f })
        // the left side of the watch down, as a wrist turns, in a third of a second: off to the left, and smoothly, its
        // speed never jumping from one frame to the next by more than a tenth of the white a second
        val lean = pupil.run(2f, 1 / 60f, { t -> 5f * minOf(1f, t / 0.3f) })
        assertTrue("rolled left: ${lean.last()}", lean.last().first < -0.5f * room)
        val speeds = lean.zipWithNext().map { (a, b) -> hypot(b.first - a.first, b.second - a.second) * 60f }
        val jump = speeds.zipWithNext().maxOf { (a, b) -> abs(b - a) }
        assertTrue("no snapping: $jump", jump < 0.1f * room * 60f / 6f)
    }

    @Test fun `loose, flung it runs on, bounces off the rim and rolls along it, inside the white however hard it is shaken`() {
        val pupil = GooglyPupil(room)
        pupil.run(2f, 1 / 60f, { 0f }, { 0f })
        // a hard shake from side to side
        val shaken = pupil.run(3f, 1 / 60f, { t -> 14f * sin(t * 25f) }, { t -> 9f + 4f * sin(t * 31f) })
        assertTrue("inside: ${shaken.maxOf { hypot(it.first, it.second) }} in $room", shaken.all { hypot(it.first, it.second) <= room + 1e-3f })
        // it moved about a good deal: loose
        assertTrue(shaken.maxOf { it.first } - shaken.minOf { it.first } > room)
        // a quick flick and back to level: it keeps rolling a while after, it does not stop dead
        val flick = pupil.run(0.15f, 1 / 60f, { 9f }, { 0f })
        val after = pupil.run(0.6f, 1 / 60f, { 0f }, { 0f })
        val moving = after.zipWithNext().count { (a, b) -> hypot(b.first - a.first, b.second - a.second) > 0.05f }
        assertTrue("still rolling after the flick: $moving frames of ${after.size} (from ${flick.last()})", moving > after.size / 3)
    }

    @Test fun `driven by real frame time, at 30 frames a second or 90 it ends up in the same place`() {
        val slow = GooglyPupil(room).run(2f, 1 / 30f, { 4f })
        val fast = GooglyPupil(room).run(2f, 1 / 90f, { 4f })
        seed = 7
        assertEquals(slow.last().first, fast.last().first, 0.08f * room)
        assertEquals(slow.last().second, fast.last().second, 0.08f * room)
    }
}
