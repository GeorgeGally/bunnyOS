package com.bunnyos.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TitleGlideTest {
    private val distance = 400f
    private val speed = 40f
    private val cycle = TitleGlide.cycle(distance, speed)

    @Test fun `a title holds still at its start before it moves`() {
        assertEquals(0f, TitleGlide.travelled(0f, distance, speed), 0f)
        assertEquals(0f, TitleGlide.travelled(TitleGlide.REST, distance, speed), 0f)
        assertTrue(TitleGlide.resting(TitleGlide.REST - 0.01f, distance, speed))
        assertFalse(TitleGlide.resting(TitleGlide.REST + 0.5f, distance, speed))
    }

    @Test fun `it comes round to its start and rests there again`() {
        assertEquals(distance, TitleGlide.travelled(cycle - 0.0005f, distance, speed), 0.01f)
        assertEquals(0f, TitleGlide.travelled(cycle + 0.5f, distance, speed), 0f)
        assertTrue(TitleGlide.resting(cycle + 0.5f, distance, speed))
    }

    @Test fun `it never jumps or goes back within a trip`() {
        val dt = 1f / 60f
        var last = 0f
        var age = 0f
        while (age < cycle - dt) {
            val now = TitleGlide.travelled(age, distance, speed)
            assertTrue("went back at $age", now >= last)
            assertTrue("jumped at $age", now - last <= speed * dt * 1.01f)
            last = now
            age += dt
        }
    }

    @Test fun `it starts and stops gently`() {
        val soon = TitleGlide.travelled(TitleGlide.REST + 0.1f, distance, speed)
        assertTrue(soon > 0f && soon < speed * 0.1f / 2f)
        val late = distance - TitleGlide.travelled(cycle - 0.1f, distance, speed)
        assertTrue(late > 0f && late < speed * 0.1f / 2f)
    }

    @Test fun `a trip too short to reach speed still ends where it began`() {
        val short = 10f
        val c = TitleGlide.cycle(short, speed)
        assertEquals(short, TitleGlide.travelled(c - 0.0005f, short, speed), 0.01f)
        assertEquals(short / 2f, TitleGlide.travelled(TitleGlide.REST + (c - TitleGlide.REST) / 2f, short, speed), 0.01f)
    }

    @Test fun `nothing to travel is always at rest`() {
        assertEquals(0f, TitleGlide.travelled(5f, 0f, speed), 0f)
        assertTrue(TitleGlide.resting(5f, 0f, speed))
    }

    // the captain's report: the song title's first letters looked blurred. At rest the start is fully solid, and while
    // the title glides the letters leaving on the left soften over less than a quarter of a letter, so the first
    // letters in view are drawn whole (the old fade was 0.9 of a letter, two letters half see-through most of the time)
    @Test fun `the first letters are sharp at rest and barely soften while leaving`() {
        val size = 20f
        val trip = 260f
        val fade = size * TitleGlide.LEFT_FADE
        assertEquals(1f, TitleGlide.leftEdge(0f, trip, fade), 0f)
        assertEquals(1f, TitleGlide.leftEdge(trip, trip, fade), 0f)
        assertTrue(TitleGlide.LEFT_FADE <= .25f)
        // a letter that has moved a quarter letter past the edge is already gone, not lingering half drawn
        assertEquals(0f, TitleGlide.leftEdge(size * .25f, trip, fade), 0f)
    }
}
