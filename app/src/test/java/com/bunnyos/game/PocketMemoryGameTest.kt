package com.bunnyos.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PocketMemoryGameTest {
    private fun round(seed: Long = 1L, easy: Boolean = false) = PocketMemoryGame().also { it.start(seed, easy) }

    private fun mateOf(g: PocketMemoryGame, i: Int) = g.symbols.indices.first { it != i && g.symbols[it] == g.symbols[i] }
    private fun stranger(g: PocketMemoryGame, i: Int) = g.symbols.indices.first { g.symbols[it] != g.symbols[i] }

    @Test fun dealsSixPairsInTwelveTiles() {
        val g = round()
        assertEquals(12, g.size)
        assertEquals(6, g.pairs)
        for (k in Sym.entries) assertEquals(2, g.symbols.count { it == k })
    }

    @Test fun easyRoundHasThreePairs() {
        val g = round(easy = true)
        assertEquals(6, g.size)
        for (k in g.symbols.distinct()) assertEquals(2, g.symbols.count { it == k })
        assertEquals(3, g.symbols.distinct().size)
    }

    @Test fun neverTheSameLayoutTwiceInARow() {
        val g = PocketMemoryGame()
        var last: List<Sym> = emptyList()
        for (seed in 1L..40L) { g.start(seed, false); assertNotEquals(last, g.symbols); last = g.symbols }
    }

    @Test fun matchKeepsBothUp() {
        val g = round()
        assertTrue(g.flip(0)); assertTrue(g.flip(mateOf(g, 0)))
        assertEquals(1, g.matchedPairs)
        assertTrue(g.isUp(0) && g.isMatched(0))
        assertFalse(g.flip(0))
    }

    @Test fun mismatchTurnsBackAfterTheBeat() {
        val g = round()
        g.flip(0); g.flip(stranger(g, 0))
        assertTrue(g.mismatchShowing)
        g.update(MemTuning.MISMATCH_SECONDS - 0.1f)
        assertTrue(g.isUp(0))
        g.update(0.2f)
        assertFalse(g.mismatchShowing)
        assertFalse(g.isUp(0))
    }

    @Test fun nextTapTurnsAWrongPairBackAtOnce() {
        val g = round()
        val a = 0
        val b = stranger(g, a)
        g.flip(a); g.flip(b)
        val c = g.symbols.indices.first { it != a && it != b }
        assertTrue(g.flip(c))
        assertFalse(g.isUp(a))
        assertFalse(g.isUp(b))
        assertTrue(g.isUp(c))
    }

    @Test fun findingEveryPairFinishesAfterTheCelebration() {
        val g = round()
        for (k in Sym.entries) {
            val ix = g.symbols.indices.filter { g.symbols[it] == k }
            g.flip(ix[0]); g.flip(ix[1])
        }
        assertTrue(g.celebrating)
        assertEquals(MemPhase.PLAYING, g.phase)
        g.update(MemTuning.FINISH_SECONDS + 0.1f)
        assertEquals(MemPhase.DONE, g.phase)
        assertTrue(g.events.any { it is MemEvent.Finished })
    }

    @Test fun pausingHidesUnmatchedTilesAndKeepsPairs() {
        val g = round()
        g.flip(0); g.flip(mateOf(g, 0))
        val lone = g.symbols.indices.first { g.selectable(it) }
        g.flip(lone)
        g.pause()
        assertEquals(MemPhase.PAUSED, g.phase)
        assertFalse(g.isUp(lone))
        assertEquals(1, g.matchedPairs)
        assertFalse(g.flip(lone))
        g.update(5f)
        assertEquals(0f, g.elapsed, 1f)
    }

    @Test fun snapshotRoundTripsThroughAKill() {
        val g = round(seed = 9L)
        g.flip(2); g.flip(mateOf(g, 2))
        g.update(12.5f)
        g.pause()
        val text = g.snapshot()
        val back = PocketMemoryGame()
        assertTrue(back.restore(text))
        assertEquals(MemPhase.PAUSED, back.phase)
        assertEquals(g.symbols, back.symbols)
        assertEquals(1, back.matchedPairs)
        assertEquals(12.5f, back.elapsed, 0.01f)
        back.resume()
        assertEquals(MemPhase.PLAYING, back.phase)
        assertTrue(back.selectable(back.focus))
    }

    @Test fun restoreRejectsGarbage() {
        val g = PocketMemoryGame()
        assertFalse(g.restore(""))
        assertFalse(g.restore("v1,0,3.0,012345012345,00000000000"))
        assertFalse(g.restore("v1,0,3.0,000012345345,000000000000"))
        assertFalse(g.restore("v1,0,3.0,012345012345,100000000000"))
        assertFalse(g.restore("v1,0,3.0,012345012345,111111111111"))
        assertEquals(MemPhase.HOME, g.phase)
    }

    @Test fun crownFocusSkipsTilesThatAreDone() {
        val g = round()
        g.flip(0); g.flip(mateOf(g, 0))
        var seen = mutableSetOf<Int>()
        repeat(16) { g.stepFocus(1); seen += g.focus }
        assertTrue(seen.none { g.isMatched(it) })
        assertEquals(10, seen.size)
    }

    @Test fun crownPressFlipsTheFocusedTile() {
        val g = round()
        g.stepFocus(1)
        val f = g.focus
        assertTrue(g.flipFocus())
        assertTrue(g.isUp(f))
        assertTrue(g.selectable(g.focus))
    }

    @Test fun twoSlowRoundsInARowMakeTheNextRoundEasyThenItResets() {
        val g = PocketMemoryGame()
        fun play(seconds: Float, easy: Boolean = g.nextEasy) {
            g.start(3L, easy)
            g.update(seconds)
            for (k in g.symbols.distinct()) {
                val ix = g.symbols.indices.filter { g.symbols[it] == k }
                g.flip(ix[0]); g.flip(ix[1])
            }
            g.update(MemTuning.FINISH_SECONDS + 0.1f)
            assertEquals(MemPhase.DONE, g.phase)
        }
        play(120f)
        assertFalse(g.nextEasy)
        play(120f)
        assertTrue(g.nextEasy)
        play(20f)
        assertEquals(3, g.pairs)
        assertFalse(g.nextEasy)
    }

    @Test fun aQuickRoundBreaksTheSlowRun() {
        val g = PocketMemoryGame()
        g.start(1L, false); g.update(120f)
        for (k in g.symbols.distinct()) { val ix = g.symbols.indices.filter { g.symbols[it] == k }; g.flip(ix[0]); g.flip(ix[1]) }
        g.update(2f)
        assertEquals(1, g.slowRun)
        g.start(2L, false); g.update(20f)
        for (k in g.symbols.distinct()) { val ix = g.symbols.indices.filter { g.symbols[it] == k }; g.flip(ix[0]); g.flip(ix[1]) }
        g.update(2f)
        assertEquals(0, g.slowRun)
    }

    @Test fun abandoningDoesNotChangeTheSlowRun() {
        val g = PocketMemoryGame(slowRun = 1)
        g.start(1L, false); g.update(90f); g.pause(); g.abandon()
        assertEquals(1, g.slowRun)
        assertEquals(MemPhase.HOME, g.phase)
    }

    @Test fun theCelebrationBeatIsNotCountedAsPlayTime() {
        val g = round()
        g.update(10f)
        for (k in Sym.entries) { val ix = g.symbols.indices.filter { g.symbols[it] == k }; g.flip(ix[0]); g.flip(ix[1]) }
        g.update(MemTuning.FINISH_SECONDS + 0.1f)
        assertEquals(10f, g.elapsed, 0.001f)
    }
}
