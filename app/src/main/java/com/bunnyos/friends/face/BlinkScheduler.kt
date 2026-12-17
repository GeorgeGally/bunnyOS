package com.bunnyos.friends.face

import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/** Blinks at uneven intervals, now and then twice in a row. */
internal class BlinkScheduler(private val random: Random) {
    private var wait = gap()
    private var phase = -1f
    private var again = false

    /** How closed the lids are, 0..1. */
    var amount = 0f
        private set

    /** [slow] stretches the blink itself, for a drowsy friend. */
    fun step(dt: Float, slow: Float = 1f) {
        if (phase >= 0f) {
            phase += dt / (SECONDS * slow)
            if (phase >= 1f) {
                phase = -1f
                wait = if (again) PAUSE else gap()
                again = false
            }
        } else {
            wait -= dt
            if (wait <= 0f) {
                phase = 0f
                // the second of a pair never starts a third
                again = !paired && random.nextInt(DOUBLE_ONE_IN) == 0
                paired = again
            }
        }
        amount = if (phase < 0f) 0f else sin(PI.toFloat() * phase)
    }

    private var paired = false

    private fun gap() = SHORTEST + random.nextFloat() * (LONGEST - SHORTEST)

    companion object {
        const val SHORTEST = 2.5f
        const val LONGEST = 6f
        const val PAUSE = .12f
        const val SECONDS = .17f
        const val DOUBLE_ONE_IN = 6
    }
}
