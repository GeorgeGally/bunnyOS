package com.bunnyos.game

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random

internal enum class MazePhase { HOME, SOLVING, ARRIVED }

internal enum class MazeWay(val turn: Int, val radial: Int) {
    IN(0, -1), CW(1, 0), OUT(0, 1), CCW(-1, 0);

    val opposite get() = entries[(ordinal + 2) % 4]
}

internal data class MazeCell(val sector: Int, val ring: Int) {
    fun neighbor(way: MazeWay) =
        MazeCell((sector + way.turn).mod(MazeGame.SECTORS), ring + way.radial)
}

internal class MazeGame {
    companion object {
        const val SECTORS = 10
        const val RINGS = 2
        val startCell = MazeCell(SECTORS / 2, RINGS - 1)
        val gate = MazeCell(0, 0)
        val center = MazeCell(0, -1)
        const val TILT_REST = 1.1f
        const val TILT_FIT = 0.45f
    }

    var phase = MazePhase.HOME
        private set
    var seed = 17L
        private set
    var solved = 0
        private set
    var cell = startCell
        private set
    val trail = mutableListOf(startCell)
    private val doors = IntArray(SECTORS * RINGS)
    private val moves = ArrayDeque<MazeWay>()
    var progress = 0f
        private set
    val heading get() = moves.firstOrNull()
    private var rest = 0f

    init { build(seed) }

    fun home() {
        build(17L)
        phase = MazePhase.HOME
    }

    fun start(newSeed: Long = System.nanoTime()) {
        solved = 0
        build(newSeed)
        phase = MazePhase.SOLVING
    }

    private fun index(c: MazeCell) = c.ring * SECTORS + c.sector
    fun open(c: MazeCell, way: MazeWay) = doors[index(c)] and (1 shl way.ordinal) != 0

    private fun unlock(c: MazeCell, way: MazeWay) {
        doors[index(c)] = doors[index(c)] or (1 shl way.ordinal)
    }

    private fun build(newSeed: Long) {
        seed = newSeed
        doors.fill(0)
        val random = Random(seed)
        // Three spaced crossings leave long cream arcs between the two lanes.
        val offset = random.nextInt(SECTORS)
        val crossings = (0 until 3).map { (offset + it * SECTORS / 3).mod(SECTORS) }
        val visited = mutableSetOf(startCell)
        val stack = ArrayDeque(listOf(startCell))
        while (stack.isNotEmpty()) {
            val current = stack.last()
            val options = MazeWay.entries.filter {
                val next = current.neighbor(it)
                next.ring in 0 until RINGS && next !in visited && (it.radial == 0 || current.sector in crossings)
            }
            if (options.isEmpty()) {
                stack.removeLast()
            } else {
                val way = options.random(random)
                val next = current.neighbor(way)
                unlock(current, way)
                unlock(next, way.opposite)
                visited.add(next)
                stack.addLast(next)
            }
        }
        unlock(gate, MazeWay.IN)
        cell = startCell
        trail.clear()
        trail.add(cell)
        moves.clear()
        progress = 0f
    }

    /** A tap can cover a whole unobstructed arc or spoke. Never steer around a corner for the player. */
    fun rollTo(target: MazeCell): Boolean {
        if (phase != MazePhase.SOLVING || moves.isNotEmpty() || target == cell) return false
        val way: MazeWay
        val steps: Int
        if (target.ring == cell.ring) {
            val clockwise = (target.sector - cell.sector).mod(SECTORS)
            way = when {
                clockwise < SECTORS / 2 -> MazeWay.CW
                clockwise > SECTORS / 2 -> MazeWay.CCW
                clear(MazeWay.CW, clockwise) -> MazeWay.CW
                else -> MazeWay.CCW
            }
            steps = minOf(clockwise, SECTORS - clockwise)
        } else {
            if (target.sector != cell.sector) return false
            way = if (target.ring < cell.ring) MazeWay.IN else MazeWay.OUT
            steps = abs(target.ring - cell.ring)
        }
        if (!clear(way, steps)) return false
        repeat(steps) { moves.addLast(way) }
        return true
    }

    private fun clear(way: MazeWay, steps: Int): Boolean {
        var cursor = cell
        repeat(steps) {
            if (!open(cursor, way)) return false
            cursor = cursor.neighbor(way)
        }
        return true
    }

    /**
     * Gravity's pull across the screen, in m/s² (x to the right, y down), measured from how the
     * watch was held at the start. The marble takes the open way that leads most nearly downhill,
     * one cell at a time; [directions] is where each way points on screen. Flat enough, it rests.
     */
    fun tilt(x: Float, y: Float, directions: (MazeWay) -> Pair<Float, Float>): Boolean {
        if (phase != MazePhase.SOLVING || moves.isNotEmpty()) return false
        val pull = hypot(x, y)
        if (pull < TILT_REST) return false
        var best: MazeWay? = null
        var bestFit = TILT_FIT
        for (way in MazeWay.entries) {
            if (!open(cell, way)) continue
            val (dx, dy) = directions(way)
            val length = hypot(dx, dy)
            if (length == 0f) continue
            val fit = (x * dx + y * dy) / (pull * length)
            if (fit > bestFit) { best = way; bestFit = fit }
        }
        moves.addLast(best ?: return false)
        return true
    }

    fun update(dt: Float) {
        if (phase == MazePhase.ARRIVED) {
            rest -= dt
            if (rest <= 0f) {
                build(seed + 1)
                phase = MazePhase.SOLVING
            }
            return
        }
        if (moves.isEmpty()) return
        progress += dt / 0.18f
        while (progress >= 1f && moves.isNotEmpty()) {
            cell = cell.neighbor(moves.removeFirst())
            progress -= 1f
            if (trail.size >= 2 && cell == trail[trail.lastIndex - 1]) trail.removeAt(trail.lastIndex)
            else trail.add(cell)
            if (cell == center) {
                solved++
                phase = MazePhase.ARRIVED
                rest = 0.8f
            }
        }
        if (moves.isEmpty()) progress = 0f
    }
}
