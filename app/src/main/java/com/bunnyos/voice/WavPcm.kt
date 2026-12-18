package com.bunnyos.voice

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Mono 16-bit PCM read from a RIFF/WAVE file, as TextToSpeech.synthesizeToFile writes it. */
internal class WavPcm(val rate: Int, val samples: ShortArray) {
    companion object {
        /** A mono 16-bit WAVE file of [samples]. */
        fun encode(samples: ShortArray, rate: Int): ByteArray {
            val bytes = samples.size * 2
            val buf = ByteBuffer.allocate(44 + bytes).order(ByteOrder.LITTLE_ENDIAN)
            buf.put("RIFF".toByteArray()).putInt(36 + bytes).put("WAVEfmt ".toByteArray()).putInt(16)
                .putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
                .put("data".toByteArray()).putInt(bytes)
            buf.asShortBuffer().put(samples)
            return buf.array()
        }

        /** Null when [bytes] is not 16-bit PCM WAVE. Stereo is mixed down to its first channel. */
        fun parse(bytes: ByteArray): WavPcm? {
            if (bytes.size < 44 || String(bytes, 0, 4) != "RIFF" || String(bytes, 8, 4) != "WAVE") return null
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            var at = 12
            var rate = 0
            var channels = 1
            var bits = 0
            while (at + 8 <= bytes.size) {
                val id = String(bytes, at, 4)
                val size = buf.getInt(at + 4)
                val body = at + 8
                when (id) {
                    "fmt " -> {
                        channels = buf.getShort(body + 2).toInt()
                        rate = buf.getInt(body + 4)
                        bits = buf.getShort(body + 14).toInt()
                    }
                    "data" -> {
                        if (bits != 16 || rate <= 0 || channels < 1) return null
                        // streamed files may carry 0 or -1 as the size: take what is there
                        val length = if (size <= 0 || body + size > bytes.size) bytes.size - body else size
                        val frames = length / (2 * channels)
                        val out = ShortArray(frames) { buf.getShort(body + it * 2 * channels) }
                        return WavPcm(rate, out)
                    }
                }
                if (size < 0) return null
                at = body + size + (size and 1)
            }
            return null
        }
    }
}
