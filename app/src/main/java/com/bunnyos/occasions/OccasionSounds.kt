package com.bunnyos.occasions

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/**
 * The little tunes of the special days, made here from soft bell tones: a few bars of an old song everyone may sing.
 * Nothing is kept ready; a tune is built when it is wanted, played once at the watch's media volume, and let go.
 */
internal object OccasionSounds {
    private var playing: AudioTrack? = null

    /** The day's tune, once. */
    fun play(occasion: Occasion) = start(Tunes.of(occasion))

    /** The two bright notes of a found egg. */
    fun found() = start(Tunes.found())

    @Synchronized
    private fun start(pcm: ShortArray) {
        runCatching { playing?.release() }
        playing = runCatching {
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
                .build().also { it.write(pcm, 0, pcm.size); it.play() }
        }.getOrNull()
    }

    @Synchronized
    fun stop() {
        runCatching { playing?.release() }
        playing = null
    }

    internal object Tunes {
        const val RATE = 22050
        private const val TAU = 2f * PI.toFloat()

        /** Semitones from A4 to hertz. */
        private fun hz(semitone: Int) = 440f * 2f.pow(semitone / 12f)

        // note names as semitones from A4
        private const val G3 = -14; private const val C4 = -9; private const val D4 = -7; private const val E4 = -5
        private const val F4 = -4; private const val G4 = -2; private const val A4 = 0; private const val B4 = 2
        private const val C5 = 3; private const val D5 = 5; private const val E5 = 7; private const val F5 = 8; private const val G5 = 10
        private const val C6 = 15

        /** [notes] as (semitone, beats); [beatMs] long each. The whole tune rings an octave up, like a music box. */
        private fun tune(beatMs: Int, notes: List<Pair<Int, Float>>, lift: Int = 12): ShortArray {
            val total = notes.sumOf { it.second.toDouble() }.toFloat()
            val out = FloatArray(RATE * ((total * beatMs).toInt() + 700) / 1000)
            var at = 0f
            for ((note, beats) in notes) {
                bell(out, (at * beatMs).toInt(), hz(note + lift), 1f)
                at += beats
            }
            return pcm(out, .5f)
        }

        fun of(occasion: Occasion): ShortArray = when (occasion) {
            // Jingle Bells (1857)
            Occasion.CHRISTMAS, Occasion.FESTIVE -> tune(190, listOf(
                E4 to 1f, E4 to 1f, E4 to 2f, E4 to 1f, E4 to 1f, E4 to 2f, E4 to 1f, G4 to 1f, C4 to 1.5f, D4 to .5f, E4 to 3f,
            ))
            // Happy Birthday to You (melody 1893)
            Occasion.BIRTHDAY -> tune(210, listOf(
                G4 to .75f, G4 to .25f, A4 to 1f, G4 to 1f, C5 to 1f, B4 to 2f,
                G4 to .75f, G4 to .25f, A4 to 1f, G4 to 1f, D5 to 1f, C5 to 2f,
            ), lift = 0)
            // Auld Lang Syne (traditional)
            Occasion.NEW_YEAR -> tune(230, listOf(
                C4 to 1f, F4 to 1.5f, F4 to .5f, F4 to 1f, A4 to 1f, G4 to 1.5f, F4 to .5f, G4 to 1f, A4 to 1f, F4 to 1.5f, F4 to .5f, A4 to 1f, C5 to 1f, D5 to 3f,
            ))
            // a skipping spring arpeggio
            Occasion.EASTER -> tune(150, listOf(C4 to 1f, E4 to 1f, G4 to 1f, C5 to 1f, E5 to 1f, G5 to 2f, E5 to 1f, G5 to 3f))
            // a creeping minor step, never frightening
            Occasion.HALLOWEEN -> tune(240, listOf(A4 to 1f, E4 to 1f, A4 to 1f, E4 to 1f, C5 to 1f, B4 to 1f, G4 - 1 to 2f, A4 to 3f), lift = 0)
            Occasion.VALENTINES -> tune(220, listOf(E4 to 1f, G4 to 1f, C5 to 2f, B4 to 1f, G4 to 1f, C5 to 3f))
        }

        fun found(): ShortArray = tune(110, listOf(G4 to 1f, C5 to 1f, E5 to 1f, G5 to 2f))

        private fun bell(out: FloatArray, atMs: Int, tone: Float, gain: Float) {
            val from = RATE * atMs / 1000
            for (i in from until out.size) {
                val t = (i - from) / RATE.toFloat()
                if (t > 1.2f) break
                val ring = sin(TAU * tone * t) + .3f * sin(TAU * tone * 2f * t) * exp(-t * 14f)
                out[i] += gain * ring * (t / .004f).coerceAtMost(1f) * exp(-t * 6.5f)
            }
        }

        private fun pcm(out: FloatArray, level: Float): ShortArray {
            val tail = RATE * 30 / 1000
            for (i in 0 until tail) out[out.size - 1 - i] *= i / tail.toFloat()
            val peak = out.maxOf { abs(it) }.coerceAtLeast(1e-6f)
            return ShortArray(out.size) { (out[it] / peak * level * Short.MAX_VALUE).toInt().toShort() }
        }
    }
}
