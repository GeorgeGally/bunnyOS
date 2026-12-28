package com.bunnyos.game

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.CornerPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import com.bunnyos.R
import kotlin.math.atan2
import kotlin.math.sin
import kotlin.random.Random

private const val PAPER = 0xffffedcf.toInt()
private const val KERB_RED = 0xffd45443.toInt()
internal const val TRACK_WIDTH = 1000f
/** The painted lines the hero leaves behind its back wheels. */
internal const val TRAIL = 0xffefddc5.toInt()
private const val EDGE = RaceTrack.LEFT * TRACK_WIDTH - RaceTrack.CAR_WIDTH * TRACK_WIDTH / 2f - 6f
private const val SEGMENT = 32f
private const val POINTS_BEZEL_START = 221f
private const val SPEED_BEZEL_START = 281f
private const val BEZEL_SWEEP = 38f
private const val UNIT_SIZE = 36f
private const val SPEED_GOLD = 0xffffce62.toInt()

private data class TyreMark(val x: Float, val distance: Float)

internal class RaceScene(private val game: RaceGame) {
    var best = 0
    var onStart: () -> Unit = {}
    var haptic: (Boolean) -> Unit = {}

    // the splash draws with the same art, track and type
    lateinit var hero: Bitmap; private set
    lateinit var rivals: List<Bitmap>; private set
    private lateinit var shadow: Bitmap
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val path = Path()
    private val rect = RectF()
    private val marks = ArrayDeque<TyreMark>()
    val headline: Typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD_ITALIC)
    private val caption = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val instrumentOuterEdge = RectF(32f, 32f, 968f, 968f)
    private val instrumentInnerEdge = RectF(195f, 195f, 805f, 805f)
    private val speedScale = RectF(45f, 45f, 955f, 955f)
    private val instrumentBaseline = RectF(150f, 150f, 850f, 850f)
    private val pointsText = Path().apply { addArc(instrumentBaseline, POINTS_BEZEL_START, BEZEL_SWEEP) }
    private val speedText = Path().apply { addArc(instrumentBaseline, SPEED_BEZEL_START, BEZEL_SWEEP) }
    private val pointsBezel = instrumentBezel(POINTS_BEZEL_START)
    private val speedBezel = instrumentBezel(SPEED_BEZEL_START)
    private val bezelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xaf551c23.toInt()
        pathEffect = CornerPathEffect(8f)
    }
    private val instrumentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val asphalt = LinearGradient(0f, 1000f, 1000f, 0f, 0xffac2728.toInt(), 0xffcf3d30.toInt(), Shader.TileMode.CLAMP)
    private val grain by lazy {
        val random = Random(68)
        val pixels = IntArray(192 * 192) {
            val ink = if (random.nextBoolean()) 0 else 255
            Color.argb(random.nextInt(3, 20), ink, ink, ink)
        }
        BitmapShader(Bitmap.createBitmap(pixels, 192, 192, Bitmap.Config.ARGB_8888), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }

    fun loadArt(resources: Resources) {
        hero = BitmapFactory.decodeResource(resources, R.drawable.circuit_race)
        rivals = listOf(R.drawable.circuit_rival, R.drawable.circuit_ochre, R.drawable.circuit_jade).map {
            BitmapFactory.decodeResource(resources, it)
        }
        shadow = BitmapFactory.decodeResource(resources, R.drawable.circuit_shadow)
    }

    fun drag(x: Float) = game.steerTo(x)

    fun scroll(dir: Int) = game.nudge(dir)

    fun tap() {
        if (game.phase == CircuitPhase.HOME || (game.phase == CircuitPhase.CRASHED && game.crashTime > 0.45f)) {
            marks.clear()
            onStart()
        }
    }

    fun crash() = haptic(true)

    fun update() {
        if (game.phase != CircuitPhase.PLAYING) return
        val last = marks.lastOrNull()
        if (last != null && game.distance < last.distance) marks.clear()
        if (marks.isEmpty() || game.distance - marks.last().distance >= 0.005f) {
            marks.addLast(TyreMark(game.x, game.distance))
        }
        while (marks.isNotEmpty() && game.distance - marks.first().distance > 0.5f) marks.removeFirst()
    }

    fun draw(scope: DrawScope) = with(scope) {
        drawIntoCanvas {
            val canvas = it.nativeCanvas
            canvas.save()
            val scale = size.minDimension / TRACK_WIDTH
            canvas.translate((size.width - size.minDimension) / 2f, (size.height - size.minDimension) / 2f)
            canvas.scale(scale, scale)
            val home = game.phase == CircuitPhase.HOME
            val distance = if (home) 0f else game.distance * TRACK_WIDTH
            drawTrack(canvas, distance)
            drawTrail(canvas, home, distance)
            drawGrain(canvas)
            if (home) {
                drawCar(canvas, hero, 500f, 605f, 253f, 380f, 0f)
                label(canvas, "RACE", 300f, 126f, headline)
                label(canvas, "TAP TO START", 345f, 28f, caption)
            } else {
                val w = RaceTrack.CAR_WIDTH * TRACK_WIDTH
                val h = RaceTrack.CAR_LENGTH * TRACK_WIDTH
                game.rival?.let { car ->
                    val y = (RaceTrack.PLAYER_Y - (car.distance - game.distance)) * TRACK_WIDTH
                    if (y < -h || y > TRACK_WIDTH + h) return@let
                    val nose = bend(y - h / 2f, distance)
                    val tail = bend(y + h / 2f, distance)
                    val heading = Math.toDegrees(atan2(nose - tail, h).toDouble()).toFloat()
                    drawCar(canvas, rivals[car.theme], car.x * TRACK_WIDTH + bend(y, distance), y, w, h, heading)
                }
                val crash = game.phase == CircuitPhase.CRASHED
                val spin = if (crash) game.crashTime / 0.6f else 0f
                val y = RaceTrack.PLAYER_Y * TRACK_WIDTH + spin * 22f
                drawCar(canvas, hero, game.x * TRACK_WIDTH + bend(y, distance), y, w, h, game.lean * 7f + spin * 25f)
                if (crash) {
                    if (best > 0) label(canvas, "BEST  $best", 282f, 36f, caption)
                    label(canvas, "RACE OVER", 372f, 92f, headline)
                    label(canvas, "TAP TO RESTART", 430f, 36f, caption)
                }
                drawInstruments(canvas)
            }
            canvas.restore()
        }
    }

    // The course and its kerbs share one world coordinate, so a painted block stays on its bend.
    fun bend(y: Float, distance: Float) = 23f * sin((y - distance) * 0.0035f)

    private fun band(canvas: Canvas, left: Float, right: Float, start: Float, end: Float, distance: Float, color: Int) {
        path.rewind()
        path.moveTo(left + bend(start, distance), start)
        var y = start + SEGMENT
        while (y < end) {
            path.lineTo(left + bend(y, distance), y)
            y += SEGMENT
        }
        val shift = bend(end, distance)
        path.lineTo(left + shift, end)
        path.lineTo(right + shift, end)
        y = end - SEGMENT
        while (y > start) {
            path.lineTo(right + bend(y, distance), y)
            y -= SEGMENT
        }
        path.lineTo(right + bend(start, distance), start)
        path.close()
        paint.color = color
        canvas.drawPath(path, paint)
    }

    fun drawTrack(canvas: Canvas, distance: Float) {
        canvas.drawColor(0xff77262b.toInt())
        // Oblique paint on the outer runoff, visible only in the margins of the round face.
        paint.color = 0xff8b3535.toInt()
        paint.strokeWidth = 4f
        var stripe = distance % 40f - 100f
        while (stripe < 1100f) {
            canvas.drawLine(-30f, stripe + 70f, EDGE, stripe - 50f, paint)
            canvas.drawLine(1000f - EDGE, stripe + 70f, 1030f, stripe - 50f, paint)
            stripe += 40f
        }
        paint.shader = asphalt
        band(canvas, EDGE, 1000f - EDGE, -1f, 1001f, distance, Color.WHITE)
        paint.shader = null
        for (side in 0..1) {
            val left = if (side == 0) EDGE - 16f else 1000f - EDGE
            band(canvas, left - 3f, left + 19f, -1f, 1001f, distance, 0xff702324.toInt())
            band(canvas, left, left + 16f, -1f, 1001f, distance, KERB_RED)
            var y = distance % 116f - 116f
            while (y < 1000f) {
                band(canvas, left, left + 16f, y, y + 58f, distance, 0xffe5c6a7.toInt())
                y += 116f
            }
            val line = if (side == 0) EDGE + 6f else 1000f - EDGE - 9f
            band(canvas, line, line + 3f, -1f, 1001f, distance, 0xffeaa292.toInt())
        }
    }

    fun drawGrain(canvas: Canvas) {
        paint.shader = grain
        canvas.drawRect(0f, 0f, 1000f, 1000f, paint)
        paint.shader = null
    }

    private fun drawTrail(canvas: Canvas, home: Boolean, distance: Float) {
        val y = RaceTrack.PLAYER_Y * TRACK_WIDTH
        paint.color = TRAIL
        for (side in -1..1 step 2) {
            if (home) {
                val x = 500f + side * 61f
                canvas.drawRect(x - 48.5f, 650f, x + 48.5f, 1010f, paint)
                continue
            }
            val carWidth = RaceTrack.CAR_WIDTH * TRACK_WIDTH
            val left = carWidth * (side * 0.25f - 0.20f)
            val right = left + carWidth * 0.40f
            val centre = game.x * TRACK_WIDTH + bend(y, distance)
            path.rewind()
            path.moveTo(centre + left, y + 68f)
            for (i in marks.indices.reversed()) trailEdge(marks[i], left, y, distance)
            for (i in marks.indices) trailEdge(marks[i], right, y, distance)
            path.lineTo(centre + right, y + 68f)
            path.close()
            canvas.drawPath(path, paint)
        }
    }

    private fun trailEdge(mark: TyreMark, edge: Float, y: Float, distance: Float) {
        val markY = y + (game.distance - mark.distance) * TRACK_WIDTH
        path.lineTo(mark.x * TRACK_WIDTH + bend(markY, distance) + edge, markY + 68f)
    }

    fun drawCar(
        canvas: Canvas, bitmap: Bitmap, x: Float, y: Float, w: Float, h: Float, angle: Float,
    ) {
        canvas.save()
        canvas.rotate(angle, x, y)
        // The shadow bitmap includes a soft border around the silhouette.
        rect.set(x - w * 0.80f, y - h * 0.70f, x + w * 0.80f, y + h * 0.70f)
        paint.color = Color.WHITE
        paint.alpha = 184
        canvas.drawBitmap(shadow, null, rect, paint)
        rect.set(x - w / 2f, y - h / 2f, x + w / 2f, y + h / 2f)
        paint.alpha = 255
        canvas.drawBitmap(bitmap, null, rect, paint)
        canvas.restore()
    }

    private fun instrumentBezel(start: Float) = Path().apply {
        arcTo(instrumentOuterEdge, start, BEZEL_SWEEP, true)
        arcTo(instrumentInnerEdge, start + BEZEL_SWEEP, -BEZEL_SWEEP, false)
        close()
    }

    private fun drawInstruments(canvas: Canvas) {
        val speed = game.speedKmh
        canvas.drawPath(pointsBezel, bezelPaint)
        canvas.drawPath(speedBezel, bezelPaint)

        instrumentPaint.style = Paint.Style.STROKE
        instrumentPaint.strokeWidth = 3f
        instrumentPaint.color = 0xffad6254.toInt()
        canvas.drawArc(instrumentOuterEdge, POINTS_BEZEL_START + 1f, BEZEL_SWEEP - 2f, false, instrumentPaint)
        canvas.drawArc(instrumentOuterEdge, SPEED_BEZEL_START + 1f, BEZEL_SWEEP - 2f, false, instrumentPaint)
        instrumentPaint.strokeWidth = 5f
        for (i in 0 until 12) {
            instrumentPaint.color = if (speed >= (i + 1) * 10) SPEED_GOLD else 0xffa15a49.toInt()
            canvas.drawArc(speedScale, SPEED_BEZEL_START + 1.4f + i * 3f, 2.1f, false, instrumentPaint)
        }
        instrumentPaint.style = Paint.Style.FILL

        instrumentValue(canvas, pointsText, game.score, "PTS", 108f, PAPER)
        instrumentValue(canvas, speedText, speed, "KM/H", 108f, SPEED_GOLD)
    }

    private fun instrumentValue(canvas: Canvas, baseline: Path, value: Int, unit: String, size: Float, color: Int) {
        val text = value.toString()
        val gap = 8f
        instrumentPaint.typeface = caption
        instrumentPaint.textSize = UNIT_SIZE
        val unitWidth = instrumentPaint.measureText(unit)

        instrumentPaint.color = color
        instrumentPaint.typeface = headline
        instrumentPaint.textSize = size
        val available = 252f - unitWidth - gap
        val numberWidth = instrumentPaint.measureText(text)
        if (numberWidth > available) instrumentPaint.textSize *= available / numberWidth
        val fittedWidth = instrumentPaint.measureText(text)
        canvas.drawTextOnPath(text, baseline, -(unitWidth + gap) / 2f, 0f, instrumentPaint)

        instrumentPaint.color = PAPER
        instrumentPaint.typeface = caption
        instrumentPaint.textSize = UNIT_SIZE
        canvas.drawTextOnPath(unit, baseline, (fittedWidth + gap) / 2f, 0f, instrumentPaint)
    }

    fun label(canvas: Canvas, text: String, baseline: Float, size: Float, face: Typeface) {
        paint.color = PAPER
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = size
        paint.typeface = face
        canvas.drawText(text, 500f, baseline, paint)
    }
}
