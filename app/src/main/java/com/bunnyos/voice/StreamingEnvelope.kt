package com.bunnyos.voice

import com.bunnyos.friends.face.SpeechLevel
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * The mouth for audio that is still arriving. Same idea as [SpeechEnvelope] (20 ms windows, loudness opens
 * the mouth, a rough sound is wider), but windows are added as samples come in and loudness is judged
 * against the loudest window heard so far. [append] runs on the network thread, [at] on the main thread.
 */
internal class StreamingEnvelope(private val rate: Int) : SpeechLevel {
    private val window = rate / 50
    private val poses = ArrayList<MouthPose>()
    private var pending = ShortArray(window)
    private var filled = 0
    private var peak = 0.05f
    private var open = 0f
    private var samples = 0L

    @Synchronized fun append(pcm: ShortArray, count: Int = pcm.size) {
        for (i in 0 until count) {
            pending[filled++] = pcm[i]
            if (filled == window) { close(window); filled = 0 }
        }
        samples += count
    }

    /** The audio has ended: the last part-window counts too. */
    @Synchronized fun finish() { if (filled > 0) { close(filled); filled = 0 } }

    @Synchronized private fun close(n: Int) {
        var power = 0.0
        var delta = 0.0
        for (j in 0 until n) {
            val v = pending[j].toDouble() / 32768.0
            power += v * v
            if (j > 0) delta += abs(pending[j].toInt() - pending[j - 1].toInt()) / 32768.0
        }
        val rms = sqrt(power / n).toFloat()
        val rough = (delta / n).toFloat()
        peak = maxOf(peak * 0.9995f, rms, 0.05f)
        val floor = maxOf(.008f, peak * .055f)
        val span = maxOf(.035f, peak - floor)
        val target = ((rms - floor) / span).coerceIn(0f, 1f)
        open = if (rms < floor) 0f else {
            val alpha = (1.0 - exp(-20.0 / if (target > open) 40.0 else 100.0)).toFloat()
            open + (target - open) * alpha
        }
        val round = if (open == 0f) 0f else (1f - rough / maxOf(.001f, rms) * 1.8f).coerceIn(0f, 1f)
        poses.add(MouthPose(open.coerceIn(0f, 1f), round))
    }

    @Synchronized override fun at(playedSample: Long, speaking: Boolean): MouthPose {
        if (!speaking || playedSample < 0) return MouthPose.CLOSED
        return poses.getOrNull((playedSample / window).toInt()) ?: MouthPose.CLOSED
    }

    @Synchronized fun windows() = poses.size
}
