package com.bunnyos.voice

import java.nio.ByteOrder
import java.nio.ByteBuffer
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class WavPcmTest {
    @Test fun whatIsWrittenReadsBack() {
        val pcm = shortArrayOf(0, 1, -1, Short.MAX_VALUE, Short.MIN_VALUE)
        val back = WavPcm.parse(WavPcm.encode(pcm, 44_100))!!
        assertEquals(44_100, back.rate)
        assertArrayEquals(pcm, back.samples)
    }

    @Test fun wavIsParsed() {
        val pcm = shortArrayOf(1, -2, 300, -400)
        val out = ByteArrayOutputStream()
        fun le(n: Int, bytes: Int) = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(n).array().copyOf(bytes)
        out.write("RIFF".toByteArray()); out.write(le(36 + pcm.size * 2, 4)); out.write("WAVEfmt ".toByteArray())
        out.write(le(16, 4)); out.write(le(1, 2)); out.write(le(1, 2)); out.write(le(22050, 4)); out.write(le(44100, 4))
        out.write(le(2, 2)); out.write(le(16, 2)); out.write("data".toByteArray()); out.write(le(pcm.size * 2, 4))
        for (s in pcm) out.write(le(s.toInt(), 2))
        val wav = WavPcm.parse(out.toByteArray())!!
        assertEquals(22050, wav.rate)
        assertArrayEquals(pcm, wav.samples)
        assertEquals(null, WavPcm.parse(ByteArray(10)))
    }
}
