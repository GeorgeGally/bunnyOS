package com.bunnyos.orbit

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

internal class OrbitPhysics {
    private val positions = DoubleArray(5) { -2.3 + it * BALL_GAP }
    private val velocities = DoubleArray(5)
    val angles: List<Double> get() = positions.toList()

    fun advance(seconds: Double, gravityX: Double, gravityY: Double) {
        if (seconds <= 0) return
        val duration = seconds.coerceAtMost(0.05)
        val steps = ceil(duration / (1.0 / 120)).toInt()
        val dt = duration / steps
        repeat(steps) {
            for (i in positions.indices) {
                val tangent = -gravityX * sin(positions[i]) + gravityY * cos(positions[i])
                velocities[i] = ((velocities[i] + tangent * 22 * dt) * exp(-0.9 * dt)).coerceIn(-12.0, 12.0)
                positions[i] += velocities[i] * dt
            }
            repeat(16) {
                for (i in positions.indices) {
                    val j = (i + 1) % positions.size
                    val gap = positions[j] + (if (j == 0) 2 * PI else 0.0) - positions[i]
                    if (gap < BALL_GAP) {
                        val correction = (BALL_GAP - gap) / 2
                        positions[i] -= correction
                        positions[j] += correction
                        val closingSpeed = velocities[i] - velocities[j]
                        if (closingSpeed > 0) {
                            val impulse = closingSpeed * 0.72
                            velocities[i] -= impulse
                            velocities[j] += impulse
                        }
                    }
                }
            }
            val turns = kotlin.math.floor((positions[0] + PI) / (2 * PI)) * 2 * PI
            for (i in positions.indices) positions[i] -= turns
        }
    }

    companion object {
        // Ball radius / track radius, converted from chord length to angular separation.
        const val BALL_GAP = 0.300475
    }
}

internal data class ScreenGravity(val x: Float, val y: Float)

internal fun screenGravity(x: Float, y: Float, rotation: Int): ScreenGravity = when (rotation) {
    1 -> ScreenGravity(-y, -x)
    2 -> ScreenGravity(x, -y)
    3 -> ScreenGravity(y, x)
    else -> ScreenGravity(-x, y)
}
