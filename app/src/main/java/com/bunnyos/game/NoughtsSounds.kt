package com.bunnyos.game

import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/** Noughts and Crosses' sounds, made here from soft tones; they play at the watch's media volume, like Puddle Hop's. */
internal class NoughtsSounds {
    private val her = HopSounds.staticTrack(Tones.pop(660f, 990f))
    private val friend = HopSounds.staticTrack(Tones.pop(520f, 390f))
    private val party = HopSounds.staticTrack(Tones.party())
    private val friendWins = HopSounds.staticTrack(Tones.giggle())
    private val draw = HopSounds.staticTrack(Tones.shrug())

    fun her() = HopSounds.replay(her)
    fun friend() = HopSounds.replay(friend)
    fun party() = HopSounds.replay(party)
    fun friendWins() = HopSounds.replay(friendWins)
    fun draw() = HopSounds.replay(draw)

    fun release() {
        for (t in listOf<AudioTrack?>(her, friend, party, friendWins, draw)) t?.release()
    }

    internal object Tones {
        private const val RATE = HopSounds.Tunes.RATE
        private const val TAU = 2f * PI.toFloat()

        /** A round "pop" gliding from [from] to [to] hertz: up for her cross, down for the Friend's nought. */
        fun pop(from: Float, to: Float): ShortArray {
            val out = FloatArray(RATE * 140 / 1000)
            var phase = 0f
            for (i in out.indices) {
                val t = i / RATE.toFloat()
                phase += TAU * (from + (to - from) * (t / .14f)) / RATE
                out[i] = (sin(phase) + .3f * sin(2f * phase)) * (t / .006f).coerceAtMost(1f) * exp(-t * 22f)
            }
            return pcm(out, .45f)
        }

        /** Her win: a bright fanfare climbing up a major chord, with firework crackles going off over it. */
        fun party(): ShortArray {
            val out = FloatArray(RATE * 2600 / 1000)
            val notes = listOf(0 to 784f, 120 to 988f, 240 to 1175f, 360 to 1568f, 560 to 1175f, 680 to 1568f, 800 to 2093f)
            for ((at, f) in notes) bell(out, at, f, if (at >= 800) 1.1f else .8f, 6f)
            val noise = Random(21)
            // crackles: little bursts of bright noise, each fading fast, in time with the fireworks
            for (at in listOf(900, 1320, 1740, 2160)) {
                val from = RATE * at / 1000
                for (i in from until minOf(out.size, from + RATE * 320 / 1000)) {
                    val t = (i - from) / RATE.toFloat()
                    val sparkle = if (noise.nextFloat() < .08f) noise.nextFloat() * 2f - 1f else 0f
                    out[i] += sparkle * .9f * exp(-t * 9f)
                }
            }
            return pcm(out, .6f)
        }

        /** The Friend's win: a quick happy giggle of three bouncing notes. */
        fun giggle(): ShortArray {
            val out = FloatArray(RATE * 700 / 1000)
            for ((at, f) in listOf(0 to 880f, 110 to 1046f, 220 to 880f, 330 to 1318f)) bell(out, at, f, .8f, 12f)
            return pcm(out, .45f)
        }

        /** A draw: two soft notes, a shrug. */
        fun shrug(): ShortArray {
            val out = FloatArray(RATE * 600 / 1000)
            bell(out, 0, 784f, .8f, 10f)
            bell(out, 170, 659f, .8f, 10f)
            return pcm(out, .4f)
        }

        private fun bell(out: FloatArray, atMs: Int, tone: Float, gain: Float, fade: Float) {
            val from = RATE * atMs / 1000
            for (i in from until out.size) {
                val t = (i - from) / RATE.toFloat()
                val ring = sin(TAU * tone * t) + .3f * sin(TAU * tone * 2f * t) * exp(-t * 14f)
                out[i] += gain * ring * (t / .004f).coerceAtMost(1f) * exp(-t * fade)
            }
        }

        private fun pcm(out: FloatArray, level: Float): ShortArray {
            // fade the tail to silence so the end does not click
            val tail = RATE * 30 / 1000
            for (i in 0 until tail) out[out.size - 1 - i] *= i / tail.toFloat()
            val peak = out.maxOf { abs(it) }.coerceAtLeast(1e-6f)
            return ShortArray(out.size) { (out[it] / peak * level * Short.MAX_VALUE).toInt().toShort() }
        }
    }
}
