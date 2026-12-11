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
    const val PLAYER_Y = 0.63f
    /** Where the line starts: at the tails of the skis, behind him. */
    const val TRAIL_Y = 0.675f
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
    const val BEHIND = 0.55f
    const val METRES = 60f
    /** The trail drifts up the hill slower than the trees come down, so it reads as a long line. */
    const val TRAIL_DRIFT = 0.35f
    const val CRASH_SECONDS = 0.9f
}

/**
 * One downhill run, free of any Android type so it can be tested. The hill is an endless band of
 * rows of pines, each row leaving one gap wide enough to ski through; the run ends when a pine is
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
    private var lastGap = 0.5f
    private var homeT = 0f

    val score get() = (distance * SkiTuning.METRES).toInt()
    val homeTime get() = homeT

    // ------------------------------------------------------------------ controls

    fun start(newSeed: Long = System.nanoTime()) {
        seed = newSeed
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
        nextRowD = 0.95f
        lastGap = 0.5f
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
        x += (targetX - x) * min(1f, dt * 9f)
        x = x.coerceIn(SkiTuning.EDGE_L, SkiTuning.EDGE_R)
        lean = if (dt > 0f) ((x - before) / dt).coerceIn(-1.2f, 1.2f) else 0f

        trail.add(TrailPoint(x, SkiTuning.TRAIL_Y))
        driftTrail(dt)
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
        val dy = speed * SkiTuning.TRAIL_DRIFT * dt
        val it = trail.iterator()
        while (it.hasNext()) {
            val p = it.next()
            p.y += dy
            if (p.y > 1.15f) it.remove()
        }
    }

    private fun crash() {
        phase = SkiPhase.CRASHED
        crashT = 0f
        targetX = x
    }

    private fun spawnRow() {
        val i = rowIndex++
        val d = nextRowD
        val gapHalf = 0.13f + 0.05f * frac(StarGardenGame.mix(seed, i, 1))
        val lo = SkiTuning.EDGE_L - 0.02f + gapHalf
        val hi = SkiTuning.EDGE_R + 0.02f - gapHalf
        // the gate swings side to side, so standing still is not a way down the hill
        val swing = 0.17f + 0.20f * frac(StarGardenGame.mix(seed, i, 2))
        val gap = when {
            lastGap < 0.5f -> (lastGap + swing).coerceIn(lo, hi)
            else -> (lastGap - swing).coerceIn(lo, hi)
        }
        lastGap = gap
        val pines = 2 + (StarGardenGame.mix(seed, i, 3) % 2)
        val left = gap - gapHalf
        val right = gap + gapHalf
        var used = 0
        for (k in 0 until pines) {
            val r = StarGardenGame.mix(seed, i, 10 + k)
            val preferLeft = r % 2 == 0
            var z0 = if (preferLeft) 0.05f else right
            var z1 = if (preferLeft) left else 0.95f
            if (z1 - z0 < 0.07f) {
                z0 = if (preferLeft) right else 0.05f
                z1 = if (preferLeft) 0.95f else left
            }
            if (z1 - z0 < 0.07f) continue
            val x = z0 + (z1 - z0) * frac(StarGardenGame.mix(seed, i, 20 + k))
            val size = 0.88f + 0.24f * frac(StarGardenGame.mix(seed, i, 30 + k))
            trees.add(SkiTree(x, d, size))
            used++
        }
        if (used == 0) trees.add(SkiTree(if (gap < 0.5f) 0.92f else 0.08f, d, 1f))
        nextRowD += 0.34f + 0.10f * frac(StarGardenGame.mix(seed, i, 4))
    }

    companion object {
        /** A stable 0..1 from a mixed integer, so a saved seed replays the same hill. */
        fun frac(mixed: Int) = (mixed % 1000) / 1000f
    }
}
