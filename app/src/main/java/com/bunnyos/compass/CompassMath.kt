package com.bunnyos.compass

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/** Pure heading maths, kept free of Android types so it runs in JVM tests. */
object CompassMath {
    /** Wraps any angle into 0 until 360 degrees. */
    fun normalize(degrees: Float): Float = ((degrees % 360f) + 360f) % 360f

    /** Shortest signed turn from [from] to [to], in -180 until 180 degrees. */
    fun shortestDelta(from: Float, to: Float): Float {
        val delta = normalize(to - from)
        return if (delta >= 180f) delta - 360f else delta
    }

    /** Angular distance from north, 0 to 180 degrees. */
    fun distanceFromNorth(heading: Float): Float = abs(shortestDelta(0f, heading))
}

/**
 * Time-based low-pass filter on the unit circle. Averaging the sine and cosine instead of the
 * raw angle means 359 and 1 degrees blend to 0, not 180.
 */
class CircularLowPass(private val timeConstantSeconds: Float) {
    private var x = 0f
    private var y = 0f
    private var primed = false

    fun update(degrees: Float, dtSeconds: Float): Float {
        val radians = Math.toRadians(degrees.toDouble())
        val nx = cos(radians).toFloat()
        val ny = sin(radians).toFloat()
        if (!primed) {
            x = nx
            y = ny
            primed = true
        } else {
            val alpha = 1f - exp(-dtSeconds.coerceAtLeast(0f) / timeConstantSeconds)
            x += (nx - x) * alpha
            y += (ny - y) * alpha
        }
        return CompassMath.normalize(Math.toDegrees(atan2(y, x).toDouble()).toFloat())
    }

    fun reset() {
        primed = false
    }
}

/** On/off switch with separate enter and exit thresholds so the north light never flickers. */
class NorthLatch(private val enterDegrees: Float, private val exitDegrees: Float) {
    var isNorth = false
        private set

    fun update(heading: Float): Boolean {
        val distance = CompassMath.distanceFromNorth(heading)
        isNorth = if (isNorth) distance <= exitDegrees else distance <= enterDegrees
        return isNorth
    }
}
