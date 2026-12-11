package com.bunnyos.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MazeGameTest {
    private fun open(walls: IntArray, cols: Int, rows: Int, cx: Int, cy: Int, bit: Int) = walls[cy * cols + cx] and bit == 0

    @Test
    fun everyCellIsReachedAndTheMazeIsAcyclic() {
        for (seed in 0L..9L) {
            val g = MazeGame()
            g.start(seed)
            var open = 0
            for (cy in 0 until g.rows) for (cx in 0 until g.cols) {
                if (open(g.walls, g.cols, g.rows, cx, cy, Wall.N) && cy > 0) open++
                if (open(g.walls, g.cols, g.rows, cx, cy, Wall.W) && cx > 0) open++
            }
            assertEquals("seed $seed openings", g.cols * g.rows - 1, open)
            val seen = BooleanArray(g.cols * g.rows)
            val queue = ArrayDeque<Int>()
            queue.add((g.rows - 1) * g.cols)
            seen[(g.rows - 1) * g.cols] = true
            var reached = 1
            while (queue.isNotEmpty()) {
                val i = queue.removeFirst()
                val cx = i % g.cols
                val cy = i / g.cols
                val moves = listOf(Triple(0, -1, Wall.N), Triple(1, 0, Wall.E), Triple(0, 1, Wall.S), Triple(-1, 0, Wall.W))
                for ((dx, dy, bit) in moves) {
                    val nx = cx + dx
                    val ny = cy + dy
                    if (nx !in 0 until g.cols || ny !in 0 until g.rows) continue
                    if (!open(g.walls, g.cols, g.rows, cx, cy, bit)) continue
                    val n = ny * g.cols + nx
                    if (!seen[n]) { seen[n] = true; reached++; queue.add(n) }
                }
            }
            assertEquals("seed $seed reachable", g.cols * g.rows, reached)
        }
    }

    @Test
    fun aClosedWallRefusesAStepAndAnOpenOneTakes() {
        val g = MazeGame()
        g.start(4L)
        for (cy in 0 until g.rows) for (cx in 0 until g.cols) {
            if (g.has(cx, cy, Wall.N)) continue
        }
        val startX = g.cellX
        val startY = g.cellY
        val blocked = (0 to -1).takeIf { g.has(g.cellX, g.cellY, Wall.N) }
        if (blocked != null) {
            assertFalse(g.step(0, -1))
            assertEquals(startX, g.cellX)
            assertEquals(startY, g.cellY)
        }
        val openNorth = !g.has(g.cellX, g.cellY, Wall.N)
        if (openNorth) assertTrue(g.step(0, -1))
    }
}
