package com.bunnyos.sound

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

/** How loud speech is: the loudest sample, and the RMS of the parts where someone is talking (pauses left out), in dBFS. */
internal data class Level(val peakDb: Double, val rmsDb: Double) {
    override fun toString() = "peak=%.1f rms=%.1f dBFS".format(java.util.Locale.US, peakDb, rmsDb)
}

/** How loud a voice is made: its speech at [targetDb], and no sample ever louder than [ceilingDb]. */
internal data class Aim(val targetDb: Double, val ceilingDb: Double)

/** Every voice on the watch is brought to a set level, so a quiet voice and a loud one sound the same at one volume step. */
internal object Loudness {
    const val TARGET_DB = -14.0
    /** No sample ever leaves louder than this. */
    const val CEILING_DB = -1.0
    /** Walkie notes and the speaking clock. */
    val EVEN = Aim(TARGET_DB, CEILING_DB)
    /**
     * The Friend talks most, and at the louder aim her peaks reached full scale, which leaves a watch's tiny speaker
     * no room. This is about how loud the speech engine is by itself, with the peaks held well clear of the top.
     */
    val FRIEND = Aim(-17.0, -3.0)
    /** Never louder than this above the source, so the hiss of a nearly empty recording stays hiss. */
    const val MAX_GAIN_DB = 18.0
    const val MIN_GAIN_DB = -12.0
    const val SILENT_DB = -120.0

    fun db(amplitude: Double): Double = if (amplitude <= 1e-6) SILENT_DB else 20 * log10(amplitude)
    fun amplitude(db: Double): Double = 10.0.pow(db / 20)

    /** The gain that brings speech at [rmsDb] to the target; none for silence. */
    fun gainFor(rmsDb: Double, maxDb: Double = MAX_GAIN_DB, aim: Aim = EVEN): Double =
        if (rmsDb <= SILENT_DB) 0.0 else (aim.targetDb - rmsDb).coerceIn(MIN_GAIN_DB, maxDb)

    fun measure(pcm: ShortArray, rate: Int, count: Int = pcm.size): Level = LevelMeter(rate).apply { add(pcm, count) }.level()

    /** A whole clip at the target level: one gain from start to end, with the limiter after it. Same length as [pcm]. */
    fun normalise(pcm: ShortArray, rate: Int, maxDb: Double = MAX_GAIN_DB): ShortArray {
        val voice = SpeechNormaliser.fixed(rate, gainFor(measure(pcm, rate).rmsDb, maxDb))
        return voice.process(pcm) + voice.flush()
    }
}

/** Measures speech as it arrives, in 10 ms blocks. Blocks under -45 dBFS, or far under the rest, are pauses and do not count. */
internal class LevelMeter(rate: Int) {
    private val block = rate / 100
    private val powers = ArrayList<Double>()
    private var sum = 0.0
    private var filled = 0
    private var peak = 0

    @Synchronized fun add(pcm: ShortArray, count: Int = pcm.size) {
        for (i in 0 until count) {
            val v = pcm[i].toInt()
            peak = maxOf(peak, abs(v))
            sum += v.toDouble() * v
            if (++filled == block) close()
        }
    }

    private fun close() {
        val power = sum / filled / FULL
        if (power > PAUSE) powers += power
        sum = 0.0
        filled = 0
    }

    @Synchronized fun level(): Level {
        val mean = if (powers.isEmpty()) 0.0 else powers.average()
        val spoken = powers.filter { it >= mean * NEAR }
        return Level(Loudness.db(peak / 32768.0), if (spoken.isEmpty()) Loudness.SILENT_DB else Loudness.db(sqrt(spoken.average())))
    }

    private companion object {
        const val FULL = 32768.0 * 32768.0
        const val PAUSE = 3.16e-5 // -45 dBFS
        const val NEAR = 0.1 // 10 dB under the average
    }
}

/**
 * Brings speech to the target level, then holds every peak under the ceiling.
 *
 * Works on 10 ms blocks whatever sizes the audio arrives in. The limiter looks one block ahead: its gain
 * slides down to a loud block before that block starts and recovers slowly, so nothing is ever cut flat.
 * That holds back up to two blocks, which [flush] returns; in total exactly as many samples leave as enter.
 */
internal class SpeechNormaliser private constructor(rate: Int, private val fixedDb: Double?, private val expectedDb: Double, private val aim: Aim) {
    private val ceiling = (Loudness.amplitude(aim.ceilingDb) * 32768).toFloat()
    private val size = rate / 100
    private val input = ShortArray(size)
    private var filled = 0

    private var spokenPower = 0.0
    private var spokenBlocks = 0
    private var gainDb = fixedDb ?: Loudness.gainFor(expectedDb, aim = aim)

    // the block waiting for its successor: samples after the gain, and the most the limiter may let through
    private var held: FloatArray? = null
    private var heldLimit = 1f
    private var limit = 1f

    fun process(pcm: ShortArray, count: Int = pcm.size): ShortArray {
        val out = ShortArray((if (held == null) 0 else size) + (filled + count) / size * size)
        var at = 0
        for (i in 0 until count) {
            input[filled++] = pcm[i]
            if (filled == size) at = take(size, out, at)
        }
        return if (at == out.size) out else out.copyOf(at)
    }

    /** The audio has ended: whatever was held back. */
    fun flush(): ShortArray {
        val out = ShortArray((held?.size ?: 0) + filled)
        var at = 0
        if (filled > 0) at = take(filled, out, at)
        held?.let { release(it, minOf(heldLimit, limit + RECOVER), out, at) }
        held = null
        limit = 1f
        return out
    }

    /** One more block of [n] samples from [input]; the block before it goes to [out]. Returns the new end of [out]. */
    private fun take(n: Int, out: ShortArray, at: Int): Int {
        val from = gainDb
        if (fixedDb == null) adapt(n)
        val a = Loudness.amplitude(from).toFloat()
        val b = Loudness.amplitude(gainDb).toFloat()
        val next = FloatArray(n) { input[it] * (a + (b - a) * it / n) }
        filled = 0
        val peak = next.maxOf { abs(it) }
        val nextLimit = if (peak > ceiling) ceiling / peak else 1f
        var end = at
        val before = held
        if (before == null) limit = nextLimit
        else {
            release(before, minOf(heldLimit, nextLimit, limit + RECOVER), out, at)
            end += before.size
        }
        held = next
        heldLimit = nextLimit
        return end
    }

    private fun release(samples: FloatArray, to: Float, out: ShortArray, at: Int) {
        val from = limit
        for (i in samples.indices) out[at + i] = (samples[i] * (from + (to - from) * i / samples.size)).toInt().toShort()
        limit = to
    }

    /** Follows the speech heard so far, starting from the level this voice is expected to have. */
    private fun adapt(n: Int) {
        var sum = 0.0
        for (i in 0 until n) sum += input[i].toDouble() * input[i]
        val power = sum / n / (32768.0 * 32768.0)
        if (power < PAUSE || power * spokenBlocks < spokenPower * NEAR) return
        spokenPower += power
        spokenBlocks++
        val trust = (1 - spokenBlocks / SURE).coerceAtLeast(0.0)
        val want = Loudness.gainFor(expectedDb * trust + Loudness.db(sqrt(spokenPower / spokenBlocks)) * (1 - trust), aim = aim)
        gainDb += (want - gainDb).coerceIn(-SLIDE_DB, SLIDE_DB)
    }

    companion object {
        /** Typical text-to-speech, for a voice not heard yet. */
        const val EXPECTED_DB = -22.0
        private const val RECOVER = .02f // per block: full recovery from half takes a quarter of a second
        private const val SURE = 60.0 // after this many blocks (0.6 s) of speech only what was heard counts
        private const val SLIDE_DB = .2 // per block: gentle enough not to be heard as a jump
        private const val PAUSE = 3.16e-5
        private const val NEAR = 0.01

        /** One gain throughout, for a clip measured beforehand. */
        fun fixed(rate: Int, gainDb: Double, aim: Aim = Loudness.EVEN) = SpeechNormaliser(rate, gainDb, EXPECTED_DB, aim)

        /** For audio still arriving from a voice that usually speaks at [expectedDb]. */
        fun streaming(rate: Int, expectedDb: Double = EXPECTED_DB, aim: Aim = Loudness.EVEN) = SpeechNormaliser(rate, null, expectedDb, aim)
    }
}
