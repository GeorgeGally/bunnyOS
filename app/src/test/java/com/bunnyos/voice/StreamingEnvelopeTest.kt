package com.bunnyos.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class StreamingEnvelopeTest {
    private val rate = 24_000
    private fun tone(ms: Int, amp: Double) = ShortArray(rate * ms / 1000) { (amp * sin(2 * PI * 200 * it / rate) * 32767).toInt().toShort() }

    @Test fun windowsAppearAsAudioArrivesInSmallChunks() {
        val e = StreamingEnvelope(rate)
        val clip = tone(200, .5)
        clip.toList().chunked(777).forEach { c -> e.append(c.toShortArray()) }
        assertEquals(10, e.windows())
    }

    @Test fun loudSoundOpensTheMouthAndSilenceClosesIt() {
        val e = StreamingEnvelope(rate)
        e.append(tone(300, .5))
        e.append(ShortArray(rate * 200 / 1000))
        e.finish()
        assertTrue(e.at(rate * 250L / 1000, true).openness > .3f)
        assertEquals(0f, e.at(rate * 450L / 1000, true).openness, 0f)
        assertEquals(MouthPose.CLOSED, e.at(rate * 250L / 1000, false))
    }

    @Test fun beyondWhatHasArrivedTheMouthIsClosed() {
        val e = StreamingEnvelope(rate)
        e.append(tone(100, .5))
        assertEquals(MouthPose.CLOSED, e.at(rate * 5L, true))
        assertEquals(MouthPose.CLOSED, e.at(-1, true))
    }

    @Test fun lastPartWindowCountsOnFinish() {
        val e = StreamingEnvelope(rate)
        e.append(tone(30, .5))
        assertEquals(1, e.windows())
        e.finish()
        assertEquals(2, e.windows())
    }

    @Test fun rateComesFromTheContentType() {
        assertEquals(24_000, SpeakClient.rateOf("audio/pcm; rate=24000"))
        assertEquals(16_000, SpeakClient.rateOf("audio/pcm;rate=16000"))
        assertEquals(24_000, SpeakClient.rateOf(null))
        assertEquals(24_000, SpeakClient.rateOf("audio/pcm; rate=999999"))
    }
}
