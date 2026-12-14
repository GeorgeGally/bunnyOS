package com.bunnyos.game

import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.*
import org.junit.Test

class MazeGameTest {
    @Test
    fun everyGeneratedBoardConnectsAllCellsAndHasOneDoorIntoTheHub() {
        val g = MazeGame()
        for (seed in 0L..49L) {
            g.start(seed)
            val parents = mutableMapOf<MazeCell, MazeCell?>()
            parents[g.cell] = null
            val queue = ArrayDeque(listOf(g.cell))
            var directedEdges = 0
            while (queue.isNotEmpty()) {
                val cell = queue.removeFirst()
                for (way in MazeWay.entries) {
                    if (!g.open(cell, way)) continue
                    val next = cell.neighbor(way)
                    if (next == MazeGame.center) {
                        assertEquals(MazeGame.gate, cell)
                        continue
                    }
                    assertTrue(next.ring in 0 until MazeGame.RINGS)
                    assertTrue(g.open(next, way.opposite))
                    directedEdges++
                    if (next !in parents) {
                        parents[next] = cell
                        queue.addLast(next)
                    }
                }
            }
            assertEquals(20, parents.size)
            assertEquals(38, directedEdges)
            val route = generateSequence(MazeGame.gate) { parents[it] }.toList().asReversed().drop(1)
            for (cell in route + MazeGame.center) {
                assertTrue(g.rollTo(cell))
                g.update(0.2f)
                assertEquals(cell, g.cell)
            }
            assertEquals(1, g.solved)
            assertEquals(MazePhase.ARRIVED, g.phase)
            g.update(1f)
            assertEquals("the win is still being cheered", MazePhase.ARRIVED, g.phase)
            g.update(MazeGame.CELEBRATE)
            assertEquals(MazePhase.SOLVING, g.phase)
            assertEquals(MazeGame.startCell, g.cell)
            assertEquals(seed + 1, g.seed)
            assertEquals(1, g.solved)
        }
    }

    @Test
    fun tapFartherAlongAClearArcAndRetraceIt() {
        val g = MazeGame()
        val seed = (0L..100L).first {
            g.start(it)
            g.open(g.cell, MazeWay.CW) && g.open(g.cell.neighbor(MazeWay.CW), MazeWay.CW)
        }
        g.start(seed)
        assertTrue(g.rollTo(MazeCell(7, 1)))
        assertFalse(g.rollTo(MazeCell(6, 1)))
        g.update(0.4f)
        assertEquals(listOf(MazeCell(5, 1), MazeCell(6, 1), MazeCell(7, 1)), g.trail)
        assertTrue(g.rollTo(MazeGame.startCell))
        g.update(0.4f)
        assertEquals(listOf(MazeGame.startCell), g.trail)
        assertFalse(g.rollTo(MazeCell(4, 0)))
        assertFalse(g.rollTo(g.cell.neighbor(MazeWay.CCW)))
    }

    @Test
    fun touchMatchesEveryRenderedLaneIncludingTwelveOClock() {
        for (sector in 0 until MazeGame.SECTORS) for (ring in 0 until MazeGame.RINGS) {
            val r = MazeDial.radius(ring.toFloat(), MazeDial.HUB)
            val x = MazeDial.x(sector.toFloat(), r)
            val y = MazeDial.y(sector.toFloat(), r)
            assertEquals(MazeCell(sector, ring), MazeDial.hit(x, y))
        }
        assertEquals(MazeGame.center, MazeDial.hit(200f, 200f))
        assertNull(MazeDial.hit(0f, 0f))
    }

    @Test fun aSteeperTiltRollsFartherAndLevelRests() {
        fun travelled(pull: Float): Float {
            val game = MazeGame()
            game.start(11L)
            val open = MazeWay.entries.first { game.open(game.cell, it) }
            game.roll(0.02f, 0f, pull) { _, way, _ -> if (way == open) 0f to 1f else 0f to -1f }
            repeat(5) { game.roll(0.02f, 0f, pull) { _, way, _ -> if (way == open) 0f to 1f else 0f to -1f } }
            return game.progress
        }
        assertEquals(0f, travelled(0.3f), 0f)
        assertTrue(travelled(4f) > travelled(1.5f))
    }

    @Test fun tiltingBackRollsTheMarbleBack() {
        val game = MazeGame()
        game.start(11L)
        val from = game.cell
        val open = MazeWay.entries.first { game.open(from, it) }
        val direction = { _: MazeCell, way: MazeWay, _: Float -> if (way == open) 0f to 1f else 1f to 0f }
        repeat(6) { game.roll(0.02f, 0f, 3f, direction) }
        val out = game.progress
        repeat(10) { game.roll(0.02f, 0f, -3f, direction) }
        assertTrue(game.progress < out)
        assertEquals(from, game.cell)
    }
}
