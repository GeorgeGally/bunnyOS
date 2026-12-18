package com.bunnyos.location

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Turns raw position fixes into a clean line, in metres east / north of the first good fix.
 * Vague, old and impossible fixes are dropped, the rest are smoothed by a tiny Kalman filter, and
 * a point is only added once you have moved a few metres, so standing still does not scribble.
 */
internal class WalkTrack {
    val points = mutableListOf<FloatArray>()
    var metres = 0f
        private set
    /** Where you are now; it moves before the next point is far enough away to be added. */
    var here: FloatArray? = null
        private set
    /** When the last usable fix was taken, on the caller's clock. It outlives [clear]. */
    var heardAt: Long? = null
        private set

    private var originLat = 0.0
    private var originLon = 0.0
    private var variance = 0f
    private var lastAt = 0L
    /** A fix too far away to be believed until the next one agrees with it. */
    private var doubted: FloatArray? = null
    private var doubtedAt = 0L

    fun clear() {
        points.clear(); metres = 0f; here = null; doubted = null
    }

    /** One fix, taken at [at] ms and handed over at [now] ms. True when it was used. */
    fun onFix(lat: Double, lon: Double, accuracy: Float, at: Long, now: Long = at): Boolean {
        if (accuracy > MAX_ACCURACY_M || now - at > MAX_AGE_MS) return false
        val acc = max(accuracy, 1f)
        val est = here
        if (est == null) {
            originLat = lat; originLon = lon
            here = floatArrayOf(0f, 0f)
            points.add(floatArrayOf(0f, 0f))
            variance = acc * acc
            lastAt = at; heardAt = at
            return true
        }
        // two providers report the same walk; whatever is not newer adds nothing
        if (at <= lastAt) return false
        val x = ((lon - originLon) * METRES_PER_DEGREE * cos(Math.toRadians(originLat))).toFloat()
        val y = ((lat - originLat) * METRES_PER_DEGREE).toFloat()
        val dt = (at - lastAt) / 1000f
        if (hypot(x - est[0], y - est[1]) > MAX_SPEED * dt + 2f * (acc + sqrt(variance))) {
            val d = doubted
            val agrees = d != null && at > doubtedAt &&
                hypot(x - d[0], y - d[1]) <= MAX_SPEED * (at - doubtedAt) / 1000f + acc
            doubted = floatArrayOf(x, y); doubtedAt = at
            if (!agrees) return false
            est[0] = x; est[1] = y; variance = acc * acc
        } else {
            // the estimate drifts at walking pace between fixes; each fix pulls it in by how sure it is
            variance += DRIFT * dt
            val k = variance / (variance + acc * acc)
            est[0] += k * (x - est[0]); est[1] += k * (y - est[1])
            variance *= 1f - k
        }
        doubted = null
        lastAt = at; heardAt = at
        val last = points.last()
        val step = hypot(est[0] - last[0], est[1] - last[1])
        if (step >= MIN_STEP_M) { points.add(est.copyOf()); metres += step }
        return true
    }

    companion object {
        const val METRES_PER_DEGREE = 111_320.0
        /** Wi-Fi positions indoors are 40 m and worse; a watch's GPS under trees is about 30. */
        const val MAX_ACCURACY_M = 35f
        const val MAX_AGE_MS = 10_000L
        const val MIN_STEP_M = 3f
        private const val MAX_SPEED = 15f
        private const val DRIFT = 4f
    }
}

/** What the drawing area shows: its middle, in walk metres, and how many metres one dial radius covers. */
internal class WalkView(val x: Float, val y: Float, val metresPerRadius: Float)

/** Follows the walk: the whole line in the drawing area, gliding to each new fit and never jumping. */
internal class WalkCamera {
    var x = 0f; private set
    var y = 0f; private set
    var metresPerRadius = 0f; private set

    /** The next [step] goes straight to its view: a new drawing, or the page opened again. */
    fun reset() { metresPerRadius = 0f }

    fun step(dt: Float, to: WalkView) {
        if (metresPerRadius <= 0f) { x = to.x; y = to.y; metresPerRadius = to.metresPerRadius; return }
        val k = 1f - exp(-dt * RATE)
        x += (to.x - x) * k
        y += (to.y - y) * k
        // by ratio, so zooming out looks as steady at three kilometres as at thirty metres
        metresPerRadius *= exp(ln(to.metresPerRadius / metresPerRadius) * k)
    }

    companion object {
        /** Half the drawing area, in dial radii: between the distance and the buttons, clear of the rim. */
        const val HALF_W = 0.64f
        const val HALF_H = 0.33f
        /** A shorter walk than this is not magnified further, or GPS wobble would fill the dial. */
        const val MIN_SPAN_M = 25f
        private const val RATE = 3f

        fun fit(points: List<FloatArray>, here: FloatArray?): WalkView {
            var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
            var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
            fun take(p: FloatArray) {
                minX = minOf(minX, p[0]); maxX = maxOf(maxX, p[0])
                minY = minOf(minY, p[1]); maxY = maxOf(maxY, p[1])
            }
            for (p in points) take(p)
            here?.let(::take)
            if (minX > maxX) return WalkView(0f, 0f, MIN_SPAN_M / (2f * HALF_H))
            val scale = maxOf((maxX - minX) / (2f * HALF_W), (maxY - minY) / (2f * HALF_H), MIN_SPAN_M / (2f * HALF_H))
            return WalkView((minX + maxX) / 2f, (minY + maxY) / 2f, scale)
        }

        /** Line thickness in dial radii: a little finer once streets shrink to corners, never thin. */
        fun lineWidth(metresPerRadius: Float): Float {
            val far = (ln(metresPerRadius / 60f) / ln(50f)).coerceIn(0f, 1f)
            return 0.055f - 0.017f * far
        }
    }
}
