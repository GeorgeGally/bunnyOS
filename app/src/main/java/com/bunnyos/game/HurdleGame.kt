package com.bunnyos.game

import kotlin.math.exp
import kotlin.math.sin

internal enum class HurdlePhase { HOME, PLAYING, CRASHED }

internal object HurdleTrack {
    const val PLAYER_Y = 0.72f
    const val LANES = 4
    const val LANE_W = 0.175f
    const val LINE = 0.0022f
    const val JUMP_SECONDS = 0.52f
    /** How close the hurdle has to be for a tap to be a leap rather than a stumble. */
    const val REACH = 0.22f
    const val CLEAR_HEIGHT = 0.45f
}

/** One hurdle standing on the track, [d] screen-widths from the start. */
internal class Hurdle(val d: Float, val lane: Int)

/**
 * One race over the hurdles: the runner holds the middle lane, the hurdles come at him, and a tap
 * lifts him over the one in reach. A hurdle that reaches him while he is down ends the race.
 */
internal class HurdleGame {
    var phase = HurdlePhase.HOME; private set
    var seed = 0L; private set
    var distance = 0f; private set
    var speed = 0.46f; private set
    var jumpT = -1f; private set
    var crashT = 0f; private set
    var cleared = 0; private set
    val hurdles = ArrayList<Hurdle>()

    private var nextHurdle = 0f
    private var random = kotlin.random.Random(seed)

    val jumping get() = jumpT >= 0f
    /** 0 on the track, 1 at the top of the leap. */
    val height get() = if (jumpT < 0f) 0f else sin(kotlin.math.PI.toFloat() * (jumpT / HurdleTrack.JUMP_SECONDS).coerceIn(0f, 1f))
    val score get() = cleared

    fun laneCentre(lane: Int) = 0.5f + (lane - (HurdleTrack.LANES - 1) / 2f) * HurdleTrack.LANE_W
    val playerLane get() = (HurdleTrack.LANES - 1) / 2

    fun home() {
        phase = HurdlePhase.HOME
        hurdles.clear()
    }

    fun start(runSeed: Long = System.nanoTime()) {
        seed = runSeed
        random = kotlin.random.Random(runSeed)
        phase = HurdlePhase.PLAYING
        distance = 0f
        speed = 0.46f
        jumpT = -1f
        crashT = 0f
        cleared = 0
        hurdles.clear()
        nextHurdle = 0.95f
        fill()
    }

    /** A tap: leap if a hurdle is within reach, otherwise nothing happens. */
    fun tap() {
        if (phase != HurdlePhase.PLAYING || jumping) return
        jumpT = 0f
    }

    fun update(elapsed: Float) {
        val dt = elapsed.coerceIn(0f, 0.05f)
        if (phase == HurdlePhase.CRASHED) {
            crashT += dt
            return
        }
        if (phase != HurdlePhase.PLAYING || dt == 0f) return

        speed = 0.46f + 0.78f * (1f - exp(-distance / 14f))
        distance += speed * dt
        if (jumping) {
            jumpT += dt
            if (jumpT >= HurdleTrack.JUMP_SECONDS) jumpT = -1f
        }
        hurdles.removeAll { it.d < distance - 0.3f }
        fill()
        for (h in hurdles) {
            if (kotlin.math.abs(h.d - distance) < 0.02f && h.lane == playerLane) {
                if (height < HurdleTrack.CLEAR_HEIGHT) {
                    phase = HurdlePhase.CRASHED
                    return
                }
                cleared++
            }
        }
    }

    private fun fill() {
        while (nextHurdle < distance + 1.1f) {
            hurdles.add(Hurdle(nextHurdle, playerLane))
            // the gap is a steady beat, tightening a little as the race goes on
            val beat = 0.92f - 0.30f * (distance / (distance + 18f))
            nextHurdle += speed * beat
            if (random.nextFloat() < 0.001f) nextHurdle += 0f
        }
    }
}
