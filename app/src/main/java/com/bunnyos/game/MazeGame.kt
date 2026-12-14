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
        /** Tilt below this leaves the marble lying still. */
        const val TILT_REST = 0.7f
        /** How squarely a way must lead downhill to be taken. */
        const val TILT_FIT = 0.35f
        const val GRIP = 7f
        const val DRAG = 3.5f
        const val TOP_SPEED = 7f
        const val COAST = 1f
        /** How long a win is cheered before the next maze. */
        const val CELEBRATE = 2.6f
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
    /** How long each way is as drawn, so the marble keeps one pace on long curves and short ones. */
    var length: (MazeCell, MazeWay) -> Float = { _, _ -> 1f }
    private val doors = IntArray(SECTORS * RINGS)
    private val moves = ArrayDeque<MazeWay>()
    var progress = 0f
        private set
    val heading get() = moves.firstOrNull()
    /** Seconds since the marble reached the middle. */
    val celebrated get() = CELEBRATE - rest
    private var rest = 0f
    private var rolling = false
    private var speed = 0f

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
        rolling = false
        speed = 0f
    }

    /** A tap can cover a whole unobstructed arc or spoke. Never steer around a corner for the player. */
    fun rollTo(target: MazeCell): Boolean {
        if (rolling) {
            moves.clear()
            progress = 0f
            speed = 0f
            rolling = false
        }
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
     * Roll under gravity's pull across the screen: [x] right and [y] down in m/s², measured from how
     * the watch was held at the start. The marble keeps to the open ways, gathers speed the steeper
     * the tilt, carries it through a junction and can roll back. [direction] is where a way points
     * on screen, part way along it. True when the marble moved.
     */
    fun roll(dt: Float, x: Float, y: Float, direction: (MazeCell, MazeWay, Float) -> Pair<Float, Float>): Boolean {
        if (phase != MazePhase.SOLVING || (moves.isNotEmpty() && !rolling)) return false
        val raw = hypot(x, y)
        val pull = (raw - TILT_REST).coerceAtLeast(0f)
        fun fit(way: MazeWay, at: Float): Float {
            val (dx, dy) = direction(cell, way, at)
            val length = hypot(dx, dy)
            return if (length == 0f || raw == 0f) 0f else (x * dx + y * dy) / (raw * length)
        }
        fun downhill() = MazeWay.entries.filter { open(cell, it) }
            .map { it to fit(it, 0f) }.filter { it.second > TILT_FIT }.maxByOrNull { it.second }?.first

        if (moves.isEmpty()) {
            if (pull == 0f) return false
            moves.addLast(downhill() ?: return false)
            rolling = true
            progress = 0f
            speed = 0f
        }
        val way = moves.first()
        speed += (fit(way, progress) * pull * GRIP - speed * DRAG) * dt
        speed = speed.coerceIn(-TOP_SPEED, TOP_SPEED)
        val before = progress
        val long = length(cell, way)
        progress += speed * dt / long
        if (progress >= 1f) {
            // what is left over, as a distance, carries into the next way
            val over = (progress - 1f) * long
            arrive(moves.removeFirst())
            progress = 0f
            if (phase != MazePhase.SOLVING) return true
            // on into the downhill way, or straight ahead while there is still speed in it
            val next = (if (pull > 0f) downhill() else null)
                ?: way.takeIf { open(cell, it) && speed > COAST && fit(it, 0f) > -0.1f }
            if (next == null) speed = 0f
            else {
                if (next == way.opposite) speed = 0f
                moves.addLast(next)
                progress = (over / length(cell, next)).coerceAtMost(0.9f)
            }
        } else if (progress <= 0f && speed <= 0f) {
            // rolled back to where this way began
            moves.clear()
            progress = 0f
            val back = way.opposite
            if (open(cell, back) && speed < -COAST) {
                moves.addLast(back)
                speed = -speed
            } else {
                speed = 0f
            }
        }
        return abs(progress - before) > 0.001f
    }

    private fun arrive(way: MazeWay) {
        cell = cell.neighbor(way)
        if (trail.size >= 2 && cell == trail[trail.lastIndex - 1]) trail.removeAt(trail.lastIndex)
        else trail.add(cell)
        if (cell == center) {
            solved++
            phase = MazePhase.ARRIVED
            rest = CELEBRATE
            moves.clear()
            speed = 0f
        }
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
        if (moves.isEmpty() || rolling) return
        progress += dt / 0.18f
        while (progress >= 1f && moves.isNotEmpty()) {
            val way = moves.removeFirst()
            progress -= 1f
            arrive(way)
        }
        if (moves.isEmpty()) progress = 0f
    }
}
