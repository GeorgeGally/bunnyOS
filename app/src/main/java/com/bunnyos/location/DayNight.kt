package com.bunnyos.location

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Where the sun is straight overhead, from the date and time alone (the Astronomical Almanac's
 * short formula, good to a few hundredths of a degree this century). Everywhere within 90 degrees
 * of that place is in daylight and the rest of the world is in the dark.
 */
class Sun {
    var lat = 0.0; private set
    var lon = 0.0; private set

    /** [utc] is milliseconds since 1970, as the system clock gives it. */
    fun at(utc: Long) {
        val days = (utc - J2000) / 86_400_000.0
        val mean = 280.460 + 0.9856474 * days
        val anomaly = (357.528 + 0.9856003 * days) * RAD
        val along = (mean + 1.915 * sin(anomaly) + 0.020 * sin(2 * anomaly)) * RAD
        val tilt = (23.439 - 0.0000004 * days) * RAD
        lat = asin(sin(tilt) * sin(along)) / RAD
        val ascension = atan2(cos(tilt) * sin(along), cos(along)) / RAD
        // how far the Earth has turned under the stars
        val turned = 280.46062 + 360.98564737 * days
        lon = (ascension - turned + 180).mod(360.0) - 180
    }

    private companion object {
        const val RAD = PI / 180
        /** Noon UTC on 1 January 2000. */
        const val J2000 = 946_728_000_000L
    }
}

/** The direction of the sun as the viewer of the globe sees it: right, up and towards them. */
class Sunlight {
    private val sun = Sun()
    var x = 0f; private set
    var y = 0f; private set
    var z = 1f; private set

    /** Call after [Globe.look]; it leaves the camera placed on the sun. */
    fun fall(camera: Globe, utc: Long) {
        sun.at(utc)
        camera.place(sun.lat, sun.lon)
        x = camera.x
        y = camera.y
        z = camera.z
    }

    /** The sine of the sun's height over the place the camera is on: below 0 it is night there. */
    fun height(camera: Globe) = camera.x * x + camera.y * y + camera.z * z

    /**
     * Where day turns to night along the line through the middle of the globe, with the sun's side
     * positive: -1 when all the near side is lit, 1 when none of it is. The edge of the night is
     * half an ellipse through here and the two points of the rim at right angles to the sun.
     */
    val edge get() = -z
}
