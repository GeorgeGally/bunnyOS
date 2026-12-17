package com.bunnyos.voice

import kotlin.math.sqrt
import kotlin.math.abs
import kotlin.math.exp

/** Bounded, precomputed PCM pose timeline. Consumers index by *played* sample, never wall time. */
internal data class MouthPose(val openness: Float, val roundness: Float) {
    companion object { val CLOSED = MouthPose(0f, 0f) }
}

internal class SpeechEnvelope private constructor(
    private val window: Int, private val length: Int, private val poses: List<MouthPose>
) {
    fun at(playedSample: Long, speaking: Boolean): MouthPose {
        if (!speaking || playedSample < 0 || playedSample >= length) return MouthPose.CLOSED
        return poses[(playedSample / window).toInt()]
    }

    companion object {
        fun fromPcm(pcm: ShortArray, rate: Int): SpeechEnvelope {
            require(rate in 8000..48000)
            require(pcm.size <= rate * 20)
            val window = rate / 50
            if (pcm.isEmpty()) return SpeechEnvelope(window, 0, emptyList())
            val count = (pcm.size + window - 1) / window
            val rms = FloatArray(count)
            val roughness = FloatArray(count)
            for (i in 0 until count) {
                val start = i * window
                val end = minOf(pcm.size, start + window)
                var power = 0.0
                var delta = 0.0
                for (j in start until end) {
                    val sample = pcm[j].toDouble() / 32768.0
                    power += sample * sample
                    if (j > start) delta += abs(pcm[j].toInt() - pcm[j - 1].toInt()) / 32768.0
                }
                rms[i] = sqrt(power / (end - start)).toFloat()
                roughness[i] = (delta / (end - start)).toFloat()
            }
            val peak = rms.maxOrNull() ?: 0f
            val floor = maxOf(.008f, peak * .055f)
            val span = maxOf(.035f, peak - floor)
            var open = 0f
            val poses = rms.indices.map { i ->
                val target = ((rms[i] - floor) / span).coerceIn(0f, 1f)
                // Fully silent windows close immediately; attack/release smooth voiced motion.
                open = if (rms[i] < floor) 0f else {
                    val alpha = (1.0 - exp(-20.0 / if (target > open) 40.0 else 100.0)).toFloat()
                    open + (target - open) * alpha
                }
                val round = if (open == 0f) 0f else
                    (1f - roughness[i] / maxOf(.001f, rms[i]) * 1.8f).coerceIn(0f, 1f)
                MouthPose(open.coerceIn(0f, 1f), round)
            }
            return SpeechEnvelope(window, pcm.size, poses)
        }
    }
}
