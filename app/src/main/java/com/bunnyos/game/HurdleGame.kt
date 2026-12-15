package com.bunnyos.game

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

internal enum class HurdlePhase { HOME, PLAYING, CRASHED }

internal object HurdleTrack {
    const val PLAYER_Y = 0.68f
    const val LANES = 5
    const val LANE_W = 0.2f
    /** Sprite and bar scale against the lane width the art was first drawn for. */
    const val ART_SCALE = LANE_W / 0.135f
    const val JUMP_SECONDS = 0.52f
    const val CLEAR_HEIGHT = 0.45f
    const val TAKEOFF_SECONDS = JUMP_SECONDS * 0.5f
    fun laneCentre(lane: Int) = 0.5f + (lane - LANES / 2) * LANE_W
}

internal class Hurdle(val d: Float)

/** The bar crosses the runner at distance d. Judge the leap at that instant, once per bar. */
internal class HurdleGame {
    var phase = HurdlePhase.HOME
        private set
    var distance = 0f
        private set
    var speed = START_SPEED
        private set
    var jumpT = -1f
        private set
    var crashT = 0f
        private set
    var cleared = 0
        private set
    val hurdles = ArrayList<Hurdle>()

    private var nextHurdle = 0f
    private var random: Random = Random.Default

    val jumping get() = jumpT >= 0f
    val height get() = heightAt(jumpT)

    fun home() {
        phase = HurdlePhase.HOME
        hurdles.clear()
    }

    fun start(runSeed: Long = System.nanoTime()) {
        random = Random(runSeed)
        phase = HurdlePhase.PLAYING
        distance = 0f
        speed = START_SPEED
        jumpT = -1f
        crashT = 0f
        cleared = 0
        hurdles.clear()
        nextHurdle = 0.69f
        fill()
    }

    fun tap() {
        if (phase == HurdlePhase.PLAYING && !jumping) jumpT = 0f
    }

    fun update(elapsed: Float) {
        val dt = elapsed.coerceIn(0f, 0.05f)
        if (phase == HurdlePhase.CRASHED) {
            crashT += dt
            return
        }
        if (phase != HurdlePhase.PLAYING || dt == 0f) return

        speed = pace(distance)
        val end = distance + speed * dt
        for (bar in hurdles) {
            if (bar.d <= distance || bar.d > end) continue
            val crossingTime = (bar.d - distance) / speed
            if (!jumping || heightAt(jumpT + crossingTime) < HurdleTrack.CLEAR_HEIGHT) {
                distance = bar.d
                if (jumping) jumpT += crossingTime
                phase = HurdlePhase.CRASHED
                return
            }
            cleared++
        }
        distance = end
        if (jumping) {
            jumpT += dt
            if (jumpT >= HurdleTrack.JUMP_SECONDS) jumpT = -1f
        }
        while (hurdles.isNotEmpty() && hurdles.first().d < distance - 0.6f) hurdles.removeAt(0)
        fill()
    }

    private fun fill() {
        while (nextHurdle < distance + 1.3f) {
            hurdles.add(Hurdle(nextHurdle))
            val beat = 1.12f - 0.30f * (nextHurdle / (nextHurdle + 12f))
            nextHurdle += pace(nextHurdle) * (beat + 0.14f * random.nextFloat())
        }
    }

    private fun heightAt(t: Float) = if (t in 0f..HurdleTrack.JUMP_SECONDS) {
        sin(PI.toFloat() * t / HurdleTrack.JUMP_SECONDS)
    } else 0f

    private fun pace(d: Float) = START_SPEED + 0.48f * (1f - exp(-d / 14f))

    private companion object {
        const val START_SPEED = 0.41f
    }
}
