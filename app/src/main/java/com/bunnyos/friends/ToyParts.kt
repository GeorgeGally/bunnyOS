package com.bunnyos.friends

import com.bunnyos.friends.ToyMesh.Point
import kotlin.math.*

internal const val PI_F = 3.1415927f
internal const val CREAM = 0xfff1dc
internal const val INK = 0x351f29
internal const val PINK = 0xff84a1
internal const val CHERRY = 0xf44166
internal const val GOLD = 0xffb527

/** The vertical extent of every figure in model units; the camera is fixed to it. */
internal const val TOY_TOP = -1.18f
internal const val TOY_BOTTOM = 2.023f

/** Shared modeling primitives for the figure and its clothes. */
internal open class ToyParts {
    // Keep the camera fixed across figures and outfits.
    val mesh = ToyMesh(top = TOY_TOP, bottom = TOY_BOTTOM)

    fun oval(
        x: Float, y: Float, z: Float, w: Float, h: Float, d: Float, color: Int,
        tilt: Float = 0f, rings: Int = 10, yaw: Float = 0f,
    ): ToyMesh.Surface {
        val c = cos(tilt)
        val s = sin(tilt)
        val cy = cos(yaw)
        val sy = sin(yaw)
        return mesh.sweep(rings, rings * 2) { t, a, b ->
            val u = w * sin(PI_F * t) * a
            val v = -h * cos(PI_F * t)
            val dx = c * u - s * v
            val dz = d * sin(PI_F * t) * b
            Point(x + dx * cy + dz * sy, y + s * u + c * v,
                z + dz * cy - dx * sy, color)
        }
    }

    /** A round cord following a path in the face plane, with optional depth and taper. */
    fun cord(
        color: Int, radius: Float, rows: Int = 14, sides: Int = 8,
        path: (Float) -> Bend,
    ): ToyMesh.Surface =
        mesh.sweep(rows, sides, castsShadow = false) { t, a, b ->
            val p = path(t)
            val r = radius * p.width
            Point(p.x + r * a * cos(p.tilt), p.y + r * a * sin(p.tilt), p.z + r * b, color)
        }

    data class Bend(val x: Float, val y: Float, val z: Float, val tilt: Float, val width: Float = 1f)
}
