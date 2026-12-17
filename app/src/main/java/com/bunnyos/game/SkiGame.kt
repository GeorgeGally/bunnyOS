package com.bunnyos.game

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min

enum class SkiPhase { HOME, PLAYING, CRASHED }

/** One pine on the slope: [d] is how far down the hill it stands, so it scrolls by itself. */
class SkiTree(val x: Float, val d: Float, val size: Float)

/** A point of the line the skier leaves in the snow, kept in screen space as it drifts up the hill. */
class TrailPoint(val x: Float, var y: Float)

/**
 * The numbers that define the downhill. Positions are fractions of the screen edge: the skier keeps
 * one height while the trees come at him, and the trail streams away up the hill behind him.
 */
object SkiTuning {
    const val PLAYER_Y = 0.53f
    /** Where the line starts: at the skier, running away up the hill behind him. */
    const val TRAIL_Y = PLAYER_Y
    const val EDGE_L = 0.11f
    const val EDGE_R = 0.89f
    const val MIN_SPEED = 0.34f
    const val MAX_SPEED = 0.92f
    /** How far he travels before the hill is most of the way to its top speed. */
    const val RAMP = 16f
    /** Half the width of the skier's skis, and the hill-distance within which a tree is hit. */
    const val HIT_X = 0.05f
    const val HIT_D = 0.05f
    const val AHEAD = 0.85f
    const val BEHIND = 0.64f
    const val METRES = 60f
    const val CRASH_SECONDS = 0.9f
}

/**
 * One downhill run, free of any Android type so it can be tested. The hill is a staggered stand of
 * pines with open snow on either side; the run ends when a pine is
 * hit, and the score is the distance covered.
 */
class SkiGame(var seed: Long = System.nanoTime()) {
    var phase = SkiPhase.HOME; private set
    var distance = 0f; private set
    var speed = 0f; private set
    var x = 0.5f; private set
    var targetX = 0.5f; private set
    var lean = 0f; private set
    var crashT = 0f; private set
    val trees = ArrayList<SkiTree>()
    val trail = ArrayList<TrailPoint>()
    /** Debug only: stages a long screenshot run without ending it. */
    var godMode = false

    private var rowIndex = 0
    private var nextRowD = 0f
    private var homeT = 0f

    val score get() = (distance * SkiTuning.METRES).toInt()
    val homeTime get() = homeT

    // ------------------------------------------------------------------ controls

    fun start(newSeed: Long = System.nanoTime()) {
        seed = newSeed
        godMode = false
        phase = SkiPhase.PLAYING
        distance = 0f
        speed = SkiTuning.MIN_SPEED
        x = 0.5f
        targetX = 0.5f
        lean = 0f
        crashT = 0f
        trees.clear()
        trail.clear()
        rowIndex = 0
        nextRowD = 0.29f
        while (nextRowD < SkiTuning.AHEAD + 0.5f) spawnRow()
    }

    fun goHome() {
        phase = SkiPhase.HOME
        trees.clear()
        trail.clear()
    }

    /** A finger at screen fraction [at]: the skier heads for it. */
    fun steerTo(at: Float) {
        if (phase != SkiPhase.PLAYING) return
        targetX = at.coerceIn(SkiTuning.EDGE_L, SkiTuning.EDGE_R)
    }

    /** One crown detent: a nudge to the side, never a jump. */
    fun nudge(dir: Int) {
        if (phase != SkiPhase.PLAYING) return
        targetX = (targetX + dir * 0.06f).coerceIn(SkiTuning.EDGE_L, SkiTuning.EDGE_R)
    }

    /** A sideways lean of the watch, held for [dt] seconds. */
    fun tilt(pull: Float, dt: Float) = steerTo(targetX + tiltSteer(pull, dt))

    // ------------------------------------------------------------------ simulation

    fun update(rawDt: Float) {
        val dt = rawDt.coerceIn(0f, 0.05f)
        when (phase) {
            SkiPhase.PLAYING -> step(dt)
            SkiPhase.CRASHED -> {
                crashT += dt
                speed = (speed - dt * 0.8f).coerceAtLeast(0f)
                driftTrail(dt)
            }
            SkiPhase.HOME -> homeT += dt
        }
    }

    private fun step(dt: Float) {
        speed = SkiTuning.MIN_SPEED + (SkiTuning.MAX_SPEED - SkiTuning.MIN_SPEED) * (1f - exp(-distance / SkiTuning.RAMP))
        distance += speed * dt

        val before = x
        x += (targetX - x) * min(1f, dt * 5f)
        x = x.coerceIn(SkiTuning.EDGE_L, SkiTuning.EDGE_R)
        lean = if (dt > 0f) ((x - before) / dt).coerceIn(-1.2f, 1.2f) else 0f

        driftTrail(dt)
        trail.add(TrailPoint(x, SkiTuning.TRAIL_Y))
        while (trail.size > 420) trail.removeAt(0)

        while (nextRowD < distance + SkiTuning.AHEAD) spawnRow()
        trees.removeAll { it.d < distance - SkiTuning.BEHIND }

        if (!godMode) for (t in trees) {
            if (abs(t.d - distance) < SkiTuning.HIT_D && abs(t.x - x) < SkiTuning.HIT_X + (t.size - 1f) * 0.01f) {
                crash()
                return
            }
        }
    }

    private fun driftTrail(dt: Float) {
        val dy = speed * dt
        val it = trail.iterator()
        while (it.hasNext()) {
            val p = it.next()
            p.y -= dy
            if (p.y < -0.12f) it.remove()
        }
    }

    private fun crash() {
        phase = SkiPhase.CRASHED
        crashT = 0f
        targetX = x
    }

    private fun spawnRow() {
        val i = rowIndex++
        // Each trio covers the slope, with a seeded offset and spacing within its lane.
        val rotation = mix(seed, 0, 7) % 3
        val lane = (i + rotation) % 3
        val x = 0.12f + lane * 0.30f + 0.16f * frac(mix(seed, i, 20))
        val size = 0.89f + 0.23f * frac(mix(seed, i, 30))
        trees.add(SkiTree(x, nextRowD, size))
        nextRowD += 0.205f + 0.085f * frac(mix(seed, i, 4))
    }

    companion object {
        /** A small stateless hash (splitmix64) so the n-th row never depends on the ones before it. */
        private fun mix(seed: Long, index: Int, salt: Int): Int {
            var z = seed + (index * 4 + salt) * -0x61c8864680b583ebL
            z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
            z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
            z = z xor (z ushr 31)
            return (z ushr 33).toInt()
        }

        /** A stable 0..1 from a mixed integer, so a saved seed replays the same hill. */
        fun frac(mixed: Int) = (mixed % 1000) / 1000f
    }
}
