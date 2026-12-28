package com.bunnyos.voice

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin

class PitchLiftTest {
    private val rate = 24_000
    private val lift = 1.12

    private fun tone(hz: Double, n: Int = rate) = ShortArray(n) { (12_000 * sin(2 * PI * hz * it / rate)).toInt().toShort() }
    private fun lifted(pcm: ShortArray, chunk: Int = pcm.size): ShortArray {
        val p = PitchLift(lift)
        var out = ShortArray(0)
        for (a in pcm.indices step chunk) out += p.process(pcm.copyOfRange(a, minOf(a + chunk, pcm.size)))
        return out + p.flush()
    }

    /** How far everything but a [hz] tone lies under it, in dB, away from the ends. */
    private fun dirt(pcm: ShortArray, hz: Double): Double {
        val x = pcm.copyOfRange(1_000, pcm.size - 1_000)
        var s = 0.0; var c = 0.0
        for (i in x.indices) { s += x[i] * sin(2 * PI * hz * i / rate); c += x[i] * cos(2 * PI * hz * i / rate) }
        s *= 2.0 / x.size; c *= 2.0 / x.size
        var rest = 0.0
        for (i in x.indices) { val e = x[i] - s * sin(2 * PI * hz * i / rate) - c * cos(2 * PI * hz * i / rate); rest += e * e }
        return 10 * log10(rest / x.size / ((s * s + c * c) / 2))
    }

    @Test fun aToneComesOutHigherAndClean() {
        for (hz in listOf(200.0, 1_000.0, 3_000.0, 7_000.0)) {
            val d = dirt(lifted(tone(hz)), hz * lift)
            assertTrue("$hz Hz: $d dB", d < -55)
        }
    }

    @Test fun whatIsTooHighToKeepIsTakenOutNotFoldedBack() {
        val out = lifted(tone(11_700.0))
        assertTrue(out.drop(1_000).dropLast(1_000).maxOf { abs(it.toInt()) } < 1_200)
    }

    @Test fun itIsShorterByTheLiftAndPiecesDoNotMatter() {
        val pcm = tone(440.0, 10_007)
        val whole = lifted(pcm)
        assertEquals((10_007 / lift).toInt(), whole.size)
        for (chunk in listOf(1, 7, 480, 2_048)) assertArrayEquals("chunk $chunk", whole, lifted(pcm, chunk))
        assertEquals(0, lifted(ShortArray(0), 1).size)
    }
}
