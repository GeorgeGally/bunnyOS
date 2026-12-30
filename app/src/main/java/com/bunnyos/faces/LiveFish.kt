package com.bunnyos.faces

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.atan
import kotlin.math.max
import kotlin.math.min

/**
 * The Fish clock in the app: the face as the watch has it, with its sea worked out by [WaterSim] instead of played back.
 * The sea sloshes as the watch leans and turns, travels as waves, turns round at the glass and settles, and the fish
 * rides it ([FishRide]). Like the Water clock it steps only while it is drawn: behind another page or in always-on,
 * nothing runs.
 *
 * Its colours are the face's own, read from watchface.xml: the sky is the system colour and the sea goes with it.
 */
internal class LiveFish private constructor(private val face: WornFace, private val sky: Int, private val sea: Int) :
    ClockLook, WornFace.Stage {
    val sim = WaterSim()
    private val ride = FishRide(sim)
    private val behind = FaceContrast.mix(sea, Color.BLACK, 22)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val water = Path()
    private val crest = Path()
    private var drawnAt = 0L

    override val moves get() = true
    override fun feel(x: Float, y: Float, z: Float) = sim.feel(x, y, z)
    override fun turn(x: Float, y: Float, z: Float) = sim.turn(x, y, z)

    override fun draw(canvas: Canvas, size: Float, alpha: Float, hour: Int, minute: Int, second: Int, fraction: Float) {
        val began = System.nanoTime()
        // back after time away, the water is as it was left, not a storm of missed time
        if (drawnAt != 0L) {
            val seconds = (began - drawnAt) / 1e9f
            sim.run(seconds)
            ride.step(min(seconds, 0.1f))
        }
        drawnAt = began
        face.stage = this
        face.draw(canvas, size, alpha, hour, minute, second, fraction)
    }

    override fun drawAmbient(canvas: Canvas, size: Float, hour: Int, minute: Int, driftX: Float, driftY: Float): Boolean {
        drawnAt = 0L
        return face.drawAmbient(canvas, size, hour, minute, driftX, driftY)
    }

    override fun group(canvas: Canvas, name: String, draw: () -> Unit) {
        when (name) {
            "pond" -> pond(canvas)
            "swim" -> {
                canvas.save()
                canvas.translate(ride.x, ride.y)
                canvas.rotate(ride.angle, FishRide.HOME_X, FishRide.HOME_Y)
                draw()
                canvas.restore()
            }
            else -> draw()
        }
    }

    /** The sky, and the sea under it as the sim has it: the water behind darker, the drops, the water in front, its light. */
    private fun pond(canvas: Canvas) {
        paint.style = Paint.Style.FILL
        paint.color = sky
        canvas.drawRect(0f, 0f, WaterSim.WIDTH, WaterSim.WIDTH, paint)
        sim.trace(water, crest, SHINE) { sim.surfaceBehind(it, FishRide.LEVEL) }
        paint.color = behind
        canvas.drawPath(water, paint)
        paint.color = sea
        for (drop in sim.drops) if (drop.alive) canvas.drawCircle(drop.x, sim.dropY(drop, FishRide.LEVEL), drop.size / 2f, paint)
        sim.trace(water, crest, SHINE) { sim.surface(it, FishRide.LEVEL) }
        canvas.drawPath(water, paint)
        paint.color = Color.WHITE
        paint.alpha = SHINE_ALPHA
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = SHINE
        paint.strokeCap = Paint.Cap.ROUND
        canvas.drawPath(crest, paint)
        paint.style = Paint.Style.FILL
        paint.alpha = 255
    }

    companion object {
        private const val SHINE = 4f
        private const val SHINE_ALPHA = 70

        /** Reads the face in system colour number [colour]; slow, so never on the main thread. */
        fun load(context: Context, colour: Int): LiveFish {
            val face = WornFace.load(context, FaceChoice.FISH, colour)
            val pond = face.scene.all().first { it.tag == "Group" && it["name"] == "pond" }
            val fills = pond.all().filter { it.tag == "Fill" }.map { it.color }.toList()
            return LiveFish(face, fills.first(), fills.last())
        }
    }
}

/**
 * The fish, carried by the water of [sim]. It rides up and down with the surface over it and never comes out of it,
 * drifts the way the water runs when the watch leans, comes home when it is level, and tilts with the slope. Its place
 * is how far it is from home, in face units, x right and y down.
 */
internal class FishRide(private val sim: WaterSim) {
    var x = 0f; private set
    var y = 0f; private set
    /** Its tilt, in degrees. */
    var angle = 0f; private set
    var speed = 0f; private set
    private var sink = 0f
    private var spare = 0f

    fun step(seconds: Float) {
        spare += seconds
        while (spare >= DT) { once(); spare -= DT }
    }

    /** Where the surface is over the fish now, down the face. */
    fun surfaceOver(): Float = sim.surface(column(HOME_X + x), LEVEL)

    private fun once() {
        val i = column(HOME_X + x)
        val a = max(i - REACH, 0); val b = min(i + REACH, WaterSim.N - 1)
        val left = sim.surface(a, LEVEL); val right = sim.surface(b, LEVEL)
        // of the water itself, not of the swell drawn on it: down the face to the right is positive, water heaped on the left
        val slope = (sim.height[a] - sim.height[b]) / (sim.across(b) - sim.across(a))
        speed += (-slope * PUSH - HOME * x - DRAG * speed) * DT
        x = (x + speed * DT).coerceIn(-ROOM, ROOM)
        if (x == -ROOM || x == ROOM) speed = 0f
        // with the level, a little, never up into the time, but always under the surface and over the foot of the face
        val over = (left + right + sim.surface(i, LEVEL)) / 3f
        val wish = max(max((over - LEVEL) * FOLLOW, -RISE), over + UNDER - TOP).coerceAtMost(FLOOR)
        sink += ((wish - y) * BOB - BOB_DRAG * sink) * DT
        y = max(y + sink * DT, over + UNDER - TOP).coerceAtMost(FLOOR)
        angle += ((Math.toDegrees(atan(slope.toDouble())).toFloat() * LEAN).coerceIn(-MAX_TILT, MAX_TILT) - angle) * (TILT_RATE * DT)
    }

    private fun column(at: Float) = (at / WaterSim.DX).toInt().coerceIn(0, WaterSim.N - 1)

    companion object {
        /** As the face has them (tools/generate-watchface-styles.py): the still surface, and the fish at home. */
        const val LEVEL = 110f
        const val HOME_X = 207f
        const val HOME_Y = 336f
        /** The top of the fish at home, its fin included, and how far under the surface that always stays. */
        private const val TOP = 252f
        private const val UNDER = 16f
        /** How far down it can go before it would leave the foot of the face, and how far to each side. */
        private const val FLOOR = 24f
        /** How far over home it may rise: its bubbles stay under the digits. */
        private const val RISE = 4f
        private const val ROOM = 80f
        private const val DT = 1f / 120f
        private const val REACH = 4
        private const val PUSH = 900f
        private const val HOME = 1.2f
        private const val DRAG = 1.6f
        private const val FOLLOW = 0.5f
        private const val BOB = 30f
        private const val BOB_DRAG = 7f
        private const val LEAN = 0.7f
        private const val MAX_TILT = 25f
        private const val TILT_RATE = 6f
    }
}
