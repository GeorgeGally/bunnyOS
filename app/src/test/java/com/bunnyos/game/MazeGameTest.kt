package com.bunnyos.game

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
            assertEquals(30, parents.size)
            assertEquals(58, directedEdges)
            val route = generateSequence(MazeGame.gate) { parents[it] }.toList().asReversed().drop(1)
            for (cell in route + MazeGame.center) {
                assertTrue(g.rollTo(cell))
                g.update(0.2f)
                assertEquals(cell, g.cell)
            }
            assertEquals(1, g.solved)
            assertEquals(MazePhase.ARRIVED, g.phase)
            g.update(1f)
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
        assertTrue(g.rollTo(MazeCell(7, 2)))
        assertFalse(g.rollTo(MazeCell(6, 2)))
        g.update(0.4f)
        assertEquals(listOf(MazeCell(5, 2), MazeCell(6, 2), MazeCell(7, 2)), g.trail)
        assertTrue(g.rollTo(MazeGame.startCell))
        g.update(0.4f)
        assertEquals(listOf(MazeGame.startCell), g.trail)
        assertFalse(g.rollTo(MazeCell(4, 1)))
        assertFalse(g.rollTo(g.cell.neighbor(MazeWay.CCW)))
    }

    @Test
    fun touchMatchesEveryRenderedLaneIncludingTwelveOClock() {
        for (sector in 0 until MazeGame.SECTORS) for (ring in 0 until MazeGame.RINGS) {
            val r = MazeDial.radius(ring.toFloat(), MazeDial.HUB)
            assertEquals(MazeCell(sector, ring), MazeDial.hit(MazeDial.x(sector.toFloat(), r), MazeDial.y(sector.toFloat(), r)))
        }
        assertEquals(MazeGame.center, MazeDial.hit(200f, 200f))
        assertNull(MazeDial.hit(0f, 0f))
    }
}
