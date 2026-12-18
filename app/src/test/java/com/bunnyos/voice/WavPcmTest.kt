package com.bunnyos.voice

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
}
