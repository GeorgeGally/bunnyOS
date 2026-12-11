package com.bunnyos.game

import kotlin.math.abs
import kotlin.random.Random

internal enum class MazePhase { HOME, SOLVING }

/** A wall bit on each side of a cell. */
internal object Wall {
    const val N = 1
    const val E = 2
    const val S = 4
    const val W = 8
    const val ALL = N or E or S or W
}

/**
 * A little maze: cells with walls, one path drawn as the walker goes, and a way out at the top.
 * Moves are one cell at a time and the walker slides between cell centres.
 */
internal class MazeGame(val cols: Int = 5, val rows: Int = 7) {
    var seed = System.nanoTime(); private set
    var phase = MazePhase.HOME; private set
    val walls = IntArray(cols * rows) { Wall.ALL }
    var solved = 0; private set
    var cellX = 0; private set
    var cellY = rows - 1; private set
    /** Animated position in cell units. */
    var x = 0f; private set
    var y = 0f; private set
    val trail = ArrayList<FloatArray>()

    private var fromX = 0f
    private var fromY = 0f
    private var moveT = -1f
    private var random = Random(seed)

    val moving get() = moveT >= 0f
    val cellSize get() = 1f

    fun home() {
        build(seed)
        phase = MazePhase.HOME
    }

    fun start(newSeed: Long = System.nanoTime()) {
        seed = newSeed
        random = Random(newSeed)
        phase = MazePhase.SOLVING
        solved = 0
        build(newSeed)
    }

    /** The next maze, keeping the count of the ones already walked. */
    fun next() = build(seed + 1)

    private fun build(withSeed: Long) {
        seed = withSeed
        random = Random(withSeed)
        walls.fill(Wall.ALL)
        carve()
        cellX = 0
        cellY = rows - 1
        x = 0f
        y = (rows - 1).toFloat()
        fromX = x
        fromY = y
        moveT = -1f
        trail.clear()
        trail.add(floatArrayOf(x, y))
    }

    private fun idx(cx: Int, cy: Int) = cy * cols + cx

    private fun carve() {
        val seen = BooleanArray(cols * rows)
        val stack = ArrayList<Int>()
        var cx = 0
        var cy = rows - 1
        seen[idx(cx, cy)] = true
        stack.add(idx(cx, cy))
        while (stack.isNotEmpty()) {
            val options = ArrayList<Pair<Int, Int>>()
            if (cy > 0 && !seen[idx(cx, cy - 1)]) options.add(0 to -1)
            if (cx < cols - 1 && !seen[idx(cx + 1, cy)]) options.add(1 to 0)
            if (cy < rows - 1 && !seen[idx(cx, cy + 1)]) options.add(0 to 1)
            if (cx > 0 && !seen[idx(cx - 1, cy)]) options.add(-1 to 0)
            if (options.isEmpty()) {
                val back = stack.removeAt(stack.size - 1)
                cx = back % cols
                cy = back / cols
                continue
            }
            val (dx, dy) = options[random.nextInt(options.size)]
            val nx = cx + dx
            val ny = cy + dy
            when {
                dy == -1 -> { walls[idx(cx, cy)] = walls[idx(cx, cy)] and Wall.N.inv(); walls[idx(nx, ny)] = walls[idx(nx, ny)] and Wall.S.inv() }
                dy == 1 -> { walls[idx(cx, cy)] = walls[idx(cx, cy)] and Wall.S.inv(); walls[idx(nx, ny)] = walls[idx(nx, ny)] and Wall.N.inv() }
                dx == 1 -> { walls[idx(cx, cy)] = walls[idx(cx, cy)] and Wall.E.inv(); walls[idx(nx, ny)] = walls[idx(nx, ny)] and Wall.W.inv() }
                else -> { walls[idx(cx, cy)] = walls[idx(cx, cy)] and Wall.W.inv(); walls[idx(nx, ny)] = walls[idx(nx, ny)] and Wall.E.inv() }
            }
            seen[idx(nx, ny)] = true
            stack.add(idx(nx, ny))
            cx = nx
            cy = ny
        }
        // the way out, through the top of the maze
        walls[idx(cols / 2, 0)] = walls[idx(cols / 2, 0)] and Wall.N.inv()
    }

    fun has(cx: Int, cy: Int, wall: Int) = walls[idx(cx, cy)] and wall != 0

    /** Slide one cell if the way is open. Returns true if the walker set off. */
    fun step(dx: Int, dy: Int): Boolean {
        if (moving) return false
        val nx = cellX + dx
        val ny = cellY + dy
        if (nx < 0 || nx >= cols || ny < 0 || ny >= rows) {
            // walking off the top through the opening is the win
            if (dy < 0 && cellY == 0 && cellX == cols / 2) {
                solved++
                build(seed + 1)
                return true
            }
            return false
        }
        if (has(cellX, cellY, sideOf(dx, dy))) return false
        fromX = x
        fromY = y
        cellX = nx
        cellY = ny
        moveT = 0f
        return true
    }

    private fun sideOf(dx: Int, dy: Int) = when {
        dy < 0 -> Wall.N
        dy > 0 -> Wall.S
        dx > 0 -> Wall.E
        else -> Wall.W
    }

    fun update(dt: Float) {
        if (moveT < 0f) return
        moveT += dt / 0.16f
        if (moveT >= 1f) {
            moveT = -1f
            x = cellX.toFloat()
            y = cellY.toFloat()
            fromX = x
            fromY = y
            trail.add(floatArrayOf(x, y))
            return
        }
        val t = moveT
        val e = 1f - (1f - t) * (1f - t)
        x = fromX + (cellX - fromX) * e
        y = fromY + (cellY - fromY) * e
    }

    /** Where the walker is now, including the cell he is sliding into. */
    fun headX() = if (moving) x else cellX.toFloat()
    fun headY() = if (moving) y else cellY.toFloat()

    fun unvisitedNeighbour(dx: Int, dy: Int): Boolean {
        val nx = cellX + dx
        val ny = cellY + dy
        return nx in 0 until cols && ny in 0 until rows && !has(cellX, cellY, sideOf(dx, dy))
    }

    fun wallCount() = walls.count { it != 0 }

    fun isOpen(cx: Int, cy: Int, wall: Int) = !has(cx, cy, wall)

    fun overview(): String = buildString {
        append("maze $cols x $rows at ($cellX,$cellY) solved=$solved ")
        append("trail=${trail.size} walls=${wallCount()} ")
        append("abs=${abs(headX()) + abs(headY())}")
    }
}
