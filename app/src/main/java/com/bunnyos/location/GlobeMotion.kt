package com.bunnyos.location

import kotlin.math.abs
import kotlin.math.exp

/**
 * How the globe moves, apart from any drawing. It drifts round by itself when left alone, turns
 * under a finger and coasts when let go, and faces the watch's position when that is first known.
 * A [tap] dives in to the position, and the next one comes back out; it never zooms by itself, except to [show] a place
 * that was asked for: it spins round to that one and dives in there, and the next [tap] comes back to the position.
 * Angles are degrees: [lat] and [lon] are the place facing the viewer.
 */
class GlobeMotion {
    var lat = START_LAT; private set
    var lon = START_LON; private set
    /** 0 is the whole globe, 1 is right in on the position (linear; see [depth]). */
    var zoom = 0f; private set
    var zoomedIn = false; private set
    var placed = false; private set
    var placeLat = 0.0; private set
    var placeLon = 0.0; private set

    /** The place being shown instead of the position, kept while the globe comes back out from it. */
    var shown: Place? = null; private set
    /** Coming back out from [shown]. */
    private var leaving = false
    /** Still spinning round to [shown]. */
    private var arriving = false
    val showing get() = shown != null && !leaving
    /** Its pin coming down: 0 is not there yet, 1 is landed. */
    var drop = 0f; private set

    private var held = false
    private var touched = false
    private var spinLon = 0f
    private var spinLat = 0f
    /** Seconds until it starts drifting again. */
    private var rest = 0f
    private var age = 0f

    /** Progress of a turn to face somewhere, 1 when there is none. */
    private var turn = 1f
    private var turnTime = 1f
    private var fromLat = 0f
    private var fromLon = 0f
    private var toLat = 0f
    private var byLon = 0f

    /**
     * How far the clouds have slipped from where the ground would carry them, in degrees: they lag
     * behind a turn of the globe, then catch up again, so they float over it instead of being painted on.
     */
    var cloudLat = 0f; private set
    var cloudLon = 0f; private set
    private var lastLat = START_LAT
    private var lastLon = START_LON

    /** Seconds since the position was first known on this visit, while nothing else is shown. */
    var hereFor = 0f; private set

    /** "You are here": comes on, stays a moment and fades away by itself, once a visit. */
    val here get() = hereAlpha(hereFor)

    /** The zoom with its ease applied. */
    val depth get() = smooth(zoom)

    /** The finger can turn the globe: not while it is zoomed in, or on its way. */
    val turnable get() = !zoomedIn && zoom == 0f && !arriving

    /** Only drifting, resting or zoomed right in: nothing quick enough to need every frame. */
    val settled get() = !held && turn >= 1f && (shown == null || drop >= 1f) && zoom == (if (zoomedIn) 1f else 0f) && abs(spinLon) <= STILL && abs(spinLat) <= STILL

    /** The watch is here. The first time, or when that is suddenly far away, the globe comes round to it unless a finger got there first. */
    fun place(lat: Double, lon: Double) {
        // an old remembered position can be followed by a real one somewhere else entirely
        val moved = !placed || abs(lat - placeLat) > FAR || abs(wrap((lon - placeLon).toFloat())) > FAR
        placeLat = lat
        placeLon = lon
        if (showing) { placed = true; return }
        if (zoomedIn) { if (turn < 1f) aim(lat.toFloat()) else { this.lat = lat.toFloat(); this.lon = wrap(lon.toFloat()) } }
        placed = true
        if (!moved || touched || zoomedIn) return
        rest = FACE_REST
        if (age < ALREADY_KNOWN) {
            this.lat = level(lat.toFloat())
            this.lon = wrap(lon.toFloat())
            // opened straight on it: the clouds were never left behind
            lastLat = this.lat
            lastLon = this.lon
        } else face(level(lat.toFloat()), FACE_TIME)
    }

    /** Once round and on to [place], then in to it. */
    fun show(place: Place) {
        shown = place
        leaving = false
        arriving = true
        drop = 0f
        zoomedIn = false
        held = false
        spinLon = 0f
        spinLat = 0f
        face(level(place.lat.toFloat()), SPIN_TIME)
        byLon += if (byLon < 0f) -360f else 360f
    }

    /** Back out from the place, round to the position when there is one. */
    private fun leave() {
        leaving = true
        arriving = false
        zoomedIn = false
        touched = false
        rest = FACE_REST
        if (placed) face(level(placeLat.toFloat()), FACE_TIME)
        else { toLat = level(lat); turn = 0f; turnTime = ZOOM_TIME; fromLat = lat; fromLon = lon; byLon = 0f }
        if (zoom == 0f) shown = null
    }

    /** In to the position, or back out; from a place, back to the position. Does nothing until there is something to show. */
    fun tap(): Boolean {
        if (showing) { leave(); return true }
        // on the way out from a place
        if (shown != null) return false
        if (!placed) return false
        zoomedIn = !zoomedIn
        held = false
        spinLon = 0f
        spinLat = 0f
        rest = FACE_REST
        face(if (zoomedIn) placeLat.toFloat() else level(placeLat.toFloat()), ZOOM_TIME)
        return true
    }

    /** A finger landed on the globe and started to move. */
    fun grab() {
        if (!turnable) return
        held = true
        touched = true
        turn = 1f
        spinLon = 0f
        spinLat = 0f
    }

    /** The finger moved by this many globe radii, right and down. */
    fun drag(dx: Float, dy: Float) {
        if (!held) return
        lon = wrap(lon - dx * DEG)
        lat = level(lat + dy * DEG)
    }

    /** The finger let go, moving at this many globe radii a second. */
    fun release(vx: Float, vy: Float) {
        if (!held) return
        held = false
        spinLon = (-vx * DEG).coerceIn(-MAX_SPIN, MAX_SPIN)
        spinLat = (vy * DEG).coerceIn(-MAX_SPIN, MAX_SPIN)
        rest = DRAG_REST
    }

    /** Moves on by [dt] seconds. [calm] keeps it still unless touched, and skips the zoom's travel. */
    fun step(dt: Float, calm: Boolean = false) {
        age += dt
        if (placed && shown == null && (hereFor > 0f || zoom == 0f)) hereFor += dt
        move(dt, calm)
        slip(dt, calm)
    }

    private fun slip(dt: Float, calm: Boolean) {
        val k = if (calm) 0f else CLOUD_LAG
        cloudLon = (cloudLon - wrap(lon - lastLon) * k).coerceIn(-CLOUD_SLIP, CLOUD_SLIP)
        cloudLat = (cloudLat - (lat - lastLat) * k).coerceIn(-CLOUD_SLIP, CLOUD_SLIP)
        lastLat = lat
        lastLon = lon
        val back = exp(-dt * CLOUD_RETURN)
        cloudLon *= back
        cloudLat *= back
    }

    private fun move(dt: Float, calm: Boolean) {
        val goal = if (zoomedIn) 1f else 0f
        val by = if (calm) 1f else dt / ZOOM_TIME
        zoom = if (zoom < goal) (zoom + by).coerceAtMost(goal) else (zoom - by).coerceAtLeast(goal)
        if (shown != null) {
            if (leaving && zoom == 0f) shown = null
            else if (showing && !arriving) drop = if (calm) 1f else (drop + dt / DROP_TIME).coerceAtMost(1f)
        }

        if (turn < 1f) {
            turn = if (calm) 1f else (turn + dt / turnTime).coerceAtMost(1f)
            val k = smooth(turn)
            lat = fromLat + (toLat - fromLat) * k
            lon = wrap(fromLon + byLon * k)
            if (turn >= 1f && arriving) {
                arriving = false
                zoomedIn = true
                shown?.let { face(it.lat.toFloat(), ZOOM_TIME) }
            }
            return
        }
        if (held || zoomedIn || zoom > 0f) return
        if (abs(spinLon) > STILL || abs(spinLat) > STILL) {
            lon = wrap(lon + spinLon * dt)
            lat = level(lat + spinLat * dt)
            val slow = exp(-dt * FRICTION)
            spinLon *= slow
            spinLat *= slow
            return
        }
        if (calm) return
        if (rest > 0f) { rest -= dt; return }
        lon = wrap(lon - DRIFT * dt)
    }

    private fun face(lat: Float, seconds: Float) {
        turn = 0f
        turnTime = seconds
        fromLat = this.lat
        fromLon = lon
        aim(lat)
    }

    private fun aim(lat: Float) {
        toLat = lat
        val lon = shown?.takeIf { showing }?.lon ?: placeLon
        byLon = wrap(lon.toFloat() - fromLon)
    }

    companion object {
        const val ZOOM_TIME = 0.4f
        /** The share of a turn the clouds hold back from, the most they can be behind, and how fast they catch up. */
        const val CLOUD_LAG = 0.3f
        const val CLOUD_SLIP = 24f
        const val CLOUD_RETURN = 0.7f
        private const val HERE_IN = 0.5f
        private const val HERE_HOLD = 2.2f
        private const val HERE_OUT = 0.9f

        fun hereAlpha(s: Float): Float = when {
            s <= 0f -> 0f
            s < HERE_IN -> smooth(s / HERE_IN)
            s < HERE_IN + HERE_HOLD -> 1f
            else -> 1f - smooth((s - HERE_IN - HERE_HOLD) / HERE_OUT)
        }

        const val MAX_TILT = 55f
        /** Degrees a second when left alone: once round in about a minute. */
        const val DRIFT = 6f
        private const val START_LAT = 15f
        private const val START_LON = 20f
        private const val FACE_TIME = 1.2f
        const val SPIN_TIME = 2f
        const val DROP_TIME = 0.55f
        /** A position that arrives this soon was already known, so the globe opens on it. */
        private const val ALREADY_KNOWN = 0.4f
        /** Stays on the position this long before drifting on. */
        private const val FACE_REST = 4f
        /** Degrees of latitude or longitude that count as somewhere else. */
        private const val FAR = 2.0
        private const val DRAG_REST = 1.5f
        private const val MAX_SPIN = 540f
        private const val FRICTION = 1.9f
        private const val STILL = 4f
        private const val DEG = 57.29578f

        fun smooth(x: Float): Float { val s = x.coerceIn(0f, 1f); return s * s * (3f - 2f * s) }

        private fun level(lat: Float) = lat.coerceIn(-MAX_TILT, MAX_TILT)

        fun wrap(lon: Float): Float {
            var l = (lon + 180f) % 360f
            if (l < 0f) l += 360f
            return l - 180f
        }
    }
}
