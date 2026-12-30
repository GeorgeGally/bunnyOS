package com.bunnyos.faces

import android.content.Context
import android.graphics.Canvas
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min

/**
 * One loose googly pupil: a little weight rolling in its eye. The captain: "googly eyes now erratic and not smooth".
 *
 * The watch face moves its pupils by restarting a curve at every reading, which in the app read as twitching. Here the
 * pupil is a thing with a speed of its own, stepped by the real time between frames: gravity in the face's own plane
 * pulls it (the readings smoothed first, so the sensor's trembling never shows), the air slows it a little, and at the
 * rim of the white it bounces back softly and rolls along it. Its speed never jumps, so it only ever moves smoothly. A
 * shake is the part of the reading that changes fast, and throws it about.
 *
 * Face units; [room] is how far its middle can go from the eye's.
 */
internal class GooglyPupil(private val room: Float, private val heavy: Float = 1f) {
    var x = 0f; private set
    var y = 0f; private set
    private var vx = 0f
    private var vy = 0f
    /** The newest reading in the face's plane (x right, y down), the same smoothed, and smoothed slowly. */
    private var rawX = 0f
    private var rawY = 0f
    private var pullX = 0f
    private var pullY = 0f
    private var slowX = 0f
    private var slowY = 0f
    private var heard = false

    /** A reading of the accelerometer, in m/s²: the left side of the watch down (+x) pulls the pupil left. */
    fun feel(ax: Float, ay: Float, @Suppress("UNUSED_PARAMETER") az: Float) {
        rawX = -ax; rawY = ay
        if (!heard) { pullX = rawX; pullY = rawY; slowX = rawX; slowY = rawY; heard = true }
    }

    /** Lets [seconds] of real time pass, in small steps; a long gap (the clock was away) counts as a tenth of a second. */
    fun step(seconds: Float) {
        var left = min(seconds, 0.1f)
        while (left > 0f) {
            val dt = min(left, STEP)
            tick(dt)
            left -= dt
        }
    }

    private fun tick(dt: Float) {
        val smooth = 1f - exp(-dt / SMOOTH)
        pullX += (rawX - pullX) * smooth; pullY += (rawY - pullY) * smooth
        val slow = 1f - exp(-dt / SLOW)
        slowX += (rawX - slowX) * slow; slowY += (rawY - slowY) * slow
        // gravity in the face's plane, and a shake: what the reading does beyond its slow drift
        val scale = room * PULL / heavy
        val fx = scale * (pullX + SHAKE * (pullX - slowX))
        val fy = scale * (pullY + SHAKE * (pullY - slowY))
        val drag = exp(-DRAG * heavy * dt)
        vx = (vx + fx * dt) * drag
        vy = (vy + fy * dt) * drag
        x += vx * dt; y += vy * dt
        // the rim: it is put back on it, bounces off it softly, and rolls along it
        val out = hypot(x, y)
        if (out > room) {
            val nx = x / out; val ny = y / out
            x = nx * room; y = ny * room
            val towards = vx * nx + vy * ny
            if (towards > 0f) { vx -= (1f + BOUNCE) * towards * nx; vy -= (1f + BOUNCE) * towards * ny }
            val roll = exp(-ROLL * dt)
            vx *= roll; vy *= roll
        }
    }

    companion object {
        const val STEP = 1f / 240f
        /** The sensor's trembling is gone after this long; a real movement is felt at once. */
        private const val SMOOTH = 0.06f
        private const val SLOW = 0.3f
        /** How hard gravity pulls, in rooms a second squared for each m/s² of pull in the face's plane. */
        private const val PULL = 3.8f
        /** A shake is felt far harder than a lean, as a real one is: the eye is thrown about round its pupil. */
        private const val SHAKE = 5f
        /** The air: a pupil keeps most of its speed for a second, so it rolls on loose. */
        private const val DRAG = 1.6f
        /** What is left of its speed into the rim after it bounces back off it. */
        private const val BOUNCE = 0.45f
        private const val ROLL = 2.5f
    }
}

/**
 * The Googly and the Egg in the app: the face as the watch has it, with its pupils as [GooglyPupil]s instead of the
 * face's curves. The face is told the watch lies flat, so its own pupils stay in the middle, and each group named
 * [group] is moved to where its pupil has rolled: two, one for each eye, on the Googly; one carrying both on the Egg.
 * Asleep it is the face's own: the pupils still.
 */
internal class LiveGoogly private constructor(private val face: WornFace, private val group: String, private val pupils: List<GooglyPupil>) :
    ClockLook, WornFace.Stage {
    private var drawnAt = 0L
    private var drawn = 0

    override val moves get() = true
    override fun feel(x: Float, y: Float, z: Float) { for (p in pupils) p.feel(x, y, z) }

    override fun draw(canvas: Canvas, size: Float, alpha: Float, hour: Int, minute: Int, second: Int, fraction: Float) {
        val now = System.nanoTime()
        if (drawnAt != 0L) for (p in pupils) p.step((now - drawnAt) / 1e9f)
        drawnAt = now
        drawn = 0
        face.stage = this
        face.draw(canvas, size, alpha, hour, minute, second, fraction)
    }

    override fun drawAmbient(canvas: Canvas, size: Float, hour: Int, minute: Int, driftX: Float, driftY: Float): Boolean {
        drawnAt = 0L
        return face.drawAmbient(canvas, size, hour, minute, driftX, driftY)
    }

    override fun group(canvas: Canvas, name: String, draw: () -> Unit) {
        if (name != group) return draw()
        val p = pupils[min(drawn++, pupils.size - 1)]
        canvas.save()
        canvas.translate(p.x, p.y)
        draw()
        canvas.restore()
    }

    companion object {
        /** The rooms the pupils have, as tools/face_googly.py and tools/generate-watchface-styles.py draw them. */
        val GOOGLY_ROOMS = listOf(92f - 3.5f - 40f, 80f - 3.5f - 35f)
        const val EGG_ROOM = 17f - 8f - 1.5f

        fun load(context: Context, choice: FaceChoice, colour: Int): LiveGoogly {
            val face = WornFace.load(context, choice, colour)
            // the face's own pupils lie still in the middle: these move them
            face.feel(0f, 0f, 9.8f, 0L)
            return if (choice == FaceChoice.EGG) LiveGoogly(face, "pupils", listOf(GooglyPupil(EGG_ROOM)))
            // the two eyes are not quite alike, so they never move as one
            else LiveGoogly(face, "pupil", listOf(GooglyPupil(GOOGLY_ROOMS[0]), GooglyPupil(GOOGLY_ROOMS[1], heavy = 1.15f)))
        }
    }
}
