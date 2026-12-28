package com.bunnyos.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadStartTest {
    private val text = 100 // eight seconds of speech

    /** Plays a sentence made at [speed] times real time after [delay] ms, 100 ms of speech at a time; returns when it started, or null if it ran dry. */
    private fun startedAt(speed: Double, delay: Long, characters: Int = text): Long? {
        val length = characters * 80L
        val start = HeadStart(characters, 1f)
        var began = -1L
        for (made in 100..length step 100) {
            val at = delay + (made / speed).toLong()
            if (began >= 0 && at - began > made - 100) return null
            if (began < 0 && start.ready(made, at)) began = at
        }
        return if (began >= 0) began else delay + (length / speed).toLong()
    }

    @Test fun aFastWatchStartsAlmostAtOnce() {
        assertTrue(startedAt(10.0, 50)!! < 400)
    }

    @Test fun aSlowWatchWaitsButNeverRunsDry() {
        for (speed in listOf(.3, .6, .9, 1.1, 1.5, 3.0)) for (delay in listOf(0L, 300L, 1000L))
            assertTrue("speed $speed delay $delay", startedAt(speed, delay) != null)
    }

    @Test fun aScrapOfSoundIsNotEnough() {
        assertFalse(HeadStart(5, 1f).ready(100, 1))
        assertTrue(HeadStart(5, 1f).ready(400, 100))
    }

    @Test fun aFirstPieceAloneSaysNothingOfThePace() {
        val start = HeadStart(text, 1f)
        assertFalse(start.ready(500, 2_000))
        assertTrue(start.ready(1_000, 2_050))
    }

    @Test fun pausesBeforeItRunsDryAndGoesOnWithACushion() {
        val r = Refill()
        assertEquals(Refill.Do.NOTHING, r.look(400, false))
        assertEquals(Refill.Do.PAUSE, r.look(150, false))
        assertEquals(Refill.Do.NOTHING, r.look(500, false))
        assertEquals(Refill.Do.RESUME, r.look(600, false))
        assertEquals(Refill.Do.PAUSE, r.look(90, false))
        assertEquals("the second time it wants more", Refill.Do.NOTHING, r.look(900, false))
        assertEquals(Refill.Do.RESUME, r.look(1_200, false))
        assertEquals(2, r.pauses)
    }

    @Test fun theEndOfASentenceIsNeverHeldBack() {
        val r = Refill()
        assertEquals(Refill.Do.NOTHING, r.look(10, true))
        r.look(10, false)
        assertEquals(Refill.Do.RESUME, r.look(10, true))
    }

    @Test fun samplesSurviveAnyCut() {
        val pcm = ShortArray(501) { (it * 131 - 32_768).toShort() }
        val bytes = ByteArray(pcm.size * 2) { (pcm[it / 2].toInt() shr (it % 2 * 8)).toByte() }
        for (cut in listOf(1, 2, 3, 7, 255, 1002)) {
            val join = PcmJoin()
            val out = bytes.toList().chunked(cut).flatMap { join.samples(it.toByteArray()).toList() }
            assertEquals("cut $cut", pcm.toList(), out)
        }
        assertEquals(0, PcmJoin().samples(ByteArray(0)).size)
    }
}
