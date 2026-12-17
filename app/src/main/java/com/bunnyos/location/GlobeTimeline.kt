package com.bunnyos.location

import kotlin.math.max

/**
 * The timing of the "you are here" splash, apart from any drawing. Time `t` is seconds since the
 * page came on screen; `fixAt` is the `t` at which the first position arrived (negative while
 * there is none). The globe spins until there is a fix, then turns at full view until the fix faces
 * the viewer (marker pulsing), then zooms in, holds, and fades out into the coordinates page.
 */
object GlobeTimeline {
    /** Spin at least this long even when a fix is already known, so the globe is seen turning. */
    const val MIN_SPIN = 0.3f
    /** The turn that brings the fix round to face the viewer, before any zoom. */
    const val TURN = 1.6f
    const val ZOOM = 1.4f
    const val HOLD = 0.9f
    const val FADE = 0.4f
    /** A remembered position older than this many seconds is not trusted for the zoom... */
    const val FRESH_S = 10f
    /** ...unless nothing fresher has come after this many seconds of spinning. */
    const val STALE_WAIT = 6f
    /** Idle spin, degrees per second. */
    const val SPIN = 40f

    fun turnStart(fixAt: Float): Float = if (fixAt < 0f) Float.MAX_VALUE else max(MIN_SPIN, fixAt)

    fun zoomStart(fixAt: Float): Float = if (fixAt < 0f) Float.MAX_VALUE else turnStart(fixAt) + TURN

    /** 0 while spinning, 1 once the fix faces the viewer. */
    fun turn(t: Float, fixAt: Float): Float = ((t - turnStart(fixAt)) / TURN).coerceIn(0f, 1f)

    /** 0 while spinning, 1 once the zoom has landed. */
    fun zoom(t: Float, fixAt: Float): Float = ((t - zoomStart(fixAt)) / ZOOM).coerceIn(0f, 1f)

    /** Seconds since the zoom landed (negative before). */
    fun landed(t: Float, fixAt: Float): Float = t - (zoomStart(fixAt) + ZOOM)

    /** Opacity of the whole splash: 1 until the hold ends, then fading to 0. */
    fun opacity(t: Float, fixAt: Float): Float = (1f - landed(t, fixAt).minus(HOLD) / FADE).coerceIn(0f, 1f)

    fun finished(t: Float, fixAt: Float): Boolean = opacity(t, fixAt) <= 0f

    fun smooth(x: Float): Float { val s = x.coerceIn(0f, 1f); return s * s * (3f - 2f * s) }

    /**
     * Degrees the globe has turned `s` (0..1) of the way through the turn, starting at the idle
     * spin rate and settling to rest after `total` degrees: a cubic Hermite curve.
     */
    fun turned(s: Float, total: Float): Float {
        val m0 = SPIN * TURN
        val s2 = s * s
        val s3 = s2 * s
        return (s3 - 2f * s2 + s) * m0 + (-2f * s3 + 3f * s2) * total
    }

    /** How far to turn, in degrees (always forward, 150 to 510), to bring `to` to the front from `from`. */
    fun sweep(from: Float, to: Float): Float {
        var d = (from - to) % 360f
        if (d < 0f) d += 360f
        return if (d < 150f) d + 360f else d
    }

    fun wrap(lon: Float): Float {
        var l = (lon + 180f) % 360f
        if (l < 0f) l += 360f
        return l - 180f
    }
}
