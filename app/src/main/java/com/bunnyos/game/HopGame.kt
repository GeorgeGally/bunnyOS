package com.bunnyos.game

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

internal enum class HopPhase { HOME, PLAYING, SPLASHED }

/** Distances are in screen widths: the meadow scrolls one width for every unit the Friend runs. */
internal object HopTrack {
    /** Where the Friend stands across the screen. */
    const val PLAYER_X = 0.3f
    const val JUMP_SECONDS = 0.76f
    /** Every this many hearts the meadow cheers. */
    const val CHEER_EVERY = 10
    const val START_SPEED = 0.4f
    const val TOP_SPEED = 0.62f
}

/** A puddle [half] wide either side of [d], with a heart floating over its middle. */
internal class Puddle(val d: Float, val half: Float, val duck: Boolean) {
    /** The game time the heart was caught, or negative while it still floats. */
    var heartAt = -1f
    val near get() = d - half
    val far get() = d + half
}

/**
 * One tap hops. A puddle is wet between its edges: feet that come down anywhere inside it make a
 * splash, which ends the run. The heart over a puddle is caught by flying through its middle.
 */
internal class HopGame {
    var phase = HopPhase.HOME
        private set
    var distance = 0f
        private set
    var speed = HopTrack.START_SPEED
        private set
    var jumpT = -1f
        private set
    /** Seconds since the run began, still counting after a splash. */
    var time = 0f
        private set
    var splashT = 0f
        private set
    var hearts = 0
        private set
    /** The game time of the last cheer. */
    var cheerAt = NEVER
        private set
    var splashed: Puddle? = null
        private set
    val puddles = ArrayList<Puddle>()

    private var nextPuddle = 0f
    private var random: Random = Random.Default

    val jumping get() = jumpT >= 0f
    /** 0 on the grass, 1 at the top of a hop. */
    val height get() = if (jumping) sin(PI.toFloat() * jumpT / HopTrack.JUMP_SECONDS) else 0f

    fun home() {
        phase = HopPhase.HOME
        puddles.clear()
        splashed = null
    }

    fun start(runSeed: Long = System.nanoTime()) {
        random = Random(runSeed)
        phase = HopPhase.PLAYING
        distance = 0f
        speed = HopTrack.START_SPEED
        jumpT = -1f
        time = 0f
        splashT = 0f
        hearts = 0
        cheerAt = NEVER
        splashed = null
        puddles.clear()
        nextPuddle = 0.95f
        fill()
    }

    fun tap() {
        if (phase == HopPhase.PLAYING && !jumping) jumpT = 0f
    }

    fun update(elapsed: Float) {
        val dt = elapsed.coerceIn(0f, 0.05f)
        if (phase == HopPhase.SPLASHED) {
            splashT += dt
            time += dt
            return
        }
        if (phase != HopPhase.PLAYING || dt == 0f) return

        speed = pace(distance)
        val end = distance + speed * dt
        // the feet are on the grass from here to the end of this step
        val down = if (jumping) distance + speed * (HopTrack.JUMP_SECONDS - jumpT) else distance
        for (puddle in puddles) {
            if (puddle.far <= distance || puddle.near >= end) continue
            val touch = max(down, puddle.near)
            val wet = touch < puddle.far && touch < end
            if (puddle.heartAt < 0f && puddle.d > distance && puddle.d <= end && (!wet || touch > puddle.d)) {
                puddle.heartAt = time + (puddle.d - distance) / speed
                hearts++
                if (hearts % HopTrack.CHEER_EVERY == 0) cheerAt = puddle.heartAt
            }
            if (wet) {
                time += (touch - distance) / speed
                distance = touch
                jumpT = -1f
                splashed = puddle
                phase = HopPhase.SPLASHED
                return
            }
        }
        distance = end
        time += dt
        if (jumping) {
            jumpT += dt
            if (jumpT >= HopTrack.JUMP_SECONDS) jumpT = -1f
        }
        while (puddles.isNotEmpty() && puddles.first().d < distance - 0.8f) puddles.removeAt(0)
        fill()
    }

    private fun fill() {
        while (nextPuddle < distance + 1.3f) {
            val grown = nextPuddle / (nextPuddle + 20f)
            puddles.add(Puddle(nextPuddle, 0.09f + 0.025f * grown * random.nextFloat(), random.nextFloat() < 0.3f))
            // always longer than a hop and a breath, so the next puddle can be met from any landing
            val beat = 1.5f - 0.3f * (nextPuddle / (nextPuddle + 14f))
            nextPuddle += pace(nextPuddle) * (beat + 0.3f * random.nextFloat())
        }
    }

    private fun pace(d: Float) =
        HopTrack.START_SPEED + (HopTrack.TOP_SPEED - HopTrack.START_SPEED) * (1f - exp(-d / 16f))

    companion object {
        const val NEVER = -100f
    }
}
