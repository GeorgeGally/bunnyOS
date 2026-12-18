package com.bunnyos.music

/**
 * How a title too long for its line moves: it rests at its start long enough to be read, eases
 * away, glides at one steady speed, and eases to a stop as it comes round to its start again.
 * Ages are seconds since the title appeared; distances are pixels for one whole trip.
 */
internal object TitleGlide {
    /** Seconds the title holds still at its start, every time round. */
    const val REST = 1.6f
    /** Seconds it takes to reach its speed, and to lose it again. */
    const val RAMP = 0.5f

    /** Seconds from one start to the next. */
    fun cycle(distance: Float, speed: Float): Float = REST + distance / speed + RAMP

    /** How far the title has moved at [age], from 0 up to [distance]. */
    fun travelled(age: Float, distance: Float, speed: Float): Float {
        if (age <= 0f || distance <= 0f || speed <= 0f) return 0f
        val u = age % cycle(distance, speed) - REST
        if (u <= 0f) return 0f
        val trip = distance / speed + RAMP
        // too short a trip to reach full speed: ease all the way across
        if (trip < RAMP * 2f) {
            val f = u / trip
            return distance * f * f * (3f - 2f * f)
        }
        return when {
            u < RAMP -> speed * u * u / (2f * RAMP)
            u < trip - RAMP -> speed * (u - RAMP / 2f)
            else -> distance - speed * (trip - u) * (trip - u) / (2f * RAMP)
        }
    }

    /** True while the title is holding still at its start. */
    fun resting(age: Float, distance: Float, speed: Float): Boolean =
        age <= 0f || distance <= 0f || speed <= 0f || age % cycle(distance, speed) <= REST
}
