package com.bunnyos.faces

import kotlin.math.abs

/**
 * The Animation of a Watch Face Format Transform: carries a value to where the face wants it over [seconds], along the
 * curve of the two control points. A new wish starts the curve again from wherever the value is by then, as the watch
 * does. A curve that runs past 1 overshoots, which is how the Water face sloshes.
 */
internal class FaceMotion(private val seconds: Float, private val x1: Float, private val y1: Float, private val x2: Float, private val y2: Float) {
    private var from = 0f
    private var goal = 0f
    private var start = Long.MIN_VALUE

    /** The value at [nanos], when the face wants [wish]. The first wish is met at once. */
    fun at(wish: Float, nanos: Long): Float {
        if (start == Long.MIN_VALUE) { from = wish; goal = wish; start = nanos }
        val value = from + (goal - from) * curve((nanos - start) / 1e9f / seconds)
        if (wish == goal) return value
        from = value
        goal = wish
        start = nanos
        return value
    }

    private fun curve(x: Float): Float {
        if (x <= 0f) return 0f
        if (x >= 1f) return 1f
        // x only grows along the curve, so halving finds its place
        var low = 0f
        var high = 1f
        var t = x
        repeat(20) {
            val off = bezier(t, x1, x2) - x
            if (abs(off) < 1e-4f) return bezier(t, y1, y2)
            if (off > 0f) high = t else low = t
            t = (low + high) / 2f
        }
        return bezier(t, y1, y2)
    }

    private fun bezier(t: Float, a: Float, b: Float) = 3f * (1f - t) * (1f - t) * t * a + 3f * (1f - t) * t * t * b + t * t * t

    companion object {
        /** Reads an Animation element; the faces use only the CUBIC_BEZIER kind. */
        fun of(animation: FaceNode): FaceMotion {
            check(animation["interpolation"] == "CUBIC_BEZIER") { "cannot move by ${animation["interpolation"]}" }
            val (x1, y1, x2, y2) = animation["controls"].split(" ").map { it.toFloat() }
            return FaceMotion(animation.num("duration"), x1, y1, x2, y2)
        }
    }
}

/**
 * What a Watch Face Format face hears of the accelerometer, as the watch's own runtime passes it on: nothing of the
 * trembling of a still wrist, and of a movement ten times a second at most. Every telling starts the water's swing
 * again, so a face told of every reading would never get to swing. A reading that came too soon is told with the next.
 */
internal class FeltMovement(x: Float, y: Float, z: Float) {
    private val felt = floatArrayOf(x, y, z)
    private var untold = false
    private var toldAt = Long.MIN_VALUE

    /** The reading the face is told of at [nanos], or null when it hears nothing. */
    fun take(x: Float, y: Float, z: Float, nanos: Long): FloatArray? {
        if (abs(x - felt[0]) >= TREMBLE || abs(y - felt[1]) >= TREMBLE || abs(z - felt[2]) >= TREMBLE) {
            felt[0] = x; felt[1] = y; felt[2] = z
            untold = true
        }
        if (!untold || (toldAt != Long.MIN_VALUE && nanos - toldAt < TOLD_EVERY)) return null
        untold = false
        toldAt = nanos
        return felt
    }

    private companion object {
        /** What the runtime takes for no movement, in m/s². */
        const val TREMBLE = 0.3f
        const val TOLD_EVERY = 100_000_000L
    }
}
