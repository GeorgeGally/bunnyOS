package com.bunnyos.friends.face

import com.bunnyos.voice.MouthPose
import kotlin.math.max
import kotlin.math.min

/**
 * Where the voice really is: milliseconds of audio already heard, read from the player
 * (MediaPlayer.getCurrentPosition, AudioTrack timestamps). Negative before playback starts.
 * The mouth never runs on wall time, so it seeks, pauses and stalls with the sound.
 */
internal fun interface PlaybackClock { fun positionMs(): Long }

/**
 * Loudness of the voice, for when there is no timeline: openness and roundness at a played sample.
 * A precomputed clip is `SpeechLevel(envelope::at)`; a live meter can ignore the sample.
 */
internal fun interface SpeechLevel { fun at(playedSample: Long, speaking: Boolean): MouthPose }

internal data class VisemeEvent(val tMs: Long, val viseme: Viseme, val weight: Float = 1f)

/** A spoken word or phoneme. Without [endMs] it lasts until the next one, within reason. */
internal data class Timed(val text: String, val startMs: Long, val endMs: Long = -1)

/**
 * Mouth shapes against audio time; each event holds until the next. Sampling depends on the
 * position alone, so seeking anywhere gives the right mouth, and it allocates nothing.
 */
internal class VisemeTimeline(events: List<VisemeEvent>, val durationMs: Long) {
    val events: List<VisemeEvent> = settle(events)
    private val start = LongArray(this.events.size) { this.events[it].tMs }
    private val shape = Array(this.events.size) { i ->
        FloatArray(Mouth.COUNT).also { Mouth.blend(Viseme.REST.shape, this.events[i].viseme.shape, this.events[i].weight.coerceIn(0f, 1f), it) }
    }

    /** Write the mouth for [positionMs] into [out]. Lips lead the sound by [LEAD_MS]. */
    fun sample(positionMs: Long, out: FloatArray) {
        val t = positionMs + LEAD_MS
        val i = indexAt(t)
        if (positionMs < 0 || positionMs >= durationMs || i < 0) { Viseme.REST.shape.copyInto(out); return }
        val from = if (i == 0) Viseme.REST.shape else shape[i - 1]
        // a short sound eases faster, so every shape is reached before the next one starts
        val room = if (i + 1 < start.size) start[i + 1] - start[i] else EASE_MS
        val k = ((t - start[i]).toFloat() / min(EASE_MS, room)).coerceIn(0f, 1f)
        Mouth.blend(from, shape[i], k * k * (3f - 2f * k), out)
    }

    private fun indexAt(t: Long): Int {
        var low = 0
        var high = start.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (start[mid] <= t) low = mid + 1 else high = mid
        }
        return low - 1
    }

    companion object {
        const val LEAD_MS = 40L
        const val EASE_MS = 80L
        const val HOLD_MS = 60L
        private const val BEAT_MS = 75f
        private const val SLOWEST_BEAT_MS = 150f

        /**
         * Give every shape at least [HOLD_MS]. Closed lips keep their moment and push the next
         * sound back; any other shape too short to read gives way to the one after it.
         */
        private fun settle(raw: List<VisemeEvent>): List<VisemeEvent> {
            val out = mutableListOf<VisemeEvent>()
            for (next in raw.sortedBy { it.tMs }) {
                val last = out.lastOrNull()
                when {
                    last == null -> out += next
                    last.viseme == next.viseme && last.weight == next.weight -> Unit
                    next.tMs - last.tMs >= HOLD_MS -> out += next
                    last.viseme.closure -> out += next.copy(tMs = last.tMs + HOLD_MS)
                    else -> out[out.lastIndex] = next.copy(tMs = last.tMs)
                }
            }
            return out
        }

        /** Words with their audio times, such as TextToSpeech's onRangeStart positions. */
        fun fromWords(words: List<Timed>, durationMs: Long) = timed(words, durationMs, VisemeMapper::word)

        /** ARPAbet or IPA phonemes with their audio times. */
        fun fromPhonemes(phonemes: List<Timed>, durationMs: Long) = timed(phonemes, durationMs, VisemeMapper::phoneme)

        /** No timing but the total: spread the text over the clip, pausing at punctuation. */
        fun fromText(text: String, durationMs: Long): VisemeTimeline {
            val hits = mutableListOf<Hit>()
            for (token in text.split(Regex("\\s+"))) {
                hits += VisemeMapper.word(token)
                when (token.lastOrNull()) {
                    ',', ';', ':' -> hits += Hit(Viseme.REST, beats = 2.5f)
                    '.', '!', '?', '…' -> hits += Hit(Viseme.REST, beats = 4f)
                }
            }
            // silence after the last word is the clip's, not the sentence's
            while (hits.lastOrNull()?.viseme == Viseme.REST) hits.removeAt(hits.lastIndex)
            return VisemeTimeline(mutableListOf<VisemeEvent>().also { lay(hits, 0, durationMs, it) }, durationMs)
        }

        /** About how long [text] takes to say, for samples that have no audio. */
        fun estimateMs(text: String): Long =
            max(HOLD_MS, (text.split(Regex("\\s+")).sumOf { w -> VisemeMapper.word(w).sumOf { it.beats.toDouble() } } * BEAT_MS).toLong())

        private fun timed(parts: List<Timed>, durationMs: Long, map: (String) -> List<Hit>): VisemeTimeline {
            val events = mutableListOf<VisemeEvent>()
            val sorted = parts.sortedBy { it.startMs }
            for ((n, part) in sorted.withIndex()) {
                val hits = map(part.text)
                if (hits.isEmpty()) continue
                val next = sorted.getOrNull(n + 1)?.startMs ?: durationMs
                val end = if (part.endMs > part.startMs) min(part.endMs, next)
                else min(next, part.startMs + (hits.sumOf { it.beats.toDouble() } * SLOWEST_BEAT_MS).toLong())
                lay(hits, part.startMs, end, events)
                // a real gap relaxes the mouth; words that run together do not
                if (next - end >= HOLD_MS) events += VisemeEvent(end, Viseme.REST)
            }
            return VisemeTimeline(events, durationMs)
        }

        private fun lay(hits: List<Hit>, from: Long, to: Long, out: MutableList<VisemeEvent>) {
            val total = hits.sumOf { it.beats.toDouble() }
            var beat = 0.0
            for (hit in hits) {
                out += VisemeEvent(from + ((to - from) * beat / total).toLong(), hit.viseme, hit.weight)
                beat += hit.beats
            }
        }
    }
}
