package com.bunnyos.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SkiGameTest {
    private fun run(seed: Long, seconds: Float, weave: Boolean): SkiGame {
        val g = SkiGame(seed)
        g.start(seed)
        var t = 0f
        while (t < seconds && g.phase == SkiPhase.PLAYING) {
            if (weave) g.steerTo(0.5f + 0.3f * kotlin.math.sin(t))
            g.update(0.016f)
            t += 0.016f
        }
        return g
    }

    @Test
    fun aRunStartsMovingWithTreesAheadAndNoneBehind() {
        val g = SkiGame(3)
        g.start(3)
        assertEquals(SkiPhase.PLAYING, g.phase)
        g.update(0.016f)
        assertTrue("distance grows", g.distance > 0f)
        assertTrue("something to dodge", g.trees.isNotEmpty())
        assertTrue("nothing already past", g.trees.all { it.d > g.distance })
    }

    @Test
    fun theHillSpeedsUpWithDistance() {
        val g = run(5, 1f, weave = true)
        val early = g.speed
        val later = run(5, 12f, weave = true).speed
        assertTrue("speed ramps: $early then $later", later > early)
        assertTrue(later <= SkiTuning.MAX_SPEED + 0.001f)
    }

    @Test
    fun steeringHeadsForTheFingerAndStaysOnTheSlope() {
        val g = SkiGame(9)
        g.start(9)
        g.godMode = true
        g.steerTo(1f)
        repeat(60) { g.update(0.016f) }
        assertTrue(g.x > 0.8f)
        g.steerTo(-1f)
        repeat(60) { g.update(0.016f) }
        assertTrue(g.x >= SkiTuning.EDGE_L - 0.001f)
        assertTrue(g.x < 0.2f)
    }

    @Test
    fun theCrownNudgesRatherThanJumps() {
        val g = SkiGame(4)
        g.start(4)
        val before = g.targetX
        g.nudge(1)
        assertTrue(abs(g.targetX - before - 0.06f) < 0.001f)
        repeat(20) { g.nudge(1) }
        assertTrue(g.targetX <= SkiTuning.EDGE_R)
    }

    @Test
    fun aPineInTheWayEndsTheRunAndTheTrailStops() {
        val g = SkiGame(2)
        g.start(2)
        g.trees.clear()
        g.trees.add(SkiTree(g.x, g.distance + 0.001f, 1f))
        g.update(0.016f)
        assertEquals(SkiPhase.CRASHED, g.phase)
        val trail = g.trail.size
        g.update(0.016f)
        assertEquals(trail, g.trail.size)
    }

    @Test
    fun aPineJustToTheSideIsSkipped() {
        val g = SkiGame(2)
        g.start(2)
        g.trees.clear()
        g.trees.add(SkiTree(g.x + 0.3f, g.distance + 0.001f, 1f))
        g.update(0.016f)
        assertEquals(SkiPhase.PLAYING, g.phase)
    }

    @Test
    fun everyRowLeavesAGapTheSkierFitsThrough() {
        val g = SkiGame(21)
        g.start(21)
        g.godMode = true
        val rows = LinkedHashMap<String, ArrayList<SkiTree>>()
        repeat(2000) {
            g.update(0.016f)
            for (t in g.trees) rows.getOrPut(t.d.toString()) { ArrayList() }.add(t)
        }
        assertTrue("rows generated", rows.size > 30)
        for ((_, row) in rows) {
            val xs = row.map { it.x }.sorted()
            var widest = xs.firstOrNull() ?: 0f
            for (i in 1 until xs.size) widest = maxOf(widest, xs[i] - xs[i - 1])
            val last = xs.lastOrNull()?.let { maxOf(widest, 1f - it) } ?: widest
            assertTrue("row ${row.first().d} leaves a ${maxOf(widest, last)} wide gap", maxOf(widest, last) > 0.24f)
        }
    }

    /** The middle of the widest gap in the row of pines at hill distance [rowD]. */
    private fun gapCentre(g: SkiGame, rowD: Float): Float {
        val xs = g.trees.filter { it.d == rowD }.map { it.x }.sorted()
        var start = 0f
        var widest = 0f
        var prev = 0f
        for (x in xs) {
            if (x - prev > widest) { widest = x - prev; start = prev }
            prev = x
        }
        if (1f - prev > widest) { widest = 1f - prev; start = prev }
        return (start + widest / 2f).coerceIn(SkiTuning.EDGE_L, SkiTuning.EDGE_R)
    }

    @Test
    fun aPlayerWhoFollowsTheGatesCanSkiALongRun() {
        val g = SkiGame(13)
        g.start(13)
        var t = 0f
        var row = -1f
        var target = 0.5f
        while (t < 45f && g.phase == SkiPhase.PLAYING) {
            if (row < 0f || g.distance > row + 0.07f) {
                val next = g.trees.filter { it.d > g.distance + 0.07f }.minByOrNull { it.d }
                if (next != null) { row = next.d; target = gapCentre(g, next.d) }
            }
            g.steerTo(target)
            g.update(0.016f)
            t += 0.016f
        }
        assertEquals(SkiPhase.PLAYING, g.phase)
        assertTrue("a following player covers the hill, score ${g.score}", g.score > 1500)
    }

    @Test
    fun standingStillTakesYouIntoATree() {
        val g = SkiGame(13)
        g.start(13)
        var t = 0f
        while (t < 30f && g.phase == SkiPhase.PLAYING) { g.update(0.016f); t += 0.016f }
        assertEquals(SkiPhase.CRASHED, g.phase)
    }

    @Test
    fun theScoreIsTheDistanceInMetres() {
        val g = SkiGame(6)
        g.start(6)
        g.godMode = true
        repeat(120) { g.update(0.016f) }
        assertEquals((g.distance * SkiTuning.METRES).toInt(), g.score)
        assertTrue(g.score > 0)
    }

    @Test
    fun theTrailTrailsBehindTheSkierAndIsTrimmed() {
        val g = SkiGame(8)
        g.start(8)
        g.godMode = true
        repeat(300) { g.update(0.016f) }
        assertTrue(g.trail.isNotEmpty())
        assertTrue("trail stays bounded", g.trail.size < 421)
        assertTrue("trail trails up the hill behind the skier", g.trail.all { it.y <= SkiTuning.PLAYER_Y + 0.001f })
    }

    @Test fun leaningTheWatchSteersAndASmallWobbleDoesNot() {
        val game = SkiGame()
        game.start(7L)
        game.tilt(0.2f, 0.05f)
        assertTrue(game.targetX == 0.5f)
        game.tilt(3f, 0.05f)
        assertTrue(game.targetX > 0.5f)
        repeat(40) { game.tilt(-3f, 0.05f) }
        assertTrue(game.targetX < 0.3f)
    }

    /** The score plate's corners stay inside the round screen even with four wide bold digits (about .62 em each). */
    @Test fun scorePlateFitsTheRoundTop() {
        val halfW = (4 * .62f * ScorePlate.TEXT) / 2f + ScorePlate.PAD
        val corner = kotlin.math.hypot(halfW, .5f - ScorePlate.TOP - ScorePlate.HEIGHT * .3f)
        assertTrue("corner reaches $corner of the dial", corner < .5f)
        assertTrue("digits big enough to read", ScorePlate.TEXT >= .08f)
    }
}
