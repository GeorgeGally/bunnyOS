package com.bunnyos.voice

import com.bunnyos.friends.face.PlaybackClock
import com.bunnyos.friends.face.Timed
import com.bunnyos.friends.face.VisemeTimeline

/** The clock the mouth reads while TextToSpeech talks: real time since the sound began, frozen while it is not playing. */
internal class SpeechClock(private val now: () -> Long) : PlaybackClock {
    private var startedAt = -1L
    private var frozenAt = -1L
    private var held = 0L

    /** The first sound is leaving the speaker. */
    fun start() { startedAt = now(); frozenAt = -1L; held = 0L }

    /** Audio stopped being heard (focus lost, paused); the mouth rests until [resume]. */
    fun freeze() { if (startedAt >= 0 && frozenAt < 0) frozenAt = now() }

    fun resume() { if (frozenAt >= 0) { held += now() - frozenAt; frozenAt = -1L } }

    fun end() { startedAt = -1L; frozenAt = -1L; held = 0L }

    override fun positionMs(): Long = when {
        startedAt < 0 -> -1L
        frozenAt >= 0 -> frozenAt - startedAt - held
        else -> now() - startedAt - held
    }
}

/**
 * Turns TextToSpeech's `onRangeStart(start, end)` callbacks into a viseme timeline. Before any word
 * is heard the timeline is an estimate from the text and speech rate; every word heard replaces
 * the estimate around it, and words not yet heard follow the pace measured so far. The result can
 * be rebuilt at any time and handed to the face while it speaks.
 */
internal class SpeechTiming(private val text: String, speechRate: Float) {
    private class Word(val start: Int, val token: String)

    private val words: List<Word> = Regex("\\S+").findAll(text).map { Word(it.range.first, it.value) }.toList()
    private val heard = sortedMapOf<Int, Long>()
    private val guessMsPerChar = MS_PER_CHAR / speechRate.coerceIn(.25f, 4f)

    val wordCount get() = words.size
    val rangesHeard get() = heard.size

    /** The word starting at character [start] began at [atMs] of the sound. */
    fun onRange(start: Int, atMs: Long) {
        val i = words.indexOfLast { it.start <= start }
        if (i < 0) return
        // a range inside a word (some engines report syllables) keeps the word's first time
        heard.putIfAbsent(words[i].start, atMs.coerceAtLeast(0))
    }

    private fun pace(): Float {
        if (heard.size < 2) return guessMsPerChar
        val firstChar = heard.firstKey()
        val lastChar = heard.lastKey()
        val ms = heard.getValue(lastChar) - heard.getValue(firstChar)
        return if (lastChar > firstChar && ms > 0) ms.toFloat() / (lastChar - firstChar) else guessMsPerChar
    }

    private fun startOf(i: Int, pace: Float): Long {
        val w = words[i]
        heard[w.start]?.let { return it }
        val before = heard.headMap(w.start)
        val after = heard.tailMap(w.start)
        val lo = if (before.isEmpty()) null else before.lastKey()
        val hi = if (after.isEmpty()) null else after.firstKey()
        return when {
            lo != null && hi != null -> {
                val t0 = heard.getValue(lo)
                val t1 = heard.getValue(hi)
                t0 + ((t1 - t0) * (w.start - lo).toFloat() / (hi - lo)).toLong()
            }
            lo != null -> heard.getValue(lo) + ((w.start - lo) * pace).toLong()
            hi != null -> (heard.getValue(hi) - (hi - w.start) * pace).toLong().coerceAtLeast(0)
            else -> START_MS + (w.start * pace).toLong()
        }
    }

    /** The whole sentence as it is known now. Never ends before the last word could; [onDone] ends it. */
    fun timeline(): VisemeTimeline {
        val pace = pace()
        val timed = words.indices.map { Timed(words[it].token, startOf(it, pace)) }
        val last = words.lastOrNull()
        val end = if (last == null) 0L else timed.last().startMs + (last.token.length * pace).toLong()
        return VisemeTimeline.fromWords(timed, maxOf(end, 1L) + TAIL_MS)
    }

    companion object {
        /** About 14 characters a second at normal rate. */
        const val MS_PER_CHAR = 72f
        /** A voice takes a moment to start. */
        const val START_MS = 120L
        /** Stays open past the estimate; the engine's own end is what stops the mouth. */
        const val TAIL_MS = 4000L
    }
}
