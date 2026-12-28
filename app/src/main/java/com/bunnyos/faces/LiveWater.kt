package com.bunnyos.faces

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

/** A look of the clock in the app: drawn every frame, and told of the watch's movement if it [moves]. */
internal interface ClockLook {
    /** The look answers to the watch being moved, so it wants [feel] and [turn] while it is on show. */
    val moves: Boolean
    /** A reading of the accelerometer, in m/s². */
    fun feel(x: Float, y: Float, z: Float)
    /** A reading of the gyroscope, in radians a second. */
    fun turn(x: Float, y: Float, z: Float) {}
    fun draw(canvas: Canvas, size: Float, alpha: Float, hour: Int, minute: Int, second: Int, fraction: Float)
    /** The look in always-on, shifted by the drift that spares the screen; false leaves it to the clock's own. */
    fun drawAmbient(canvas: Canvas, size: Float, hour: Int, minute: Int, driftX: Float, driftY: Float) = false
}

/**
 * The Water clock in the app: [WaterSim] drawn live, the glass the system colour and the water its candy, with the time
 * in the fat digits of the watch face. The digits are solid things standing in the glass, white on a dark colour and ink
 * on a light one, and the water is never drawn over them: it is drawn first and the digits last, whole and opaque, with
 * a rim that keeps them readable where the water stands round them. The sim has their very shapes as walls ([WaterSim.stand]), so the water flows round them.
 *
 * The water runs only while it is drawn: a clock that is not on show, or a watch in always-on, steps nothing.
 */
internal class LiveWater private constructor(
    private val colour: Int,
    private val digits: Map<Char, Glyph>,
    private val line: Map<Char, Glyph>,
    /** The captain: "make an analogue version of the water watch face". Hands instead of digits; no walls in the water. */
    private val analog: Boolean = false,
) : ClockLook {
    class Glyph(val picture: Bitmap, val width: Float, val height: Float)

    val sim = WaterSim()
    /** The hands reach into the water: hour, minute and the sweeping second. The captain: "the water should react to the hands". */
    private val wet = if (analog) listOf(WaterHands.HOUR, WaterHands.MINUTE, WaterHands.SECOND).map { WaterSim.Hand(it.first) } else emptyList()
    /** The hands as they look under the water: a little of its colour in them. */
    private val underInk = FaceContrast.mix(Color.WHITE, frontOf(colour), WaterHands.UNDER)
    private val front = frontOf(colour)
    private val back = backOf(colour)
    private val rimColour = if (FaceContrast.isDark(colour)) FaceContrast.mix(colour, Color.BLACK, 45) else Color.WHITE
    /** The time as it stands in the glass: rim, then digits, drawn once a minute. */
    private val stamp = Bitmap.createBitmap(STAMP_W, STAMP_H, Bitmap.Config.ARGB_8888)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = android.graphics.PorterDuffColorFilter(rimColour, android.graphics.PorterDuff.Mode.SRC_IN)
    }
    private val crest = Path()
    private var standing = ""
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val water = Path()
    private val box = RectF()
    private var drawnAt = 0L
    private var frames = 0
    /** How long a frame takes to step and draw, in milliseconds, smoothed. */
    var frameMs = 0f; private set

    override val moves get() = true
    override fun feel(x: Float, y: Float, z: Float) = sim.feel(x, y, z)
    override fun turn(x: Float, y: Float, z: Float) = sim.turn(x, y, z)

    override fun draw(canvas: Canvas, size: Float, alpha: Float, hour: Int, minute: Int, second: Int, fraction: Float) {
        val began = System.nanoTime()
        if (analog) {
            if (sim.hands.isEmpty()) { sim.hands += wet; sim.handsResting = LEVEL }
            for ((hand, angle) in wet.zip(angles(hour, minute, second + fraction))) hand.angle = angle
        }
        // a clock that was away comes back to the water as it left it, not to a storm of missed time
        if (drawnAt != 0L) sim.run((began - drawnAt) / 1e9f)
        drawnAt = began
        val layer = if (alpha < 1f) canvas.saveLayerAlpha(0f, 0f, size, size, (alpha * 255).toInt()) else canvas.save()
        canvas.scale(size / SIZE, size / SIZE)
        paint.style = Paint.Style.FILL
        paint.color = colour
        canvas.drawRect(0f, 0f, SIZE, SIZE, paint)
        val time = "%d:%02d".format(java.util.Locale.ROOT, if (hour % 12 == 0) 12 else hour % 12, minute)

        if (!analog && time != standing) { standing = time; stand(time) }

        sim.trace(water, crest, SHINE) { sim.surfaceBehind(it, LEVEL) }
        paint.color = back
        canvas.drawPath(water, paint)
        paint.color = front
        for (drop in sim.drops) if (drop.alive) canvas.drawCircle(drop.x, sim.dropY(drop, LEVEL), drop.size / 2f, paint)
        sim.trace(water, crest, SHINE) { sim.surface(it, LEVEL) }
        canvas.drawPath(water, paint)
        // light on the surface
        paint.color = Color.WHITE
        paint.alpha = SHINE_ALPHA
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = SHINE
        paint.strokeCap = Paint.Cap.ROUND
        canvas.drawPath(crest, paint)
        paint.style = Paint.Style.FILL
        paint.alpha = 255
        // the digits last, whole: no water is ever over them
        if (analog) {
            drawRings(canvas)
            drawHands(canvas, hour, minute, second + fraction, asleep = false)
            // under the waterline the hands take on a little of the water's colour
            canvas.save()
            canvas.clipPath(water)
            drawHands(canvas, hour, minute, second + fraction, asleep = false, ink = underInk)
            canvas.restore()
        }
        else {
            box.set(0f, STAMP_Y, SIZE, STAMP_Y + SIZE * STAMP_H / STAMP_W)
            canvas.drawBitmap(stamp, null, box, paint)
        }
        canvas.restoreToCount(layer)
        frameMs += ((System.nanoTime() - began) / 1e6f - frameMs) * 0.05f
        // a debug build says what a frame of water costs on this watch, every five seconds or so
        if (com.bunnyos.BuildConfig.DEBUG && ++frames % 300 == 0) android.util.Log.d("bunnyOS.water", "a frame of water takes %.2f ms".format(frameMs))
    }

    /**
     * The water lies still, in outline as every face is asleep. The captain: "its the one thin line that looks bad". So
     * the surface is a soft rolling wave: two thin staggered curves in the water's own dim colour, fading out towards
     * the edges ([AsleepWater.WAVE]), under the time in outline. Few pixels lit, so it can stay on all day.
     */
    override fun drawAmbient(canvas: Canvas, size: Float, hour: Int, minute: Int, driftX: Float, driftY: Float): Boolean {
        drawnAt = 0L
        canvas.drawColor(Color.BLACK)
        canvas.save()
        canvas.translate(driftX * size / 60f, driftY * size / 60f) // as the clock's own always-on drifts
        canvas.scale(size / SIZE, size / SIZE)
        val dim = FaceContrast.mix(front, Color.BLACK, AMBIENT_SURFACE)
        if (AsleepWater.style != AsleepWater.NONE) drawWaves(canvas, dim, AsleepWater.waves(AsleepWater.style))
        if (AsleepWater.style == AsleepWater.FISH) drawFish(canvas, dim)
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = Color.WHITE
        if (analog) drawHands(canvas, hour, minute, 0f, asleep = true)
        else write(canvas, line, "%d:%02d".format(java.util.Locale.ROOT, if (hour % 12 == 0) 12 else hour % 12, minute), 0f, 255, paint)
        canvas.restore()
        return true
    }

    /**
     * The hour and minute hands, round at both ends: white with a dark edge, so they read over the glass and under the
     * water alike, drawn over everything. Asleep, the same hands in thin grey outline.
     */
    /** Hour, minute and second hand, in degrees clockwise from 12. */
    private fun angles(hour: Int, minute: Int, second: Float): List<Float> {
        val m = minute + second / 60f
        return listOf((hour % 12 + m / 60f) * 30f, m * 6f, second * 6f)
    }

    /** Where a hand meets the surface, two flat rings spread from it and fade, one after the other. */
    private fun drawRings(canvas: Canvas) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.4f
        paint.color = Color.WHITE
        for (hand in wet) {
            val x = hand.crossing
            if (x.isNaN()) continue
            val i = (x / WaterSim.DX).toInt().coerceIn(0, WaterSim.N - 1)
            val y = sim.surface(i, LEVEL)
            for (k in 0 until 2) {
                val p = ((sim.time / WaterHands.RING_S + k * 0.5) % 1.0).toFloat()
                val r = 8f + 34f * p
                paint.alpha = (WaterHands.RING_ALPHA * (1f - p)).toInt()
                box.set(x - r, y - r * 0.22f, x + r, y + r * 0.22f)
                canvas.drawOval(box, paint)
            }
        }
        paint.alpha = 255
        paint.style = Paint.Style.FILL
    }

    private fun drawHands(canvas: Canvas, hour: Int, minute: Int, second: Float, asleep: Boolean, ink: Int = Color.WHITE) {
        val c = SIZE / 2f
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        val turns = angles(hour, minute, second).zip(listOf(WaterHands.HOUR, WaterHands.MINUTE, WaterHands.SECOND))
        for ((angle, hand) in if (asleep) turns.take(2) else turns) {
            canvas.save()
            canvas.rotate(angle, c, c)
            val (length, width) = hand
            if (asleep) {
                paint.color = 0xFF8C8C8C.toInt(); paint.strokeWidth = width
                canvas.drawLine(c, c + WaterHands.TAIL, c, c - length, paint)
                paint.color = Color.BLACK; paint.strokeWidth = width - 4f
                canvas.drawLine(c, c + WaterHands.TAIL, c, c - length, paint)
            } else {
                paint.color = WaterHands.EDGE; paint.strokeWidth = width + 2 * WaterHands.EDGE_W
                canvas.drawLine(c, c + WaterHands.TAIL, c, c - length, paint)
                paint.color = ink; paint.strokeWidth = width
                canvas.drawLine(c, c + WaterHands.TAIL, c, c - length, paint)
            }
            canvas.restore()
        }
        paint.style = Paint.Style.FILL
        paint.color = if (asleep) 0xFF8C8C8C.toInt() else WaterHands.EDGE
        canvas.drawCircle(c, c, WaterHands.CAP, paint)
        paint.color = if (asleep) Color.BLACK else ink
        canvas.drawCircle(c, c, WaterHands.CAP - 6f, paint)
    }

    private fun drawWaves(canvas: Canvas, colour: Int, waves: List<AsleepWater.Wave>) {
        val clear = colour and 0x00FFFFFF
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = AsleepWater.THICK
        paint.strokeCap = Paint.Cap.ROUND
        for (w in waves) {
            paint.shader = android.graphics.LinearGradient(w.from, 0f, w.to, 0f, intArrayOf(clear, colour, colour, clear),
                floatArrayOf(0f, .3f, .7f, 1f), android.graphics.Shader.TileMode.CLAMP)
            val path = android.graphics.Path()
            for ((i, pt) in w.points().withIndex()) if (i == 0) path.moveTo(pt.first, pt.second) else path.lineTo(pt.first, pt.second)
            canvas.drawPath(path, paint)
        }
        paint.shader = null
    }

    /** Option B: a small outlined fish under the wave, and a few bubbles going up from it. */
    private fun drawFish(canvas: Canvas, colour: Int) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = AsleepWater.THICK
        paint.color = colour
        val x = 300f
        val y = LOW + 44f
        canvas.drawOval(x - 17f, y - 9f, x + 17f, y + 9f, paint)
        val tail = android.graphics.Path().apply { moveTo(x + 16f, y); lineTo(x + 30f, y - 9f); lineTo(x + 30f, y + 9f); close() }
        canvas.drawPath(tail, paint)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(x - 9f, y - 2f, 2f, paint)
        paint.style = Paint.Style.STROKE
        for ((bx, by, r) in listOf(Triple(x - 27f, y - 6f, 4f), Triple(x - 38f, y - 20f, 5.5f), Triple(x - 31f, y - 34f, 3.5f))) canvas.drawCircle(bx, by, r, paint)
    }

    /** Draws the time into [stamp] and stands its shape in the water. Once a minute. */
    private fun stand(time: String) {
        stamp.eraseColor(Color.TRANSPARENT)
        val canvas = Canvas(stamp)
        canvas.scale(STAMP_W / SIZE, STAMP_W / SIZE)
        canvas.translate(0f, -STAMP_Y)
        // the rim: the digits' own shape in a colour that parts them from the water, a little to every side
        for (k in 0 until 12) {
            val turn = k * (2.0 * Math.PI / 12.0)
            canvas.save()
            canvas.translate((RIM * kotlin.math.cos(turn)).toFloat(), (RIM * kotlin.math.sin(turn)).toFloat())
            write(canvas, digits, time, 0f, 255, rim)
            canvas.restore()
        }
        write(canvas, digits, time, 0f, 255, paint)
        // a cell of the glass is digit where the stamp is: rim and all, so the water stops at what is seen
        val unit = STAMP_W / SIZE
        sim.stand(LEVEL) { x, y ->
            val px = (x * unit).toInt(); val py = ((y - STAMP_Y) * unit).toInt()
            px in 0 until STAMP_W && py in 0 until STAMP_H && Color.alpha(stamp.getPixel(px, py)) > 127
        }
    }

    private fun write(canvas: Canvas, font: Map<Char, Glyph>, text: String, down: Float, alpha: Int, with: Paint) {
        val glyphs = text.mapNotNull { font[it] }
        fun wide(g: Glyph) = g.width * DIGITS / g.height
        var x = (SIZE - glyphs.sumOf { wide(it).toDouble() }.toFloat()) / 2f
        with.color = Color.BLACK
        with.alpha = alpha
        for (g in glyphs) {
            box.set(x, TIME_Y - DIGITS / 2f + down, x + wide(g), TIME_Y + DIGITS / 2f + down)
            canvas.drawBitmap(g.picture, null, box, with)
            x += wide(g)
        }
        with.alpha = 255
    }

    companion object {
        private const val SIZE = 450f
        /** As the watch face has them (tools/generate-watchface-styles.py): the still surface, the always-on line, the digits. */
        const val LEVEL = 246f
        const val LOW = 304f
        /** How far towards black the always-on surface line is. */
        private const val AMBIENT_SURFACE = 52
        const val TIME_Y = 220f
        const val DIGITS = 110f
        /** The dark rim round the digits, in face units. */
        const val RIM = 4f
        /** The light on the surface: its width and its strength. */
        const val SHINE = 4f
        const val SHINE_ALPHA = 70
        /** The picture of the time: the band of the face the digits stand in, at the size of a 450 px watch. */
        private const val STAMP_W = 450
        private const val STAMP_H = 130
        private const val STAMP_Y = TIME_Y - 65f

        /** The water in front, the system colour's candy, and the water behind it, a paler wash of the same candy. */
        fun frontOf(colour: Int) = com.bunnyos.Candy.behind(colour)
        fun backOf(colour: Int) = FaceContrast.mix(frontOf(colour), Color.WHITE, 40)

        /** Reads the digits of the watch face in system colour number [colour]; slow, so never on the main thread. */
        fun load(context: Context, colour: Int, analog: Boolean = false): LiveWater {
            val assets = context.assets
            val fonts = assets.open("watchface/watchface.xml").use { FaceFile.read(it, FaceChoice.WATER.mode, colour) }.fonts
            val paths = assets.list("watchface").orEmpty().associateBy { it.substringBeforeLast('.') }
            fun font(name: String) = fonts.getValue(name).entries.associate { (ch, node) ->
                val picture = assets.open("watchface/${paths.getValue(node["resource"])}").use { checkNotNull(BitmapFactory.decodeStream(it)) { node["resource"] } }
                ch.single() to Glyph(picture, node.num("width"), node.num("height"))
            }
            val system = FaceColours.all.getValue(colour)
            return LiveWater(system, font(if (FaceContrast.isDark(system)) "fat_white" else "fat_ink"), font("fat_line"), analog)
        }
    }
}

/**
 * The water under a surface of the sim, as one smooth shape down to the foot of the face, into [water], and the surface
 * alone, [shine] under it, into [crest]. Face units, 450 across.
 */
internal inline fun WaterSim.trace(water: Path, crest: Path, shine: Float, surface: (Int) -> Float) {
    val size = WaterSim.WIDTH
    water.rewind()
    crest.rewind()
    var x = 0f
    var y = surface(0)
    water.moveTo(-20f, size + 20f)
    water.lineTo(-20f, y)
    water.lineTo(x, y)
    crest.moveTo(x, y + shine)
    for (i in 0 until WaterSim.N) {
        val nx = across(i)
        val ny = surface(i)
        // through the middle of each pair of columns, bent at the columns: no corners
        water.quadTo(x, y, (x + nx) / 2f, (y + ny) / 2f)
        crest.quadTo(x, y + shine, (x + nx) / 2f, (y + ny) / 2f + shine)
        x = nx; y = ny
    }
    water.lineTo(size + 20f, y)
    crest.lineTo(size, y + shine)
    water.lineTo(size + 20f, size + 20f)
    water.close()
}

/**
 * The Water's always-on surface, in face units (450 across), shared with the watch face (tools/generate-watchface-styles.py
 * draws the same two curves). [style] is which of the captain's three options is shown: [WAVE] until he picks.
 */
internal object AsleepWater {
    const val WAVE = "a"
    const val FISH = "b"
    const val NONE = "c"
    var style = WAVE
    const val THICK = 2.6f

    /** One curve: from [from] to [to] across, about [y], rising and falling by [amp] once every [length]. */
    data class Wave(val from: Float, val to: Float, val y: Float, val amp: Float, val length: Float, val phase: Float) {
        fun points(step: Float = 6f): List<Pair<Float, Float>> {
            val n = ((to - from) / step).toInt().coerceAtLeast(1)
            return (0..n).map { i ->
                val x = from + (to - from) * i / n
                x to y + amp * kotlin.math.sin(2.0 * Math.PI * x / length + phase).toFloat()
            }
        }
    }

    /** Option A, two staggered curves; option B, the upper one alone over the fish. */
    fun waves(style: String): List<Wave> {
        val upper = Wave(40f, 410f, LiveWater.LOW, 5f, 150f, 0f)
        val lower = Wave(95f, 355f, LiveWater.LOW + 15f, 4f, 150f, Math.PI.toFloat())
        return if (style == FISH) listOf(upper) else listOf(upper, lower)
    }
}

/** The analogue Water's hands, in face units, as the watch face has them (tools/generate-watchface-styles.py). */
internal object WaterHands {
    /** Length from the middle, and width. */
    val HOUR = 100f to 24f
    val MINUTE = 152f to 17f
    /** The sweeping second hand, thin, so the water has something moving through it all the time. */
    val SECOND = 172f to 6f
    /** How much of the water's colour the hands take on under it, in percent. */
    const val UNDER = 30
    /** A ring takes this long to spread out and fade, in seconds. */
    const val RING_S = 1.4
    const val RING_ALPHA = 150f
    const val TAIL = 16f
    const val CAP = 14f
    const val EDGE = 0xFF2A2023.toInt()
    const val EDGE_W = 4f
}
