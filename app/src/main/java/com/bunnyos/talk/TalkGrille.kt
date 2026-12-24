package com.bunnyos.talk

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** The speaker grille: dots on concentric rings, in unit coordinates (the grille radius is 1). */
internal object Grille {
    const val RINGS = 7
    private const val STEP = 1f / (RINGS - 1)

    /** Dots on ring k: one in the centre, then six more each ring out, like hexagonal packing. */
    fun ringCount(k: Int): Int = if (k <= 0) 1 else 6 * k

    val total: Int = (0 until RINGS).sumOf { ringCount(it) }
    val x = FloatArray(total)
    val y = FloatArray(total)
    /** 0 at the centre dot, 1 on the outer ring. */
    val ring = FloatArray(total)

    init {
        var i = 0
        for (k in 0 until RINGS) {
            val n = ringCount(k)
            for (j in 0 until n) {
                // a fixed hand-placed wobble keeps it from looking machined
                val h = hash(k * 131 + j * 17)
                val a = (j.toFloat() / n) * 2f * PI.toFloat() + k * .42f + (h - .5f) * .05f
                val r = k * STEP * (1f + (hash(k * 71 + j * 29 + 5) - .5f) * .025f)
                x[i] = cos(a) * r; y[i] = sin(a) * r; ring[i] = k * STEP
                i++
            }
        }
    }

    private fun hash(n: Int): Float {
        var v = n * 374761393 + 668265263
        v = (v xor (v ushr 13)) * 1274126177
        return ((v xor (v ushr 16)) and 0xFFFF) / 65535f
    }

    const val RIPPLE_GAIN = .85f

    /** Dot scale for a voice level in 0..1: silence leaves the dot alone, a loud voice nearly doubles it. */
    fun rippleScale(level: Float): Float = 1f + RIPPLE_GAIN * level.coerceIn(0f, 1f)

    /**
     * The level a dot at [ringFrac] (0 centre, 1 edge) shows. The newest sample drives the centre and
     * older ones the outer rings, so the voice travels outward as it is heard.
     */
    fun levelAt(levels: List<Float>, ringFrac: Float): Float {
        if (levels.isEmpty()) return 0f
        val back = (ringFrac.coerceIn(0f, 1f) * (levels.size - 1)).roundToInt()
        return levels[levels.size - 1 - back].coerceIn(0f, 1f)
    }

    /** A single outward wave: [front] runs 0..1 across the grille, dots near it swell. */
    fun pulseScale(ringFrac: Float, front: Float): Float {
        if (front <= 0f || front >= 1f) return 1f
        val d = (ringFrac - front * 1.25f) / .22f
        return 1f + .9f * exp(-d * d) * (1f - front)
    }

    /** The slow swell while a note waits: the whole grille breathes. */
    fun breathScale(t: Float): Float = 1f + .12f * (.5f + .5f * sin(t * 2.2f))

    /** A stand-in voice level for playback when the platform gives no real one; smooth, never silent. */
    fun playbackLevel(t: Float): Float {
        val v = .5f + .22f * sin(t * 9f) + .16f * sin(t * 15.7f + 1f) + .1f * sin(t * 4.1f + 2f)
        return v.coerceIn(0f, 1f)
    }

    /** Position in 0..1 of a peak-to-peak waveform sample range, as a level. */
    fun levelOfWave(peakToPeak: Int): Float = sqrt((peakToPeak / 255f).coerceIn(0f, 1f))

    fun blink(sinceSent: Float): Float = if (sinceSent < 0f || sinceSent > .9f) 1f else if (((sinceSent / .3f).toInt()) % 2 == 0) 0f else 1f

    /** How far dot [i] of the waiting bubble has risen at [t] seconds: each in turn, 0 at rest and 1 at the top. */
    fun waitingLift(t: Float, i: Int): Float {
        val p = ((t / 1.2f - i * .18f) % 1f + 1f) % 1f
        return if (p < .36f) kotlin.math.sin(p / .36f * Math.PI.toFloat()) else 0f
    }

    /** Dots stay clear of a disc of this unit radius around the centre while the microphone shows. */
    fun clearOf(i: Int, radius: Float): Boolean = x[i] * x[i] + y[i] * y[i] > radius * radius
}
