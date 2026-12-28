package com.bunnyos.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class HopCourseTest {
    /** A long run in which every obstacle earns its heart. */
    private fun run(seed: Long, steps: Int = 160): List<Pair<Int, Obstacle>> {
        val course = HopCourse(Random(seed))
        val out = ArrayList<Pair<Int, Obstacle>>()
        repeat(steps) {
            val hearts = out.size
            for (obstacle in course.next(hearts)) out += hearts to obstacle
        }
        return out
    }

    @Test
    fun aFullLeapOverOneObstacleAlwaysLandsWithTimeBeforeTheNext() {
        for (seed in 1L..300L) for ((a, b) in run(seed).map { it.second }.zipWithNext()) {
            // the last moment to take off, the longest leap, at the fastest the Friend could be going
            val landing = a.near + HopCourse.cruise(b.near) * HopTrack.LEAP_SECONDS
            val breath = (b.near - landing) / HopCourse.cruise(b.near)
            assertTrue("seed $seed: $breath s between ${a.kind} at ${a.d} and ${b.kind}", breath >= HopCourse.BREATH - 1e-3f)
            assertTrue("seed $seed: ${a.kind} overlaps ${b.kind}", b.near > a.far)
        }
    }

    @Test
    fun everythingToJumpIsClearedByAPlainTapWithTimeToSpare() {
        // the captain: "theres 1 big puddle that we cant jump over - seems impossible" (the pond, which needed a held press)
        for (seed in 1L..300L) for ((_, o) in run(seed)) {
            if (o.kind == HopKind.BRANCH || o.kind == HopKind.STAR) continue
            // the slowest the run goes while crossing it, from the game's own pace
            val slowest = (0..20).minOf { HopCourse.pace(o.near + (o.far - o.near) * it / 20f) }
            // a tap's hop covers JUMP_SECONDS of running: the feet must leave before the near edge and land past the far one
            val window = HopTrack.JUMP_SECONDS - (o.far - o.near) / slowest
            assertTrue("seed $seed: ${o.kind} at ${o.d} is ${o.far - o.near} wide and leaves $window s", window >= 0.29f)
        }
    }

    @Test
    fun newKindsJoinOneAtATimeInOrderAndNeverEarly() {
        for (seed in 1L..300L) {
            val firsts = run(seed).distinctBy { it.second.kind }.filter { it.second.kind != HopKind.STAR }
            assertEquals("seed $seed", HopCourse.ORDER, firsts.map { it.second.kind })
            for ((hearts, o) in firsts) assertTrue("seed $seed: ${o.kind} at $hearts", hearts in o.kind.from..o.kind.from + 4)
        }
    }

    @Test
    fun theSameThingNeverComesTwiceRunningOnceThereIsAChoice() {
        for (seed in 1L..100L) {
            val met = run(seed).map { it.second }.dropWhile { it.kind == HopKind.PUDDLE }
            for ((a, b) in met.zipWithNext()) assertTrue("seed $seed: ${a.kind} twice", a.kind != b.kind || (a.pond != null && a.pond === b.pond))
        }
    }

    @Test
    fun starsAreOccasional() {
        val all = (1L..100L).flatMap { run(it) }
        val stars = all.filter { it.second.kind == HopKind.STAR }
        assertTrue(stars.all { it.first >= HopKind.STAR.from })
        assertTrue("${stars.size} of ${all.size}", stars.size in all.size / 20..all.size / 5)
    }

    @Test
    fun aRowOfSteppingStonesIsOnePondWithGapsInside() {
        val rows = (1L..50L).flatMap { run(it) }.map { it.second }.filter { it.kind == HopKind.STONES }.groupBy { it.pond!! }
        assertTrue(rows.isNotEmpty())
        for ((pond, gaps) in rows) {
            assertTrue(gaps.size in 2..3)
            assertEquals(pond.near, gaps.first().near, 1e-3f)
            assertEquals(pond.far, gaps.last().far, 1e-3f)
        }
    }

    @Test
    fun aRollingBallIsAtItsPlaceExactlyWhenTheFriendIs() {
        val ball = Obstacle(HopKind.BALL, 5f, 0.07f)
        assertTrue(ball.place(4f) > 5f)
        assertEquals(5f, ball.place(5f), 0f)
    }
}
