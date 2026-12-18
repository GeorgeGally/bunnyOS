package com.bunnyos.volume

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/** The little sound for each volume step: a soft low pip for a whisper, climbing to a bright two-note cheer. */
internal object VolumeSounds {
    private val tracks = arrayOfNulls<AudioTrack>(VolumeLogic.STEPS)

    /** Plays the sample for [level] on the media stream, so it is heard at the volume just chosen. */
    fun play(level: Int) {
        val i = VolumeLogic.clamp(level) - 1
        runCatching {
            val track = tracks[i] ?: track(Tunes.level(i + 1)).also { tracks[i] = it }
            track.stop()
            track.reloadStaticData()
            track.play()
        }
    }

    private fun track(pcm: ShortArray): AudioTrack =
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

    internal object Tunes {
        const val RATE = 22050
        private const val TAU = 2f * PI.toFloat()
        /** One note of a rising scale for each step: C, E, G, then the C above, and the last adds the G over it. */
        private val notes = floatArrayOf(523.25f, 659.25f, 784f, 1046.5f, 1046.5f)
        private val gains = floatArrayOf(.3f, .45f, .6f, .8f, 1f)

        fun level(level: Int): ShortArray {
            val i = VolumeLogic.clamp(level) - 1
            val cheer = i == VolumeLogic.STEPS - 1
            val out = FloatArray(RATE * (if (cheer) 340 else 150 + 20 * i) / 1000)
            bell(out, 0, notes[i], 1f)
            if (cheer) bell(out, 90, 1568f, 1f)
            return pcm(out, gains[i])
        }

        /** A round bell note; the quiet steps ring out sooner. */
        private fun bell(out: FloatArray, atMs: Int, tone: Float, gain: Float) {
            val from = RATE * atMs / 1000
            for (n in from until out.size) {
                val t = (n - from) / RATE.toFloat()
                val ring = sin(TAU * tone * t) + .3f * sin(TAU * tone * 2f * t) * exp(-t * 14f)
                out[n] += gain * ring * (t / .005f).coerceAtMost(1f) * exp(-t * 11f)
            }
        }

        private fun pcm(out: FloatArray, level: Float): ShortArray {
            // fade the tail to silence so the end does not click
            val tail = RATE * 30 / 1000
            for (n in 0 until tail) out[out.size - 1 - n] *= n / tail.toFloat()
            val peak = out.maxOf { abs(it) }.coerceAtLeast(1e-6f)
            return ShortArray(out.size) { (out[it] / peak * level * .6f * Short.MAX_VALUE).toInt().toShort() }
        }
    }
}
