package com.bunnyos.voice

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Makes a voice [lift] times higher and quicker, as playing it fast does, without asking the watch to play at an odd rate:
 * the sound leaves at the rate it came in, so Android has only the simplest conversion to do. Pieces may be any size.
 */
internal class PitchLift(private val lift: Double) {
    /** One filter for each of [PHASES] places between two samples; it also takes out what would fold back into the voice. */
    private val table = Array(PHASES + 1) { p ->
        val cut = .95 / lift
        val taps = DoubleArray(TAPS) { i ->
            val x = i - (HALF - 1) - p.toDouble() / PHASES
            val sinc = if (x == 0.0) cut else sin(PI * cut * x) / (PI * x)
            sinc * (.42 + .5 * cos(PI * x / HALF) + .08 * cos(2 * PI * x / HALF))
        }
        val sum = taps.sum()
        FloatArray(TAPS) { (taps[it] / sum).toFloat() }
    }
    private var held = ShortArray(HALF - 1) // silence before the first sample
    private var at = 0.0
    private var taken = 0L
    private var given = 0L

    fun process(pcm: ShortArray): ShortArray {
        taken += pcm.size
        return run(held + pcm)
    }

    /** The end of the voice. */
    fun flush(): ShortArray {
        val left = ((taken / lift).toLong() - given).toInt().coerceAtLeast(0)
        val out = run(held + ShortArray(TAPS + HALF))
        return out.copyOf(minOf(left, out.size))
    }

    private fun run(data: ShortArray): ShortArray {
        val out = ShortArray(((data.size - TAPS - at) / lift).toInt().coerceAtLeast(0) + 2)
        var n = 0
        while (at.toInt() + TAPS <= data.size) {
            val first = at.toInt()
            val place = (at - first) * PHASES
            val p = place.toInt()
            val part = (place - p).toFloat()
            val a = table[p]
            val b = table[p + 1]
            var sum = 0f
            for (i in 0 until TAPS) sum += data[first + i] * (a[i] + (b[i] - a[i]) * part)
            out[n++] = sum.roundToInt().coerceIn(-32768, 32767).toShort()
            at += lift
        }
        val drop = minOf(at.toInt(), data.size)
        held = data.copyOfRange(drop, data.size)
        at -= drop
        given += n
        return out.copyOf(n)
    }

    private companion object {
        const val HALF = 16
        const val TAPS = HALF * 2
        const val PHASES = 128
    }
}
