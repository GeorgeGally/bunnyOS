package com.bunnyos.game

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

internal enum class HopPhase { HOME, PLAYING, SPLASHED }

/** Distances are in screen widths: the meadow scrolls one width for every unit the Friend runs. */
internal object HopTrack {
    /** Where the Friend stands across the screen. */
    const val PLAYER_X = 0.3f
    /** A quick tap's hop, and the leap a held press grows it into. */
    const val JUMP_SECONDS = 0.76f
    const val LEAP_SECONDS = 1.1f
    /** A press starts to lengthen the hop after [HOLD_FROM] seconds and has given all it can by [HOLD_FULL]. */
    const val HOLD_FROM = 0.15f
    const val HOLD_FULL = 0.36f
    /** How much higher a full leap goes than a hop. */
    const val LEAP_LIFT = 0.12f
    /** Feet lower than this pass under a bough. */
    const val BOUGH = 0.25f
    /** Every this many hearts the meadow cheers. */
    const val CHEER_EVERY = 10
    /** Every this many hearts the sky changes: day, sunset, starry night, and day again. */
    const val SKY_EVERY = 12
    const val START_SPEED = 0.4f
    const val TOP_SPEED = 0.62f
}

/**
 * One button: a tap hops, a held press leaps further. Feet that come down anywhere between an
 * obstacle's edges end the run, and so does hopping up into a bough. The heart at each middle is
 * caught by flying over it, or by running under the bough.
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
    /** How long the hop in progress lasts; it grows while the press is held. */
    var airtime = HopTrack.JUMP_SECONDS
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
    /** What ended the run. */
    var splashed: Obstacle? = null
        private set
    /** How high the feet were when the run ended. */
    var fallFrom = 0f
        private set
    /** 0 by day, 1 at sunset, 2 at night, 3 by day again; it drifts after the hearts. */
    var sky = 0f
        private set
    val obstacles = ArrayList<Obstacle>()

    private var held = false
    private var course = HopCourse(Random.Default)

    val jumping get() = jumpT >= 0f
    /** 0 on the grass, 1 at the top of a hop, a little more at the top of a leap. */
    val height get() = if (jumping) sin(PI.toFloat() * jumpT / airtime) * lift() else 0f

    fun home() {
        phase = HopPhase.HOME
        obstacles.clear()
        splashed = null
        sky = 0f
    }

    fun start(runSeed: Long = System.nanoTime()) {
        course = HopCourse(Random(runSeed))
        phase = HopPhase.PLAYING
        distance = 0f
        speed = HopTrack.START_SPEED
        jumpT = -1f
        airtime = HopTrack.JUMP_SECONDS
        held = false
        time = 0f
        splashT = 0f
        hearts = 0
        cheerAt = NEVER
        splashed = null
        fallFrom = 0f
        sky = 0f
        obstacles.clear()
        fill()
    }

    /** The finger goes down: the Friend hops at once. */
    fun press() {
        if (phase != HopPhase.PLAYING || jumping) return
        jumpT = 0f
        airtime = HopTrack.JUMP_SECONDS
        held = true
    }

    fun release() {
        held = false
    }

    fun update(elapsed: Float) {
        val dt = elapsed.coerceIn(0f, 0.05f)
        if (phase == HopPhase.SPLASHED) {
            splashT += dt
            time += dt
            return
        }
        if (phase != HopPhase.PLAYING || dt == 0f) return

        speed = HopCourse.pace(distance)
        if (jumping && held) {
            val grown = ((jumpT + dt - HopTrack.HOLD_FROM) / (HopTrack.HOLD_FULL - HopTrack.HOLD_FROM)).coerceIn(0f, 1f)
            airtime = HopTrack.JUMP_SECONDS + (HopTrack.LEAP_SECONDS - HopTrack.JUMP_SECONDS) * grown
        }
        val end = distance + speed * dt
        for (obstacle in obstacles) {
            if (obstacle.far <= distance || obstacle.near >= end) continue
            val touch = touch(obstacle, end)
            val caught = obstacle.d > distance && obstacle.d <= end && touch > obstacle.d &&
                (obstacle.kind == HopKind.BRANCH || obstacle.d < down())
            if (caught && obstacle.heartAt < 0f) {
                obstacle.heartAt = time + (obstacle.d - distance) / speed
                hearts++
                if (hearts % HopTrack.CHEER_EVERY == 0) cheerAt = obstacle.heartAt
            }
            if (touch < end) {
                val step = (touch - distance) / speed
                time += step
                if (jumping) jumpT += step
                fallFrom = height.coerceAtLeast(0f)
                distance = touch
                jumpT = -1f
                splashed = obstacle
                phase = HopPhase.SPLASHED
                return
            }
        }
        distance = end
        time += dt
        val target = (hearts / HopTrack.SKY_EVERY).toFloat()
        sky = min(target, sky + dt / SKY_SECONDS)
        if (jumping) {
            jumpT += dt
            if (jumpT >= airtime) jumpT = -1f
        }
        while (obstacles.isNotEmpty() && obstacles.first().let { (it.pond?.far ?: it.far) < distance - 0.8f }) obstacles.removeAt(0)
        fill()
    }

    /** Where the feet are back on the grass; here, when they never left it. */
    private fun down() = if (jumping) distance + speed * (airtime - jumpT) else distance

    /** Where in this step, which runs to [end], the Friend touches [obstacle]; infinity when it does not. */
    private fun touch(obstacle: Obstacle, end: Float): Float {
        val at: Float
        val clear: Float
        when (obstacle.kind) {
            HopKind.STAR -> return Float.POSITIVE_INFINITY
            HopKind.BRANCH -> {
                if (!jumping) return Float.POSITIVE_INFINITY
                // the part of the hop that is higher than the bough
                val up = airtime * asin(HopTrack.BOUGH / lift()) / PI.toFloat()
                at = max(max(distance, obstacle.near), distance + speed * (up - jumpT))
                clear = min(obstacle.far, distance + speed * (airtime - up - jumpT))
            }
            else -> {
                at = max(down(), obstacle.near)
                clear = obstacle.far
            }
        }
        return if (at < clear && at < end) at else Float.POSITIVE_INFINITY
    }

    private fun lift() =
        1f + HopTrack.LEAP_LIFT * (airtime - HopTrack.JUMP_SECONDS) / (HopTrack.LEAP_SECONDS - HopTrack.JUMP_SECONDS)

    private fun fill() {
        while (obstacles.isEmpty() || obstacles.last().d < distance + 1.3f) obstacles += course.next(hearts)
    }

    companion object {
        const val NEVER = -100f
        private const val SKY_SECONDS = 4f
    }
}
