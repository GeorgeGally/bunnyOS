package com.bunnyos.talk

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.nio.ByteOrder
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** A coarse loudness envelope of a voice note: [BARS] values in 0..1, drawn as bars of dots. */
internal object TalkEnvelope {
    const val BARS = 28
    private const val FLOOR = .12f

    /** RMS of [bars] equal slices of the first [length] samples, scaled so the loudest slice is 1. */
    fun fromPcm(pcm: ShortArray, length: Int, bars: Int = BARS): List<Float>? {
        if (length < bars) return null
        val rms = FloatArray(bars) { i ->
            val a = (i.toLong() * length / bars).toInt(); val b = ((i + 1L) * length / bars).toInt()
            var sum = 0.0
            for (k in a until b) sum += pcm[k].toDouble() * pcm[k]
            sqrt(sum / (b - a).coerceAtLeast(1)).toFloat()
        }
        val peak = rms.max()
        if (peak <= 1f) return null
        return rms.map { (it / peak).pow(.6f).coerceIn(FLOOR, 1f) }
    }

    /** A gentle stand-in wave, the same for the same note, until the real one is computed. */
    fun fallback(id: String, bars: Int = BARS): List<Float> {
        val h = (id.hashCode() and 0xFFFF) / 65535f * 6f
        return List(bars) { (.38f + .2f * sin(it * .5f + h) + .12f * sin(it * 1.3f + h * 2f)).coerceIn(FLOOR, .9f) }
    }

    /** [env] stretched or squeezed to [n] values with straight lines between them, so a solid waveform stays smooth at any width. */
    fun resample(env: List<Float>, n: Int): List<Float> {
        if (env.isEmpty() || n <= 0) return emptyList()
        if (env.size == 1) return List(n) { env[0] }
        return List(n) { i ->
            val x = (i + .5f) / n * env.size - .5f
            val a = x.toInt().coerceIn(0, env.size - 1); val b = (a + 1).coerceAtMost(env.size - 1)
            val f = (x - a).coerceIn(0f, 1f)
            env[a] * (1 - f) + env[b] * f
        }
    }

    /** The envelope bytes, then one byte of playback gain in tenths of a dB. */
    fun encode(env: List<Float>, gainDb: Float = 0f): ByteArray =
        ByteArray(env.size + 1) { if (it < env.size) (env[it].coerceIn(0f, 1f) * 255f).toInt().toByte() else (gainDb.coerceIn(0f, MAX_GAIN_DB) * 10f).toInt().toByte() }
    fun decode(raw: ByteArray): List<Float>? = if (raw.size == BARS || raw.size == BARS + 1) raw.take(BARS).map { (it.toInt() and 0xFF) / 255f } else null
    fun decodeGain(raw: ByteArray): Float = if (raw.size == BARS + 1) (raw[BARS].toInt() and 0xFF) / 10f else 0f

    const val MAX_GAIN_DB = 6f
    private const val TARGET_PEAK = .6f

    /** How much louder to play a note whose loudest sample is [peak] (of 32768) so it peaks near 60 % (-4.4 dBFS, so nothing after the gain can clip); never cuts, never over [MAX_GAIN_DB]. */
    fun gainFor(peak: Int): Float {
        if (peak <= 0) return 0f
        val db = 20f * kotlin.math.log10(TARGET_PEAK * 32768f / peak)
        return db.coerceIn(0f, MAX_GAIN_DB)
    }

    /** Decodes the voice note and measures it. Slow-ish (tens of ms), so call it off the main thread. */
    fun compute(context: Context, bytes: ByteArray): Pair<List<Float>, Float>? {
        val file = File.createTempFile("bunnytalk-env-", ".m4a", context.cacheDir)
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        return try {
            file.writeBytes(bytes)
            extractor.setDataSource(file.absolutePath)
            val track = (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: return null
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val c = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!).also { codec = it }
            c.configure(format, null, null, 0); c.start()
            var pcm = ShortArray(1 shl 16); var n = 0
            val info = MediaCodec.BufferInfo()
            var inDone = false; var outDone = false; var spins = 0
            while (!outDone && spins < 20000) {
                spins++
                if (!inDone) {
                    val i = c.dequeueInputBuffer(5000)
                    if (i >= 0) {
                        val size = extractor.readSampleData(c.getInputBuffer(i)!!, 0)
                        if (size < 0) { c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true }
                        else { c.queueInputBuffer(i, 0, size, extractor.sampleTime, 0); extractor.advance() }
                    }
                }
                val o = c.dequeueOutputBuffer(info, 5000)
                if (o >= 0) {
                    val out = c.getOutputBuffer(o)!!
                    out.position(info.offset); out.limit(info.offset + info.size)
                    val shorts = out.order(ByteOrder.nativeOrder()).asShortBuffer()
                    val count = shorts.remaining()
                    if (n + count > pcm.size) pcm = pcm.copyOf(maxOf(pcm.size * 2, n + count))
                    shorts.get(pcm, n, count); n += count
                    c.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
                }
            }
            val env = fromPcm(pcm, n)
            var peak = 0; for (k in 0 until n) { val v = kotlin.math.abs(pcm[k].toInt()); if (v > peak) peak = v }
            if (env == null) null else env to gainFor(peak)
        } catch (_: Throwable) { null }
        finally { runCatching { codec?.stop() }; runCatching { codec?.release() }; runCatching { extractor.release() }; file.delete() }
    }
}
