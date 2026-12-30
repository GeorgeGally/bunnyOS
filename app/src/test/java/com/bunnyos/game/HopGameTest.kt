package com.bunnyos.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class HopGameTest {
    private val frame = 1f / 60f

    /** The hop that starts now carries the feet this far. */
    private fun HopGame.reach() = speed * HopTrack.JUMP_SECONDS

    private fun HopGame.next() = obstacles.first { it.far > distance }

    private enum class Hold { WHEN_NEEDED, ALWAYS }

    /**
     * Hops as soon as that would carry over the next obstacle, or as late as the grass allows, and
     * runs under boughs. A child who leans on the screen is [Hold.ALWAYS]: every hop is a full leap.
     */
    private fun play(game: HopGame, seconds: Float, late: Boolean, hold: Hold = Hold.WHEN_NEEDED) {
        var t = 0f
        while (t < seconds && game.phase == HopPhase.PLAYING) {
            val next = game.next()
            // never held unless ALWAYS: a child who only ever taps clears everything too
            val leap = hold == Hold.ALWAYS
            val reach = game.speed * if (leap) HopTrack.LEAP_SECONDS else HopTrack.JUMP_SECONDS
            val earliest = next.far - reach + 0.015f
            val latest = next.near - game.speed * frame - 0.004f
            if (!game.jumping && next.kind != HopKind.BRANCH && game.distance >= (if (late) latest else earliest) && game.distance < next.near) {
                game.press()
                if (!leap) game.release()
            }
            game.update(frame)
            t += frame
        }
    }

    @Test
    fun aHopInTimeClearsEveryPuddleAndCatchesItsHeart() {
        val game = HopGame().apply { start(3L) }
        play(game, 30f, late = false)
        assertEquals(HopPhase.PLAYING, game.phase)
        assertTrue("caught ${game.hearts} hearts", game.hearts > 12)
    }

    @Test
    fun everyObstacleCanBeMetFromTheEarliestAndTheLatestLandingHoweverLongThePress() {
        for (seed in 1L..25L) for (late in listOf(false, true)) for (hold in Hold.entries) {
            val game = HopGame().apply { start(seed) }
            play(game, 150f, late, hold)
            assertEquals("seed $seed late $late $hold after ${game.hearts} hearts, at ${game.splashed?.kind}", HopPhase.PLAYING, game.phase)
            assertTrue("seed $seed met every kind", game.hearts > HopKind.BRANCH.from + 20)
        }
    }

    @Test
    fun theFirstPuddleGivesExactlyOneHeartAtAnyFrameRate() {
        for (step in listOf(1f / 120f, 1f / 60f, 1f / 30f, 0.05f)) {
            val game = HopGame().apply { start(3L) }
            val first = game.obstacles.first()
            while (game.distance < first.d - game.reach() / 2f) game.update(step)
            game.press()
            game.release()
            repeat((0.8f / step).toInt()) { game.update(step) }
            assertEquals("phase at step $step", HopPhase.PLAYING, game.phase)
            assertEquals("hearts at step $step", 1, game.hearts)
            assertTrue(first.heartAt > 0f)
        }
    }

    @Test
    fun runningOnSplashesAtThePuddlesEdgeAtAnyFrameRate() {
        for (step in listOf(1f / 120f, 1f / 60f, 1f / 30f, 0.05f)) {
            val game = HopGame().apply { start(5L) }
            val first = game.obstacles.first()
            repeat((10f / step).toInt()) { game.update(step) }
            assertEquals(HopPhase.SPLASHED, game.phase)
            assertEquals(0, game.hearts)
            assertSame(first, game.splashed)
            assertEquals("edge at step $step", first.near, game.distance, 1e-4f)
        }
    }

    @Test
    fun hoppingTooEarlyComesDownInThePuddle() {
        val game = HopGame().apply { start(7L) }
        val first = game.obstacles.first()
        while (game.distance < first.d - game.reach()) game.update(frame)
        game.press()
        game.release()
        repeat(240) { game.update(frame) }
        assertEquals(HopPhase.SPLASHED, game.phase)
        assertSame(first, game.splashed)
        assertTrue(game.distance > first.near && game.distance < first.far)
        assertFalse(game.jumping)
    }

    @Test
    fun aLateHopThatLandsInThePuddleStillKeepsTheHeartItFlewThrough() {
        val game = HopGame().apply { start(7L) }
        val first = game.obstacles.first()
        // take off so the feet come down just short of the far edge
        while (game.distance < first.far - game.reach() - 0.02f) game.update(frame)
        game.press()
        game.release()
        repeat(240) { game.update(frame) }
        assertEquals(HopPhase.SPLASHED, game.phase)
        assertEquals(1, game.hearts)
    }

    @Test
    fun aHopOverOpenGrassIsSafe() {
        val game = HopGame().apply { start(9L) }
        game.press()
        assertTrue(game.jumping)
        repeat(30) { game.update(frame) }
        assertEquals(HopPhase.PLAYING, game.phase)
        assertEquals(0, game.hearts)
    }

    @Test
    fun aSecondTapInTheAirDoesNotStartTheHopAgain() {
        val game = HopGame().apply { start(9L) }
        game.press()
        game.release()
        repeat(10) { game.update(frame) }
        val air = game.jumpT
        game.press()
        assertEquals(air, game.jumpT, 0f)
        assertTrue(game.height > 0.5f)
        repeat(40) { game.update(frame) }
        assertFalse(game.jumping)
        assertEquals(0f, game.height, 0f)
    }

    @Test
    fun everyTenthHeartCheers() {
        val game = HopGame().apply { start(11L) }
        var t = 0f
        while (game.hearts < HopTrack.CHEER_EVERY - 1 && t < 60f) { play(game, frame, late = false); t += frame }
        assertEquals(HopGame.NEVER, game.cheerAt, 0f)
        while (game.hearts < HopTrack.CHEER_EVERY && t < 60f) { play(game, frame, late = false); t += frame }
        assertEquals(HopTrack.CHEER_EVERY, game.hearts)
        assertTrue(game.time - game.cheerAt in 0f..0.1f)
    }

    @Test
    fun theRunSpeedsUpGentlyAndNeverPastItsTopSpeed() {
        val game = HopGame().apply { start(9L) }
        assertEquals(HopTrack.START_SPEED, game.speed, 0f)
        play(game, 120f, late = false)
        assertTrue("speed ${game.speed}", game.speed > HopTrack.START_SPEED + 0.15f && game.speed <= HopTrack.TOP_SPEED)
    }

    @Test
    fun aNewRunStartsClean() {
        val game = HopGame().apply { start(5L) }
        repeat(600) { game.update(frame) }
        assertEquals(HopPhase.SPLASHED, game.phase)
        game.press()
        assertFalse(game.jumping)
        game.start(5L)
        assertEquals(HopPhase.PLAYING, game.phase)
        assertEquals(0f, game.distance, 0f)
        assertEquals(null, game.splashed)
    }

    /** Plays on until [kind] is the next thing, with the feet on the grass just short of it. */
    private fun meet(kind: HopKind, seed: Long = 3L): HopGame {
        val game = HopGame().apply { start(seed) }
        var t = 0f
        while (t < 200f && (game.next().kind != kind || game.jumping)) { play(game, frame, late = false); t += frame }
        assertEquals(kind, game.next().kind)
        return game
    }

    @Test
    fun aWidePondIsClearedByATapAndByAHeldLeap() {
        for (held in listOf(false, true)) {
            val game = meet(HopKind.POND)
            val pond = game.next()
            while (game.distance + game.speed * frame < pond.near - 0.01f) game.update(frame)
            game.press()
            if (!held) game.release()
            repeat(80) { game.update(frame) }
            assertEquals("held $held", HopPhase.PLAYING, game.phase)
            assertTrue("the middle is in the air either way", pond.heartAt > 0f)
        }
    }

    @Test
    fun aHeldPressMakesALongerHopOnlyUpToTheLeap() {
        val times = listOf(0.05f, 0.15f, 0.25f, 0.36f, 0.7f).map { press ->
            val game = HopGame().apply { start(9L) }
            game.press()
            var t = 0f
            while (game.jumping) {
                if (t >= press) game.release()
                game.update(1f / 240f)
                t += 1f / 240f
            }
            t
        }
        assertEquals(HopTrack.JUMP_SECONDS, times[0], 0.02f)
        assertEquals(HopTrack.JUMP_SECONDS, times[1], 0.03f)
        assertTrue(times[2] > times[1] + 0.08f)
        assertEquals(HopTrack.LEAP_SECONDS, times[3], 0.02f)
        assertEquals(HopTrack.LEAP_SECONDS, times[4], 0.02f)
    }

    @Test
    fun runningUnderABoughIsSafeAndCatchesItsLowHeart() {
        val game = meet(HopKind.BRANCH)
        val bough = game.next()
        while (game.distance < bough.far) game.update(frame)
        assertEquals(HopPhase.PLAYING, game.phase)
        assertTrue(bough.heartAt > 0f)
    }

    @Test
    fun hoppingIntoABoughEndsTheRunInTheAirAtAnyFrameRate() {
        val heights = listOf(1f / 120f, 1f / 60f, 1f / 30f, 0.05f).map { step ->
            val game = meet(HopKind.BRANCH)
            val bough = game.next()
            while (game.distance < bough.near) game.update(1f / 240f)
            game.press()
            game.release()
            repeat(20) { game.update(step) }
            assertEquals(HopPhase.SPLASHED, game.phase)
            assertSame(bough, game.splashed)
            game.fallFrom
        }
        for (h in heights) assertEquals(HopTrack.BOUGH, h, 0.01f)
    }

    @Test
    fun runningPastAStarIsSafeAndOnlyAHopCatchesIt() {
        for (hop in listOf(false, true)) {
            val game = meet(HopKind.STAR)
            val star = game.next()
            while (game.distance < star.d - game.reach() / 2f) game.update(frame)
            if (hop) { game.press(); game.release() }
            while (game.distance < star.far) game.update(frame)
            assertEquals(HopPhase.PLAYING, game.phase)
            assertEquals("hop $hop", hop, star.heartAt > 0f)
        }
    }

    @Test
    fun theSkyTurnsFromDayToSunsetToNight() {
        val game = HopGame().apply { start(3L) }
        play(game, 1f, late = false)
        assertEquals(0f, game.sky, 0f)
        while (game.hearts < HopTrack.SKY_EVERY) play(game, frame, late = false)
        assertTrue(game.sky < 0.1f)
        play(game, 5f, late = false)
        assertEquals(1f, game.sky, 0f)
        while (game.hearts < HopTrack.SKY_EVERY * 2) play(game, frame, late = false)
        play(game, 5f, late = false)
        assertEquals(2f, game.sky, 0f)
    }
}
