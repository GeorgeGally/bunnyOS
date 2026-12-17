package com.bunnyos.talk

import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TalkEnvelopeTest {
    @Test fun quietThenLoudShowsAsLowThenFullBars() {
        val pcm = ShortArray(2800) { if (it < 1400) 300 else 9000 }
        val env = TalkEnvelope.fromPcm(pcm, pcm.size)!!
        assertEquals(TalkEnvelope.BARS, env.size)
        assertTrue(env.first() < .4f)
        assertEquals(1f, env.last(), .001f)
        assertTrue(env.all { it in 0f..1f })
    }

    @Test fun silenceOrTooShortHasNoEnvelope() {
        assertNull(TalkEnvelope.fromPcm(ShortArray(2800), 2800))
        assertNull(TalkEnvelope.fromPcm(ShortArray(5) { 5000 }, 5))
    }

    @Test fun fallbackIsSteadyPerNoteAndInRange() {
        val a = TalkEnvelope.fallback("note-a")
        assertEquals(a, TalkEnvelope.fallback("note-a"))
        assertFalse(a == TalkEnvelope.fallback("note-b"))
        assertEquals(TalkEnvelope.BARS, a.size)
        assertTrue(a.all { it in .1f..1f })
    }

    @Test fun storedBytesRoundTrip() {
        val env = TalkEnvelope.fallback("x")
        val back = TalkEnvelope.decode(TalkEnvelope.encode(env))
        assertNotNull(back)
        env.zip(back!!).forEach { (x, y) -> assertEquals(x, y, 1f / 255f) }
        assertNull(TalkEnvelope.decode(ByteArray(3)))
    }

    @Test fun peekStaysAwayWhileAQueuePlays() {
        assertFalse(InboxPeek.visible(TalkUi(hasNotes = true, progress = .3f)))
    }
}

class TalkGainTest {
    @Test fun quietNotesGetBoostedLoudOnesDoNot() {
        assertEquals(TalkEnvelope.MAX_GAIN_DB, TalkEnvelope.gainFor(500), 0f)
        assertEquals(0f, TalkEnvelope.gainFor(32000), 0f)
        assertEquals(0f, TalkEnvelope.gainFor(0), 0f)
        assertTrue(TalkEnvelope.gainFor(12000) in 4f..7f)
    }

    @Test fun playbackGainNeverPushesAPeakPastMinusFourDbfs() {
        for (peak in 1..32768 step 7) {
            val after = peak * 10.0.pow(TalkEnvelope.gainFor(peak) / 20.0) / 32768.0
            assertTrue("peak $peak ends at $after", after <= .6001 || TalkEnvelope.gainFor(peak) == 0f)
        }
    }

    @Test fun gainSurvivesStorage() {
        val raw = TalkEnvelope.encode(TalkEnvelope.fallback("x"), 5.3f)
        assertEquals(5.3f, TalkEnvelope.decodeGain(raw), .06f)
        assertEquals(TalkEnvelope.BARS, TalkEnvelope.decode(raw)!!.size)
        assertEquals(0f, TalkEnvelope.decodeGain(ByteArray(TalkEnvelope.BARS)), 0f)
    }

    @Test fun resampleKeepsShapeAtAnyWidth() {
        val env = listOf(0f, 1f)
        val wide = TalkEnvelope.resample(env, 10)
        assertEquals(10, wide.size)
        assertTrue(wide.first() < wide.last())
        assertTrue(wide.zipWithNext().all { (a, b) -> b >= a })
        assertTrue(TalkEnvelope.resample(emptyList(), 5).isEmpty())
    }
}
