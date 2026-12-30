package com.bunnyos.voice

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class PcmEdgesTest {
    private val rate = 24_000

    /** [ms] of 16-bit little-endian PCM: a 440 Hz tone at [level] of full scale, or silence at 0. */
    private fun pcm(ms: Int, level: Double): ByteArray {
        val n = rate * ms / 1000
        val out = ByteArray(n * 2)
        for (i in 0 until n) {
            val v = (sin(2 * PI * 440 * i / rate) * level * 32767).toInt()
            out[2 * i] = v.toByte(); out[2 * i + 1] = (v shr 8).toByte()
        }
        return out
    }

    private fun ms(bytes: ByteArray) = bytes.size / 2 * 1000 / rate

    @Test fun theSilenceAroundTheVoiceGoes() {
        val clip = pcm(500, 0.0) + pcm(300, .5) + pcm(600, 0.0)
        val kept = ms(PcmEdges.trim(clip, rate))
        // the voice, plus the little lead and tail kept so its first and last sounds are whole
        assertEquals((300 + PcmEdges.LEAD_MS + PcmEdges.TAIL_MS).toDouble(), kept.toDouble(), 2.0)
    }

    @Test fun aLowHissIsSilenceTooButAQuietVoiceIsNot() {
        val hiss = pcm(400, .01)
        val kept = ms(PcmEdges.trim(hiss + pcm(400, .1) + hiss, rate))
        assertEquals((400 + PcmEdges.LEAD_MS + PcmEdges.TAIL_MS).toDouble(), kept.toDouble(), 2.0)
    }

    @Test fun aClipWithNothingToTakeOffOrNoVoiceAtAllIsLeftAlone() {
        val voice = pcm(300, .5)
        assertArrayEquals(voice, PcmEdges.trim(voice, rate))
        val quiet = pcm(300, 0.0)
        assertArrayEquals(quiet, PcmEdges.trim(quiet, rate))
    }
}
