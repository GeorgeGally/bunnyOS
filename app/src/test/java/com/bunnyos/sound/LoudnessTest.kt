package com.bunnyos.sound

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class LoudnessTest {
    private val rate = 24_000
    private val ceiling = Loudness.amplitude(Loudness.CEILING_DB) * 32768

    /** Syllables: 180 ms of a buzzy tone, 70 ms of pause, loudest sample near [peakDb]. */
    private fun speech(peakDb: Double, seconds: Double = 3.0) = ShortArray((rate * seconds).toInt()) { i ->
        val t = i.toDouble() / rate
        val into = t % .25
        val shape = if (into < .18) sin(PI * into / .18) else 0.0
        val buzz = (sin(2 * PI * 210 * t) + .6 * sin(2 * PI * 420 * t) + .4 * sin(2 * PI * 1260 * t)) / 1.6
        (Loudness.amplitude(peakDb) * 32767 * shape * buzz).toInt().coerceIn(-32768, 32767).toShort()
    }

    private fun stream(pcm: ShortArray, chunk: Int, voice: SpeechNormaliser = SpeechNormaliser.streaming(rate)): ShortArray {
        var out = ShortArray(0)
        for (at in pcm.indices step chunk) out += voice.process(pcm.copyOfRange(at, minOf(at + chunk, pcm.size)))
        return out + voice.flush()
    }

    private fun peak(pcm: ShortArray) = pcm.maxOf { abs(it.toInt()) }
    private fun rms(pcm: ShortArray) = Loudness.measure(pcm, rate).rmsDb

    @Test fun silenceStaysSilent() {
        val quiet = ShortArray(rate)
        assertArrayEquals(quiet, Loudness.normalise(quiet, rate))
        assertArrayEquals(quiet, stream(quiet, 1000))
        assertEquals(Loudness.SILENT_DB, rms(quiet), 0.0)
    }

    @Test fun aNearlyEmptyRecordingIsNotBlownUp() {
        val hiss = ShortArray(rate) { if (it % 2 == 0) 30 else -30 }
        assertArrayEquals(hiss, Loudness.normalise(hiss, rate))
    }

    @Test fun quietSpeechReachesTheTarget() {
        val quiet = speech(-18.0)
        assertTrue(rms(quiet) < -22)
        assertEquals(Loudness.TARGET_DB, rms(Loudness.normalise(quiet, rate)), 1.0)
    }

    @Test fun veryQuietSpeechIsBoostedOnlyToTheLimit() {
        val faint = speech(-32.0)
        assertEquals(Loudness.MAX_GAIN_DB, rms(Loudness.normalise(faint, rate)) - rms(faint), .6)
    }

    @Test fun loudSpeechComesDownToTheSameLevel() {
        val loud = speech(0.0)
        assertTrue(rms(loud) > -10)
        assertEquals(Loudness.TARGET_DB, rms(Loudness.normalise(loud, rate)), 1.0)
    }

    @Test fun peaksNeverPassTheCeiling() {
        // quiet speech with sudden full-scale clicks: the gain alone would clip them
        val spiky = speech(-20.0)
        for (at in 5000 until spiky.size step 7001) { spiky[at] = Short.MAX_VALUE; spiky[at + 1] = Short.MIN_VALUE }
        assertTrue(peak(Loudness.normalise(spiky, rate)) <= ceiling)
        for (chunk in listOf(1, 97, 2400)) assertTrue(peak(stream(spiky, chunk)) <= ceiling)
        val clipped = ShortArray(rate) { if (it / 50 % 2 == 0) Short.MAX_VALUE else Short.MIN_VALUE }
        assertTrue(peak(SpeechNormaliser.fixed(rate, 18.0).let { it.process(clipped) + it.flush() }) <= ceiling)
    }

    @Test fun streamedSpeechSettlesAtTheTargetWhateverItsLevel() {
        for (db in listOf(-24.0, -14.0, -4.0)) {
            val out = stream(speech(db, 4.0), 1200)
            assertEquals("from $db", Loudness.TARGET_DB, rms(out.copyOfRange(rate * 2, out.size)), 1.5)
        }
    }

    @Test fun aVoiceHeardBeforeIsRightFromTheFirstWord() {
        val pcm = speech(-24.0, 1.0)
        assertEquals(Loudness.TARGET_DB, rms(stream(pcm, 1200, SpeechNormaliser.streaming(rate, rms(pcm)))), 1.0)
    }

    @Test fun chunkSizesDoNotMatterAndNoSampleIsLost() {
        val pcm = speech(-18.0, 1.0).copyOf(23_987)
        val whole = stream(pcm, pcm.size)
        assertEquals(pcm.size, whole.size)
        for (chunk in listOf(1, 239, 240, 241, 4800)) assertArrayEquals(whole, stream(pcm, chunk))
        for (n in listOf(0, 1, 240, 300)) assertEquals(n, Loudness.normalise(pcm.copyOf(n), rate).size)
    }

    @Test fun theFriendKeepsRoomAboveHerPeaks() {
        val top = Loudness.amplitude(Loudness.FRIEND.ceilingDb) * 32768
        fun said(pcm: ShortArray) = stream(pcm, 1200, SpeechNormaliser.streaming(rate, rms(pcm), Loudness.FRIEND))
        for (db in listOf(-24.0, -4.0, 0.0)) {
            val pcm = speech(db)
            assertEquals("from $db", Loudness.FRIEND.targetDb, rms(said(pcm)), 1.5)
            for (at in 5000 until pcm.size step 7001) pcm[at] = Short.MAX_VALUE
            assertTrue("from $db", peak(said(pcm)) <= top)
        }
    }
}
