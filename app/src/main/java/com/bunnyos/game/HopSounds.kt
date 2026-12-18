package com.bunnyos.game

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/** Puddle Hop's sounds, made here from soft tones and a little noise. They play at the watch's media volume. */
internal class HopSounds {
    private val hop = staticTrack(Tunes.hop())
    private val heart = staticTrack(Tunes.heart())
    private val cheer = staticTrack(Tunes.cheer())
    private val splash = staticTrack(Tunes.splash())
    private val squelch = staticTrack(Tunes.squelch())
    private val boop = staticTrack(Tunes.boop())
    private val boing = staticTrack(Tunes.boing())
    private val ribbit = staticTrack(Tunes.ribbit())
    private val rustle = staticTrack(Tunes.rustle())

    fun hop() = replay(hop)
    fun heart() = replay(heart)
    fun cheer() = replay(cheer)

    /** The sound of running into a [kind]. */
    fun bump(kind: HopKind) = replay(
        when (kind) {
            HopKind.MUD -> squelch
            HopKind.HEDGEHOG -> boop
            HopKind.BALL -> boing
            HopKind.FROG -> ribbit
            HopKind.BRANCH -> rustle
            else -> splash
        },
    )

    fun release() {
        for (t in listOf(hop, heart, cheer, splash, squelch, boop, boing, ribbit, rustle)) t?.release()
    }

    companion object {
        fun replay(track: AudioTrack?) {
            runCatching {
                track?.run {
                    stop()
                    reloadStaticData()
                    play()
                }
            }
        }

        fun staticTrack(pcm: ShortArray): AudioTrack? = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(Tunes.RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.size * 2)
                .build().also { it.write(pcm, 0, pcm.size) }
        }.getOrNull()
    }

    internal object Tunes {
        const val RATE = 22050
        private const val TAU = 2f * PI.toFloat()

        /** A springy little "boing": one soft tone sliding up. */
        fun hop(): ShortArray {
            val out = FloatArray(RATE * 170 / 1000)
            var phase = 0f
            for (i in out.indices) {
                val t = i / RATE.toFloat()
                val u = t / 0.17f
                phase += TAU * (330f + 420f * u * u) / RATE
                out[i] = (sin(phase) + 0.25f * sin(2f * phase)) * swell(t, 0.008f) * exp(-t * 9f)
            }
            return pcm(out, 0.42f)
        }

        /** Two bright bell notes, the second a fourth higher. */
        fun heart(): ShortArray {
            val out = FloatArray(RATE * 380 / 1000)
            bell(out, 0, 1318.5f, 1f)
            bell(out, 80, 1760f, 0.9f)
            return pcm(out, 0.5f)
        }

        /** A gentle cheer: a major chord climbing to the octave with a sparkle on top. */
        fun cheer(): ShortArray {
            val out = FloatArray(RATE * 900 / 1000)
            bell(out, 0, 1046.5f, 0.9f)
            bell(out, 100, 1318.5f, 0.9f)
            bell(out, 200, 1568f, 0.9f)
            bell(out, 300, 2093f, 1f)
            bell(out, 420, 2637f, 0.45f)
            bell(out, 480, 3136f, 0.35f)
            return pcm(out, 0.55f)
        }

        /** A soft "sploosh": a breath of water and a round falling plop, never a bang. */
        fun splash(): ShortArray {
            val out = FloatArray(RATE * 520 / 1000)
            val noise = Random(11)
            var low = 0f
            var phase = 0f
            for (i in out.indices) {
                val t = i / RATE.toFloat()
                // noise smoothed twice over so it hisses like water instead of crackling
                low += (noise.nextFloat() * 2f - 1f - low) * 0.22f
                val water = low * swell(t, 0.03f) * exp(-t * 7f)
                phase += TAU * (420f * exp(-t * 6f) + 150f) / RATE
                val plop = sin(phase) * swell(t, 0.01f) * exp(-t * 11f)
                out[i] = 0.7f * water + 0.6f * plop
            }
            return pcm(out, 0.5f)
        }

        /** A slow, thick "squelch": a low tone wobbling under muffled noise. */
        fun squelch(): ShortArray {
            val noise = Random(12)
            var low = 0f
            return tone(440, 0.46f, 10f, 0.02f, { 150f + 110f * exp(-it * 9f) + 45f * sin(TAU * 11f * it) }) { wave, _ ->
                low += (noise.nextFloat() * 2f - 1f - low) * 0.08f
                wave + 1.2f * low
            }
        }

        /** A small round "boop" that dips and comes back up. */
        fun boop() = tone(260, 0.46f, 11f, 0.01f, { 560f - 260f * sin(PI.toFloat() * (it / 0.2f).coerceAtMost(1f)) }) { wave, _ -> wave }

        /** A rubber ball's "boing", its spring slowing as it fades. */
        fun boing() = tone(520, 0.44f, 7f, 0.008f, { 300f + 90f * exp(-it * 5f) * sin(TAU * 13f * it) }) { wave, _ -> wave }

        /** Two short croaks, the second higher. */
        fun ribbit() = tone(380, 0.42f, 4f, 0.015f, { if (it < 0.17f) 270f else 360f }) { wave, t ->
            val croak = if (t < 0.17f) t / 0.15f else (t - 0.17f) / 0.2f
            wave * sin(PI.toFloat() * croak.coerceIn(0f, 1f)) * (0.6f + 0.4f * sin(TAU * 34f * t))
        }

        /** Leaves brushing past: three soft breaths of noise. */
        fun rustle(): ShortArray {
            val noise = Random(13)
            var low = 0f
            return tone(480, 0.4f, 3.5f, 0.03f, { 1f }) { _, t ->
                low += (noise.nextFloat() * 2f - 1f - low) * 0.4f
                low * (0.25f + 0.75f * abs(sin(TAU * 3.2f * t)))
            }
        }

        /** A fading tone [ms] long at the pitch [hertz] gives for each moment, changed by [shape]. */
        private inline fun tone(ms: Int, level: Float, fade: Float, attack: Float, hertz: (Float) -> Float, shape: (Float, Float) -> Float): ShortArray {
            val out = FloatArray(RATE * ms / 1000)
            var phase = 0f
            for (i in out.indices) {
                val t = i / RATE.toFloat()
                phase += TAU * hertz(t) / RATE
                out[i] = shape(sin(phase) + 0.2f * sin(2f * phase), t) * swell(t, attack) * exp(-t * fade)
            }
            return pcm(out, level)
        }

        /** The sleeping Friend's two drowsy little hums, the second lower. Much quieter than the game's own sounds. */
        fun sleepy(): ShortArray {
            val out = FloatArray(RATE * 460 / 1000)
            for ((atMs, tone) in listOf(0 to 494f, 170 to 392f)) {
                val from = RATE * atMs / 1000
                var phase = 0f
                for (i in from until out.size) {
                    val t = (i - from) / RATE.toFloat()
                    phase += TAU * tone * (1f + .12f * exp(-t * 18f)) / RATE
                    out[i] += (sin(phase) + .2f * sin(2f * phase)) * swell(t, .025f) * exp(-t * 11f)
                }
            }
            return pcm(out, 0.14f)
        }

        private fun bell(out: FloatArray, atMs: Int, tone: Float, gain: Float) {
            val from = RATE * atMs / 1000
            for (i in from until out.size) {
                val t = (i - from) / RATE.toFloat()
                val ring = sin(TAU * tone * t) + 0.3f * sin(TAU * tone * 2f * t) * exp(-t * 14f)
                out[i] += gain * ring * swell(t, 0.004f) * exp(-t * 9f)
            }
        }

        /** A short fade in, so no note starts with a click. */
        private fun swell(t: Float, attack: Float) = (t / attack).coerceAtMost(1f)

        private fun pcm(out: FloatArray, level: Float): ShortArray {
            // fade the tail to silence so the end does not click either
            val tail = RATE * 30 / 1000
            for (i in 0 until tail) out[out.size - 1 - i] *= i / tail.toFloat()
            val peak = out.maxOf { abs(it) }.coerceAtLeast(1e-6f)
            return ShortArray(out.size) { (out[it] / peak * level * Short.MAX_VALUE).toInt().toShort() }
        }
    }
}
