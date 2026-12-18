package com.bunnyos.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SleepyHopTest {
    private val frame = 1f / 60f

    @Test fun nothingMovesUntilATap() {
        val hop = SleepyHop()
        repeat(120) { hop.step(frame) }
        assertFalse(hop.moving)
        assertEquals(0f, hop.glow, 0f)
        assertTrue(hop.drifts.all { it >= SleepyHop.DRIFT })
    }

    @Test fun aTapHopsSquashesAndSettles() {
        val hop = SleepyHop()
        hop.tap()
        var top = 0f
        var flat = 0f
        repeat(120) { hop.step(frame); top = maxOf(top, hop.height); flat = minOf(flat, hop.stretch) }
        assertTrue("rose to $top", top in .9f..1f)
        assertTrue("squashed to $flat", flat < -.05f)
        assertFalse(hop.moving)
        assertEquals(0f, hop.height, 0f)
        assertEquals(0f, hop.stretch, 0f)
        assertTrue(hop.rested > 0f)
    }

    @Test fun anyNumberOfTapsStaysOneSmoothHop() {
        for (every in listOf(1, 4, 9, 20, 37)) {
            val hop = SleepyHop()
            var before = 0f
            var beforeStretch = 0f
            repeat(600) { i ->
                if (i % every == 0) hop.tap()
                hop.step(frame)
                assertTrue("height ${hop.height}", hop.height in 0f..1f)
                assertTrue("a jump of ${hop.height - before} tapping every $every frames", abs(hop.height - before) < .12f)
                assertTrue("stretch ${hop.stretch}", abs(hop.stretch) <= SleepyHop.MOST)
                assertTrue("a snap of ${hop.stretch - beforeStretch}", abs(hop.stretch - beforeStretch) < .06f)
                before = hop.height
                beforeStretch = hop.stretch
            }
            repeat(150) { hop.step(frame) }
            assertFalse("settles after tapping every $every frames", hop.moving)
        }
    }

    @Test fun slowFramesLandToo() {
        val hop = SleepyHop()
        hop.tap()
        repeat(60) { hop.step(.05f) }
        assertFalse(hop.moving)
    }

    @Test fun theSoundIsQuietAndEndsInSilence() {
        val pcm = HopSounds.Tunes.sleepy()
        assertTrue(pcm.size / HopSounds.Tunes.RATE.toFloat() in .1f..1f)
        assertTrue(pcm.maxOf { abs(it.toInt()) } in 2000..(Short.MAX_VALUE * .2f).toInt())
        assertEquals(0, pcm.last().toInt())
        assertTrue(abs(pcm.first().toInt()) < 400)
    }
}
