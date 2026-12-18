package com.bunnyos.game

import android.graphics.LinearGradient
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.math.floor

/** The meadow's colours at one moment, blended between day, sunset and night as [HopGame.sky] moves. */
internal class HopSky(private val horizon: Float) {
    private val now = IntArray(DAY.size)
    private var at = -1f

    val hillFar get() = now[3]
    val hillNear get() = now[4]
    val grassDark get() = now[6]
    val tuft get() = now[7]
    val sun get() = now[8]
    val sunInk get() = now[9]
    val cloud get() = now[11]
    val rim get() = now[12]

    /** How much of the night has come, for its stars. */
    var night = 0f
        private set

    lateinit var sky: LinearGradient
        private set
    lateinit var grass: LinearGradient
        private set
    lateinit var glow: RadialGradient
        private set

    fun turnTo(sky: Float) {
        if (sky == at) return
        at = sky
        val stage = floor(sky).toInt()
        val part = sky - stage
        val from = STAGES[stage % STAGES.size]
        val to = STAGES[(stage + 1) % STAGES.size]
        for (i in now.indices) now[i] = mix(from[i], to[i], part)
        night = (if (from === NIGHT) 1f - part else 0f) + (if (to === NIGHT) part else 0f)
        this.sky = LinearGradient(0f, 0f, 0f, horizon, intArrayOf(now[0], now[1], now[2]), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
        grass = LinearGradient(0f, horizon, 0f, 400f, now[5], now[6], Shader.TileMode.CLAMP)
        val halo = now[10] and 0xFFFFFF
        glow = RadialGradient(0f, 0f, 58f, intArrayOf(halo or (0x99 shl 24), halo or (0x33 shl 24), halo), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
    }

    private fun mix(a: Int, b: Int, part: Float): Int {
        var out = 0
        for (shift in 0..24 step 8) {
            val from = a ushr shift and 0xFF
            val to = b ushr shift and 0xFF
            out = out or ((from + (to - from) * part).toInt() shl shift)
        }
        return out
    }

    private companion object {
        /** Sky top, middle and foot; far and near hills; lit and dark grass; tufts; sun, its face, its halo; clouds; the rim round water. */
        val DAY = longArrayOf(
            0xFF9FD8F8, 0xFFCDEBFB, 0xFFFFF2E2, 0xFFC8ECC6, 0xFFAFE2AC, 0xFFA6E08E, 0xFF7DCB84, 0xFF63B872,
            0xFFFFDF7E, 0xFFC98A2B, 0xFFFFF6CC, 0xF2FFFFFF, 0xFF6FBF80,
        ).colours()
        val SUNSET = longArrayOf(
            0xFFB9A7EA, 0xFFFFB9C6, 0xFFFFDDA8, 0xFFE9C3C4, 0xFFC9C79A, 0xFFC3D488, 0xFF93BC7C, 0xFF7CA56C,
            0xFFFFB173, 0xFFB7603A, 0xFFFFE0A8, 0xE6FFE9E4, 0xFF82AA70,
        ).colours()
        val NIGHT = longArrayOf(
            0xFF3B3F7E, 0xFF5E62A8, 0xFF9C8FCB, 0xFF6C7FB0, 0xFF5B84A0, 0xFF6BA79A, 0xFF4A8487, 0xFF3D7377,
            0xFFFFF3CF, 0xFF8E84B8, 0xFFE7E3FF, 0x80C9C8F0, 0xFF437B7F,
        ).colours()
        val STAGES = arrayOf(DAY, SUNSET, NIGHT)

        fun LongArray.colours() = IntArray(size) { this[it].toInt() }
    }
}
