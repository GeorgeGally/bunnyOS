package com.bunnyos.voice

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.sin

class SpeechEnvelopeTest {
    @Test fun silenceAndInactiveAreClosed() {
        val e = SpeechEnvelope.fromPcm(ShortArray(1600), 16000)
        assertEquals(MouthPose.CLOSED, e.at(100, true))
        assertEquals(MouthPose.CLOSED, e.at(-1, true))
        assertEquals(MouthPose.CLOSED, e.at(1600, true))
        assertEquals(MouthPose.CLOSED, e.at(100, false))
    }
    @Test fun followsPlayedSamplesAndClosesAtPause() {
        val pcm = ShortArray(4800) { i ->
            if (i in 320..3199) (sin(i * .09) * 18000).toInt().toShort() else 0
        }
        val e = SpeechEnvelope.fromPcm(pcm, 16000)
        assertEquals(MouthPose.CLOSED, e.at(0, true))
        assertTrue(e.at(2500, true).openness > .5f)
        assertEquals(MouthPose.CLOSED, e.at(3520, true))
        assertEquals(MouthPose.CLOSED, e.at(2500, false))
        assertEquals(MouthPose.CLOSED, e.at(4800, true))
    }
    @Test(expected = IllegalArgumentException::class)
    fun rejectsOversizedAudio() { SpeechEnvelope.fromPcm(ShortArray(320001), 16000) }
}
