package com.bunnyos.game

import kotlin.random.Random

enum class MemPhase { HOME, PLAYING, PAUSED, DONE }

/** The things hiding under the tiles. */
enum class Sym { FLOWER, STAR, HEART, MOON, CLOVER, BERRY }

sealed interface MemEvent {
    data object Dealt : MemEvent
    data class Flipped(val tile: Int) : MemEvent
    data class Matched(val a: Int, val b: Int, val pairsLeft: Int) : MemEvent
    data class Mismatched(val a: Int, val b: Int) : MemEvent
    data object Finished : MemEvent
}

object MemTuning {
    const val PAIRS = 6
    const val EASY_PAIRS = 3
    /** How long two tiles that do not match stay face up. */
    const val MISMATCH_SECONDS = 1.1f
    /** Beat between the last pair and the end card, so the celebration is seen. */
    const val FINISH_SECONDS = 1.5f
    /** A round of more than this many seconds of play counts as slow. */
    const val SLOW_SECONDS = 100f
    /** Slow rounds in a row before the next round is the easy one. */
    const val SLOW_RUN = 2
}

/**
 * Peekaboo's rules, with no Android in it. Tiles are indexed in reading order, row by row.
 * Nothing is scored: a round is done when every pair is found.
 */
class PocketMemoryGame(slowRun: Int = 0) {
    var phase = MemPhase.HOME; private set
    var pairs = MemTuning.PAIRS; private set
    var easy = false; private set
    /** Seconds of actual play this round; paused time does not count. */
    var elapsed = 0f; private set
    var symbols: List<Sym> = emptyList(); private set
    private var upArr = BooleanArray(0)
    private var matchedArr = BooleanArray(0)

    /** Consecutive slow full rounds; the next round is easy once this reaches [MemTuning.SLOW_RUN]. */
    var slowRun = slowRun; private set
    val nextEasy get() = slowRun >= MemTuning.SLOW_RUN
    fun setSlowRun(n: Int) { slowRun = n.coerceAtLeast(0) }

    /** The tile the crown is pointing at. */
    var focus = 0; private set
    val events = ArrayDeque<MemEvent>()

    private var firstPick = -1
    private var pendingA = -1
    private var pendingB = -1
    private var pendingT = 0f
    private var finishing = false
    private var finishT = 0f
    private var lastLayout: List<Sym> = emptyList()

    val size get() = symbols.size
    fun isUp(i: Int) = i in upArr.indices && upArr[i]
    fun isMatched(i: Int) = i in matchedArr.indices && matchedArr[i]
    val matchedPairs get() = matchedArr.count { it } / 2
    /** Two tiles that do not match are showing, waiting to turn back. */
    val mismatchShowing get() = pendingA >= 0
    val celebrating get() = finishing

    /** A tile the player can still turn over. */
    fun selectable(i: Int) = i in symbols.indices && !matchedArr[i] && !upArr[i]

    /** Deal a fresh round. [easy] uses two pairs. */
    fun start(seed: Long, easy: Boolean = nextEasy) {
        this.easy = easy
        pairs = if (easy) MemTuning.EASY_PAIRS else MemTuning.PAIRS
        val rnd = Random(seed)
        var layout: List<Sym>
        var tries = 0
        do {
            val kinds = Sym.entries.shuffled(rnd).take(pairs)
            layout = (kinds + kinds).shuffled(rnd)
        } while (layout == lastLayout && tries++ < 12)
        lastLayout = layout
        symbols = layout
        upArr = BooleanArray(layout.size)
        matchedArr = BooleanArray(layout.size)
        elapsed = 0f
        firstPick = -1; pendingA = -1; pendingB = -1; pendingT = 0f
        finishing = false; finishT = 0f
        focus = 0
        phase = MemPhase.PLAYING
        events.addLast(MemEvent.Dealt)
    }

    /** Turn a tile over. False when it cannot be turned (matched, already up, not playing). */
    fun flip(i: Int): Boolean {
        if (phase != MemPhase.PLAYING || finishing || !selectable(i)) return false
        // a wrong pair still showing turns back at once for the next tile
        if (pendingA >= 0) hidePending()
        upArr[i] = true
        events.addLast(MemEvent.Flipped(i))
        val first = firstPick
        if (first < 0) {
            firstPick = i
        } else {
            firstPick = -1
            if (symbols[first] == symbols[i]) {
                matchedArr[first] = true
                matchedArr[i] = true
                val left = pairs - matchedPairs
                events.addLast(MemEvent.Matched(first, i, left))
                if (left == 0) { finishing = true; finishT = 0f }
            } else {
                pendingA = first; pendingB = i; pendingT = 0f
                events.addLast(MemEvent.Mismatched(first, i))
            }
        }
        if (!selectable(focus)) nudgeFocus(1)
        return true
    }

    /** Flip the tile the crown is pointing at. */
    fun flipFocus(): Boolean = flip(focus)

    /** Move the crown focus one selectable tile forward (+1) or back (-1). */
    fun stepFocus(dir: Int): Boolean {
        val n = size
        if (n == 0) return false
        var i = focus
        repeat(n) {
            i = ((i + dir) % n + n) % n
            if (selectable(i)) { focus = i; return true }
        }
        return false
    }

    private fun nudgeFocus(dir: Int) { if (!stepFocus(dir)) focus = focus.coerceIn(0, (size - 1).coerceAtLeast(0)) }

    private fun hidePending() {
        if (pendingA >= 0) { upArr[pendingA] = false; upArr[pendingB] = false }
        pendingA = -1; pendingB = -1; pendingT = 0f
    }

    fun update(dt: Float) {
        if (phase != MemPhase.PLAYING) return
        if (!finishing) elapsed += dt
        if (pendingA >= 0) {
            pendingT += dt
            if (pendingT >= MemTuning.MISMATCH_SECONDS) {
                hidePending()
                if (!selectable(focus)) nudgeFocus(1)
            }
        }
        if (finishing) {
            finishT += dt
            if (finishT >= MemTuning.FINISH_SECONDS) complete()
        }
    }

    private fun complete() {
        finishing = false
        phase = MemPhase.DONE
        slowRun = when {
            easy -> 0
            elapsed > MemTuning.SLOW_SECONDS -> slowRun + 1
            else -> 0
        }
        events.addLast(MemEvent.Finished)
    }

    /** Hold the round. Unmatched tiles go face down; the pairs found stay found. */
    fun pause() {
        if (phase != MemPhase.PLAYING) return
        if (finishing) { complete(); return }
        hidePending()
        for (i in upArr.indices) if (!matchedArr[i]) upArr[i] = false
        firstPick = -1
        phase = MemPhase.PAUSED
    }

    fun resume() {
        if (phase != MemPhase.PAUSED) return
        phase = MemPhase.PLAYING
        if (!selectable(focus)) nudgeFocus(1)
    }

    fun goHome() {
        hidePending()
        finishing = false
        phase = MemPhase.HOME
    }

    /** Stop a round early, from the pause card. Not counted as slow or quick. */
    fun abandon() = goHome()

    // ------------------------------------------------------------------ saving

    /** The round in progress as one line of text, or "" when there is nothing to keep. */
    fun snapshot(): String {
        if (phase != MemPhase.PLAYING && phase != MemPhase.PAUSED) return ""
        val syms = symbols.joinToString("") { it.ordinal.toString() }
        val done = matchedArr.joinToString("") { if (it) "1" else "0" }
        return "v1,${if (easy) 1 else 0},$elapsed,$syms,$done"
    }

    /** Bring back a saved round, held on the pause card. False when the text is not a valid round. */
    fun restore(text: String): Boolean {
        val p = text.split(',')
        if (p.size != 5 || p[0] != "v1") return false
        val e = p[1].toIntOrNull() ?: return false
        val t = p[2].toFloatOrNull() ?: return false
        val syms = p[3].map { c -> c.digitToIntOrNull()?.let { Sym.entries.getOrNull(it) } ?: return false }
        val done = p[4].map { c -> when (c) { '1' -> true; '0' -> false; else -> return false } }
        val pairCount = if (e == 1) MemTuning.EASY_PAIRS else MemTuning.PAIRS
        if (syms.size != pairCount * 2 || done.size != syms.size) return false
        if (Sym.entries.any { k -> syms.count { it == k } !in setOf(0, 2) }) return false
        // a matched tile's partner must be matched too
        for (k in Sym.entries) if (syms.indices.filter { syms[it] == k }.map { done[it] }.distinct().size > 1) return false
        easy = e == 1
        pairs = pairCount
        symbols = syms
        upArr = BooleanArray(syms.size)
        matchedArr = done.toBooleanArray()
        elapsed = t.coerceIn(0f, 3600f)
        firstPick = -1; pendingA = -1; pendingB = -1; pendingT = 0f
        finishing = false
        lastLayout = syms
        if (matchedArr.all { it }) { phase = MemPhase.HOME; return false }
        focus = syms.indices.first { selectable(it) }
        phase = MemPhase.PAUSED
        return true
    }
}
