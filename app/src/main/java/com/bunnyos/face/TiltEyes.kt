package com.bunnyos.face

import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Turns accelerometer samples into where the eyes are pulled: the pupils slide towards gravity
 * as the watch tilts, lag a little, overshoot and settle.
 *
 * Only the screen-plane part of gravity is used, so it reads the same however the watch is
 * worn. Flat on the table there is no pull. On the wrist, tipping the watch left, right, towards
 * or away from you pulls the eyes that way. Hung as a pendant, screen facing out, gravity lies
 * in the screen plane and points to 6 o'clock, so swinging moves the eyes side to side.
 *
 * Holding any pose for a few seconds makes it the rest pose, and the part of the pull that
 * matches the rest fades to a lean of [REST_KEEP], so a pendant or the reading angle on a
 * wrist does not leave the creature staring at the floor, while fresh tilts are felt in full.
 * The fade only ever shrinks the pull, so leaving a pose never swings the eyes the other way.
 *
 * Output is screen-normalised: x right, y down, length at most 1.
 */
class TiltEyes {
    // gravity, low-passed, in sensor units (m/s²); sensor axes: x right, y up, z out of the screen
    private var gx = 0f
    private var gy = 0f
    private var gz = 0f
    private var primed = false

    // the pose held lately, in pull units
    private var restX = 0f
    private var restY = 0f
    private var restPrimed = false

    /** Latest screen-plane pull of gravity (x right, y down), length 0..1. */
    var pullX = 0f; private set
    var pullY = 0f; private set

    private var targetX = 0f
    private var targetY = 0f

    /** Where the eyes are pulled now, after the spring. */
    var x = 0f; private set
    var y = 0f; private set
    private var vx = 0f
    private var vy = 0f

    private var time = 0f
    private var lastJolt = -10f
    private var lastShake = -10f
    private val jolts = ArrayDeque<Float>()

    enum class Event { NONE, JOLT, SHAKE }

    fun reset() {
        primed = false; restPrimed = false
        pullX = 0f; pullY = 0f; targetX = 0f; targetY = 0f
        x = 0f; y = 0f; vx = 0f; vy = 0f
        jolts.clear()
    }

    /** One accelerometer sample, [dt] seconds after the previous one. */
    fun sample(ax: Float, ay: Float, az: Float, dt: Float): Event {
        time += dt
        if (!primed) {
            gx = ax; gy = ay; gz = az; primed = true
            updatePull()
            return Event.NONE
        }
        // a jolt is acceleration that is not gravity: how far this sample is from the filtered one
        val jerk = sqrt((ax - gx) * (ax - gx) + (ay - gy) * (ay - gy) + (az - gz) * (az - gz))
        val a = 1f - exp(-dt / GRAVITY_TAU)
        gx += (ax - gx) * a; gy += (ay - gy) * a; gz += (az - gz) * a
        updatePull()

        if (jerk < JOLT || time - lastJolt < JOLT_GAP) return Event.NONE
        lastJolt = time
        // the eyes slosh the other way, like something heavy inside
        val g = magnitude().coerceAtLeast(1f)
        vx += -(ax - gx) / g * SLOSH
        vy += (ay - gy) / g * SLOSH
        jolts.addLast(time)
        while (jolts.isNotEmpty() && time - jolts.first() > SHAKE_WINDOW) jolts.removeFirst()
        if (jolts.size >= SHAKE_JOLTS && time - lastShake > SHAKE_GAP) {
            lastShake = time; jolts.clear()
            return Event.SHAKE
        }
        return Event.JOLT
    }

    private fun magnitude() = sqrt(gx * gx + gy * gy + gz * gz)

    /** Screen-plane gravity: sensors report the push against gravity, so the pull is its opposite. */
    private fun updatePull() {
        val g = magnitude()
        if (g < 1f) { pullX = 0f; pullY = 0f; return }
        pullX = -gx / g
        pullY = gy / g // sensor y points up the screen; screen y points down
    }

    /** Advance the rest pose and the spring by [dt] seconds. */
    fun step(dt: Float) {
        if (!primed) return
        if (!restPrimed) { restX = pullX; restY = pullY; restPrimed = true }
        val r = 1f - exp(-dt / REST_TAU)
        restX += (pullX - restX) * r
        restY += (pullY - restY) * r

        // how much of the pull is the pose held lately: that part fades to a lean, the rest is
        // felt in full; scaling (never subtracting) means the eyes can not swing the wrong way
        val p2 = pullX * pullX + pullY * pullY
        val steady = if (p2 > 1e-6f) ((restX * pullX + restY * pullY) / p2).coerceIn(0f, 1f) else 0f
        val keep = 1f - (1f - REST_KEEP) * steady
        val (tx, ty) = shape(pullX * keep, pullY * keep)
        // hysteresis: ignore tiny changes so the eyes do not tremble on the wrist
        if (hypot(tx - targetX, ty - targetY) > HYSTERESIS || (tx == 0f && ty == 0f)) { targetX = tx; targetY = ty }

        var rem = dt.coerceAtMost(0.1f)
        val damp = 2f * DAMPING * sqrt(STIFFNESS)
        while (rem > 0f) {
            val st = minOf(rem, 1f / 240f)
            vx += (STIFFNESS * (targetX - x) - damp * vx) * st
            vy += (STIFFNESS * (targetY - y) - damp * vy) * st
            x += vx * st; y += vy * st
            rem -= st
        }
    }

    companion object {
        /** Gravity low-pass: smooths wrist tremor, still follows a tilt in a blink. */
        const val GRAVITY_TAU = 0.12f
        /** How long a held pose takes to become the new rest. */
        const val REST_TAU = 5f
        /** Share of a steady pull the eyes keep once it has become the rest. */
        const val REST_KEEP = 0.4f
        /** Radial dead zone (≈ 4° of tilt) and the gain that maps ≈ 40° to a full look. */
        const val DEAD_ZONE = 0.07f
        const val GAIN = 1.7f
        const val HYSTERESIS = 0.025f
        /** A soft, slightly slow spring: the eyes are heavy and overshoot a little. */
        const val STIFFNESS = 45f
        const val DAMPING = 0.36f
        /** Acceleration beyond gravity (m/s²) that counts as a jolt, and how close jolts may come. */
        const val JOLT = 8f
        const val JOLT_GAP = 0.25f
        const val SLOSH = 2.5f
        /** Three jolts within this window is a shake. */
        const val SHAKE_JOLTS = 3
        const val SHAKE_WINDOW = 1.2f
        const val SHAKE_GAP = 2f

        /** Dead zone, gain and a limit of one, keeping the direction. */
        fun shape(px: Float, py: Float): Pair<Float, Float> {
            val len = hypot(px, py)
            if (len <= DEAD_ZONE) return 0f to 0f
            val out = ((len - DEAD_ZONE) * GAIN).coerceAtMost(1f)
            return px / len * out to py / len * out
        }
    }
}
