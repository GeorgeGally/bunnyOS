package com.bunnyos.ootd

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/** A camera's click-click, made here from noise and two short tones. It plays at the watch's media volume. */
class Shutter {
    private val track: AudioTrack? = runCatching {
        val pcm = samples()
        AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
            )
            .setAudioFormat(
                AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(pcm.size * 2)
            .build().also { it.write(pcm, 0, pcm.size) }
    }.getOrNull()

    fun click() {
        runCatching {
            track?.run {
                stop()
                reloadStaticData()
                play()
            }
        }
    }

    fun release() { track?.release() }

    internal companion object {
        const val RATE = 44100

        /** The shutter opens, then closes a little lower and softer. */
        fun samples(): ShortArray {
            val out = FloatArray(RATE * 240 / 1000)
            val noise = Random(7)
            fun snap(atMs: Int, tone: Float, gain: Float) {
                val from = RATE * atMs / 1000
                var last = 0f
                for (i in from until out.size) {
                    val t = (i - from) / RATE.toFloat()
                    val n = noise.nextFloat() * 2f - 1f
                    val hiss = (n - last) * .5f * exp(-t * 150f)
                    last = n
                    val body = sin(2 * PI.toFloat() * tone * t) * exp(-t * 110f)
                    val thud = sin(2 * PI.toFloat() * tone * .22f * t) * exp(-t * 60f)
                    out[i] += gain * (.6f * hiss + .25f * body + .15f * thud)
                }
            }
            snap(0, 2100f, 1f)
            snap(95, 1600f, .8f)
            val peak = out.maxOf { kotlin.math.abs(it) }
            return ShortArray(out.size) { (out[it] / peak * .8f * Short.MAX_VALUE).toInt().toShort() }
        }
    }
}
