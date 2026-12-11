package com.bunnyos.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StarGardenGameTest {
    private fun playedOut(seed: Long, follow: Boolean): StarGardenGame {
        val g = StarGardenGame(seed)
        g.startReady(seed)
        var t = 0f
        while (g.phase != Phase.DONE && t < 80f) {
            if (follow) g.items.filter { it.fate == Fate.FALLING && it.kind != Kind.CLOUD }.maxByOrNull { it.y }?.let { g.tapLane(it.lane) }
            g.update(0.016f)
            t += 0.016f
        }
        return g
    }

    @Test
    fun roundRunsThreeSecondsReadyThenFortyFiveSecondsAndEnds() {
        val g = StarGardenGame(5)
        g.startReady(5)
        assertEquals(Phase.READY, g.phase)
        var t = 0f
        while (g.phase == Phase.READY) { g.update(0.016f); t += 0.016f }
        assertEquals(Phase.PLAYING, g.phase)
        assertTrue("ready lasts about 3 s, was $t", t in 2.9f..3.2f)
        var p = 0f
        while (g.phase == Phase.PLAYING) { g.update(0.016f); p += 0.016f }
        assertEquals(Phase.DONE, g.phase)
        assertTrue("round lasts about 45 s, was $p", p in 44.8f..45.3f)
    }

    @Test
    fun aPlayerWhoFollowsTheLightsCatchesMostAndCloudsNeverEndTheRound() {
        val g = playedOut(11, follow = true)
        assertEquals(Phase.DONE, g.phase)
        assertTrue("seeds caught ${g.points}", g.points in 20..120)
        // a player who never moves still finishes, and still gets the seeds that fell into the middle lane
        val idle = playedOut(11, follow = false)
        assertEquals(Phase.DONE, idle.phase)
        assertTrue(idle.points < g.points)
    }

    @Test
    fun cloudsOnlyWobbleTheBasketAndCostNothing() {
        val g = StarGardenGame(3)
        g.startReady(3)
        while (g.phase == Phase.READY) g.update(0.016f)
        g.items.add(Item(900, Kind.CLOUD, g.lane, Tuning.CATCH_Y - 0.001f))
        val before = g.points
        g.update(0.016f)
        assertEquals(before, g.points)
        assertTrue(g.wobble > 0f)
        assertEquals(Phase.PLAYING, g.phase)
    }

    @Test
    fun generousHitboxCatchesAnItemTheBasketIsStillSlidingTo() {
        val g = StarGardenGame(3)
        g.startReady(3)
        while (g.phase == Phase.READY) g.update(0.016f)
        g.items.clear()
        g.tapLane(2)
        repeat(6) { g.update(0.016f) }
        assertTrue("basket is still on its way", g.basketX < Tuning.laneX(2) - 0.02f)
        g.items.add(Item(901, Kind.SEED, 2, Tuning.CATCH_Y - 0.001f))
        g.update(0.016f)
        assertEquals(1, g.points)
    }

    @Test
    fun theSameSeedGivesTheSameRoundAndASavedRoundComesBackPaused() {
        val a = StarGardenGame(42); a.startReady(42)
        val b = StarGardenGame(42); b.startReady(42)
        repeat(1500) { a.update(0.016f); b.update(0.016f) }
        assertEquals(a.items.map { it.id to it.lane }, b.items.map { it.id to it.lane })

        a.pause()
        assertEquals(Phase.PAUSED, a.phase)
        val saved = a.snapshot()
        assertTrue(saved.startsWith("v1|"))
        val c = StarGardenGame(1)
        assertTrue(c.restore(saved))
        assertEquals(Phase.PAUSED, c.phase)
        assertEquals(a.elapsed, c.elapsed, 0.0001f)
        assertEquals(a.points, c.points)
        assertEquals(a.items.filter { it.fate == Fate.FALLING }.map { it.id }, c.items.map { it.id })
        // resuming carries on with the very same upcoming items
        a.resume(); c.resume()
        repeat(900) { a.update(0.016f); c.update(0.016f) }
        assertEquals(a.items.map { it.id to it.lane }, c.items.map { it.id to it.lane })
        assertEquals(a.points, c.points)
    }

    @Test
    fun garbageIsNotARound() {
        val g = StarGardenGame(1)
        assertFalse(g.restore("nonsense"))
        assertFalse(g.restore("v1|x|y"))
        assertEquals(Phase.HOME, g.phase)
    }

    @Test
    fun leavingTheCountInGoesHomeAndLeavingARoundHoldsIt() {
        val g = StarGardenGame(2)
        g.startReady(2)
        g.update(0.5f)
        g.pause()
        assertEquals(Phase.HOME, g.phase)
        g.startReady(2)
        while (g.phase == Phase.READY) g.update(0.016f)
        g.pause()
        assertEquals(Phase.PAUSED, g.phase)
        g.update(5f)
        assertEquals(0f, g.elapsed, 0f)
    }

    @Test
    fun crownFocusCommitsAfterAMomentOrOnTap() {
        val g = StarGardenGame(4)
        g.startReady(4)
        while (g.phase == Phase.READY) g.update(0.016f)
        g.stepFocus(1)
        assertEquals(1, g.lane)
        assertTrue(g.focusPending)
        assertTrue(g.confirmFocus())
        assertEquals(2, g.lane)
        g.stepFocus(-1)
        repeat(40) { g.update(0.016f) }
        assertEquals(1, g.lane)
    }

    @Test
    fun theGardenGrowsPlantByPlantThenTurnsOverColour() {
        assertEquals(0f, Garden.look(0f, 0).growth, 0f)
        assertEquals(0.5f, Garden.look(10f, 0).growth, 0.001f)
        assertEquals(0f, Garden.look(10f, 1).growth, 0f)
        assertEquals(1f, Garden.look(20f, 0).growth, 0f)
        assertEquals(1f, Garden.look(139f, 5).growth, 0f)
        // a second garden: the old plants stay full in the old colour while the first one regrows in the next
        val l0 = Garden.look(Garden.CYCLE + 10f, 0)
        val l1 = Garden.look(Garden.CYCLE + 10f, 1)
        assertEquals(0.5f, l0.growth, 0.001f); assertEquals(1, l0.colour)
        assertEquals(1f, l1.growth, 0f); assertEquals(0, l1.colour)
    }

    @Test
    fun lanesTakeTapsAcrossTheWholeScreenWidth() {
        assertEquals(0, Tuning.laneAt(0.02f))
        assertEquals(1, Tuning.laneAt(0.5f))
        assertEquals(2, Tuning.laneAt(0.98f))
    }
}
