package com.bunnyos.game

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.provider.Settings
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import com.bunnyos.Accent
import com.bunnyos.face.rememberFrames
import com.bunnyos.pages.PageContext
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

internal const val RACE_TITLE = "Race"

/**
 * Race's splash: a little smiling car drives up to the finish line. A tap sends it off past the
 * camera, and the race starts as it goes.
 */
@Composable
internal fun RaceSplash(ctx: PageContext, onTap: () -> Unit) {
    val context = LocalContext.current
    remember { RaceCover.load(context) }
    val calm = remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    // animates only while this page is on screen
    val frame = rememberFrames(ctx.active && !calm) { }
    val start by rememberUpdatedState(onTap)
    var leaving by remember { mutableStateOf(false) }
    var leftAt by remember { mutableStateOf(0f) }
    val clock = remember { floatArrayOf(0f) }
    LaunchedEffect(leaving, ctx.active) {
        if (!leaving) return@LaunchedEffect
        // the car stays gone until the race takes over the screen, so it never jumps back for a frame
        if (ctx.active) {
            delay((RaceCover.LEAVE_TIME * 1000).toLong())
            start()
        } else leaving = false
    }
    ComposeCanvas(
        Modifier
            .fillMaxSize()
            .semantics {
                contentDescription = RACE_TITLE
                onClick(label = "Play $RACE_TITLE") { start(); true }
            }
            .pointerInput(calm) {
                detectTapGestures {
                    if (calm) start()
                    else if (!leaving) {
                        leftAt = clock[0]
                        leaving = true
                    }
                }
            }
    ) {
        val t = if (calm) 0f else (frame / 1e9 % 3600.0).toFloat()
        clock[0] = t
        val gone = if (leaving) ((t - leftAt) / RaceCover.LEAVE_TIME).coerceIn(0f, 1f) else 0f
        // the car wears the system colour, so a new choice repaints it
        val coat = Accent.tints(Accent.base)
        drawIntoCanvas { RaceCover.draw(it.nativeCanvas, size.width, size.height, t, gone, coat, !calm) }
    }
}

/**
 * The scene on a 400-wide dial: the name in the sky, the car in the middle of its road, and the
 * chequered line across the road in front of it. The sky, hills, road and name never change, so they
 * are painted once per size; a frame only moves the road's dashes, the flags, the sparkles and the car.
 */
private object RaceCover {
    const val LEAVE_TIME = .42f

    private const val HORIZON = 206f
    /** Half the road's width at the horizon and at the bottom of the dial. */
    private const val ROAD_FAR = 18f
    private const val ROAD_NEAR = 262f
    private const val GROUND = 300f
    /** The car's body is this wide; everything on it is measured in body widths. */
    private const val CAR = 154f

    private const val SKY_TOP = 0xFF8FD3F7.toInt()
    private const val SKY_MID = 0xFFC9EAFB.toInt()
    private const val SKY_LOW = 0xFFFFF3DC.toInt()
    private const val HILL_FAR = 0xFFBFE8C0.toInt()
    private const val HILL_NEAR = 0xFF9FDBA0.toInt()
    private const val GRASS_LIT = 0xFF9BDD8B.toInt()
    private const val GRASS_DARK = 0xFF6FC47C.toInt()
    private const val ROAD_LIT = 0xFF7A7396.toInt()
    private const val ROAD_DARK = 0xFF544E72.toInt()
    private const val KERB_RED = 0xFFF0605A.toInt()
    private const val CREAM = 0xFFFFF6E6.toInt()
    private const val INK = 0xFF3A3352.toInt()
    private const val TYRE = 0xFF2E2942.toInt()
    private const val TYRE_LIT = 0xFF5A5374.toInt()
    private const val TITLE = 0xFFE9463B.toInt()
    private const val GOLD = 0xFFFFD75E.toInt()
    private const val MOUTH = 0xFF5E2C32.toInt()
    private const val CHEEK = 0xFFFF8A9A.toInt()

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val path = Path()
    private val box = RectF()
    private var type: Typeface = Typeface.DEFAULT_BOLD
    private var loaded = false
    private var back: Bitmap? = null

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        type = runCatching {
            Typeface.Builder(context.assets, "fonts/Fredoka.ttf").setFontVariationSettings("'wght' 700, 'wdth' 100").build()
        }.getOrDefault(Typeface.DEFAULT_BOLD)
    }

    /** [gone] runs from 0 to 1 as the car drives off; [moving] is false when the system's animations are off. */
    fun draw(c: Canvas, width: Float, height: Float, t: Float, gone: Float, coat: com.bunnyos.AccentTints, moving: Boolean) {
        val side = minOf(width, height)
        val pixels = side.toInt().coerceAtLeast(1)
        val still = back?.takeIf { it.width == pixels } ?: paintStill(pixels)
        c.drawColor(GRASS_DARK)
        c.save()
        c.translate((width - side) / 2f, (height - side) / 2f)
        c.drawBitmap(still, 0f, 0f, fill)
        c.scale(side / 400f, side / 400f)
        // the car pulls away as it leaves, so the road rushes by faster
        dashes(c, t * 1.5f + gone * gone * 5f)
        if (moving) streaks(c, t, gone)
        finishLine(c)
        flag(c, 50f, 262f, 1f, t)
        flag(c, 350f, 262f, -1f, t + 1.7f)
        if (moving) sparkles(c, t)
        car(c, t, gone, coat, moving)
        c.restore()
    }

    // ---- what never moves

    private fun paintStill(pixels: Int): Bitmap {
        val made = Bitmap.createBitmap(pixels, pixels, Bitmap.Config.ARGB_8888)
        val c = Canvas(made)
        c.scale(pixels / 400f, pixels / 400f)
        fill.shader = LinearGradient(0f, 0f, 0f, HORIZON, intArrayOf(SKY_TOP, SKY_MID, SKY_LOW), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, 400f, HORIZON + 1f, fill)
        fill.shader = null
        cloud(c, 66f, 152f, 62f, 235)
        cloud(c, 338f, 138f, 54f, 215)
        hill(c, 70f, 176f, 190f, HILL_FAR)
        hill(c, 352f, 182f, 170f, HILL_FAR)
        hill(c, 210f, 192f, 210f, HILL_NEAR)
        fill.shader = LinearGradient(0f, HORIZON, 0f, 400f, GRASS_LIT, GRASS_DARK, Shader.TileMode.CLAMP)
        c.drawRect(0f, HORIZON, 400f, 400f, fill)
        fill.shader = null
        road(c)
        title(c)
        back = made
        return made
    }

    private fun cloud(c: Canvas, x: Float, y: Float, w: Float, alpha: Int) {
        fill.color = Color.WHITE
        fill.alpha = alpha
        val r = w * .26f
        c.drawCircle(x - w * .26f, y, r * .82f, fill)
        c.drawCircle(x + w * .24f, y + r * .08f, r * .74f, fill)
        c.drawCircle(x, y - r * .34f, r * 1.02f, fill)
        c.drawRoundRect(x - w * .5f, y, x + w * .5f, y + r * .8f, r * .4f, r * .4f, fill)
        fill.alpha = 255
    }

    /** A round hill whose crest is at ([x], [crest]). */
    private fun hill(c: Canvas, x: Float, crest: Float, r: Float, colour: Int) {
        fill.color = colour
        c.save()
        c.clipRect(0f, 0f, 400f, HORIZON + 1f)
        c.drawCircle(x, crest + r, r, fill)
        c.restore()
    }

    /** Half the road's width at height [y]: it narrows to the horizon. */
    private fun half(y: Float) = ROAD_FAR + (y - HORIZON) / (400f - HORIZON) * (ROAD_NEAR - ROAD_FAR)

    /** The height on the dial of a spot [far] car-lengths up the road. */
    private fun rise(far: Float) = HORIZON + (400f - HORIZON) / (1f + far)

    /** A strip of road between two heights, from [from] to [to] of the way out from the middle to the edge. */
    private fun strip(top: Float, bottom: Float, from: Float, to: Float) {
        path.rewind()
        path.moveTo(200f + half(top) * from, top)
        path.lineTo(200f + half(top) * to, top)
        path.lineTo(200f + half(bottom) * to, bottom)
        path.lineTo(200f + half(bottom) * from, bottom)
        path.close()
    }

    private fun road(c: Canvas) {
        strip(HORIZON, 400f, -1f, 1f)
        fill.shader = LinearGradient(0f, HORIZON, 0f, 400f, ROAD_LIT, ROAD_DARK, Shader.TileMode.CLAMP)
        c.drawPath(path, fill)
        fill.shader = null
        // red and cream kerb blocks down both edges, closer together the farther off they are
        for (side in intArrayOf(-1, 1)) for (i in 0 until 26) {
            val bottom = rise(i * .16f)
            val top = rise((i + 1) * .16f)
            strip(top, bottom, side * 1f, side * 1.11f)
            fill.color = if (i % 2 == 0) KERB_RED else CREAM
            c.drawPath(path, fill)
        }
    }

    private fun title(c: Canvas) {
        text.typeface = type
        text.textSize = 66f
        text.style = Paint.Style.STROKE
        text.strokeJoin = Paint.Join.ROUND
        text.strokeWidth = 13f
        text.color = Color.WHITE
        c.drawText(RACE_TITLE, 200f, 112f, text)
        text.style = Paint.Style.FILL
        text.color = TITLE
        c.drawText(RACE_TITLE, 200f, 112f, text)
    }

    // ---- what moves

    /** The dashes down the middle of the road, rolling towards the camera. */
    private fun dashes(c: Canvas, roll: Float) {
        fill.color = CREAM
        val shift = roll % 1f
        for (i in 0 until 9) {
            val near = (i - shift) * .62f
            val far = near + .26f
            if (far <= .02f) continue
            val bottom = rise(near.coerceAtLeast(0f))
            val top = rise(far)
            strip(top, bottom, -.045f, .045f)
            c.drawPath(path, fill)
        }
    }

    /** Short pale lines rushing out along the road either side of the car. */
    private fun streaks(c: Canvas, t: Float, gone: Float) {
        stroke.color = Color.WHITE
        for (i in 0 until 6) {
            val side = if (i % 2 == 0) -1f else 1f
            val lane = .42f + (i / 2) * .17f
            val u = (t * (1.1f + gone * 2f) + i * .37f) % 1f
            val from = HORIZON + 30f + u * u * 150f
            val to = from + 10f + u * 30f
            stroke.alpha = (sin(u * PI.toFloat()) * 150f).toInt()
            stroke.strokeWidth = 2f + u * 3f
            c.drawLine(200f + side * half(from) * lane, from, 200f + side * half(to) * lane, to, stroke)
        }
        stroke.alpha = 255
    }

    /** Two rows of squares across the road, just in front of the car. */
    private fun finishLine(c: Canvas) {
        val rows = floatArrayOf(338f, 352f, 368f)
        for (row in 0 until 2) for (i in -9 until 9) {
            strip(rows[row], rows[row + 1], i / 9f, (i + 1) / 9f)
            fill.color = if ((i + row) % 2 == 0) INK else CREAM
            c.drawPath(path, fill)
        }
    }

    /** A chequered flag on a pole at the roadside, its cloth blowing towards the road. */
    private fun flag(c: Canvas, x: Float, foot: Float, towards: Float, t: Float) {
        val top = foot - 84f
        stroke.color = CREAM
        stroke.strokeWidth = 5f
        c.drawLine(x, foot, x, top, stroke)
        fill.color = GOLD
        c.drawCircle(x, top - 3f, 5f, fill)
        val cols = 4
        val rows = 3
        val cell = 10.5f
        fun wave(u: Float) = sin(t * 4.2f - u * 2.6f) * 3.2f * u
        for (i in 0 until cols) for (j in 0 until rows) {
            val u0 = i / cols.toFloat()
            val u1 = (i + 1) / cols.toFloat()
            val x0 = x + towards * (2f + i * cell)
            val x1 = x + towards * (2f + (i + 1) * cell)
            val y0 = top + 2f + j * cell
            path.rewind()
            path.moveTo(x0, y0 + wave(u0))
            path.lineTo(x1, y0 + wave(u1))
            path.lineTo(x1, y0 + cell + wave(u1))
            path.lineTo(x0, y0 + cell + wave(u0))
            path.close()
            fill.color = if ((i + j) % 2 == 0) INK else CREAM
            c.drawPath(path, fill)
        }
    }

    /** Four-pointed stars twinkling in the sky round the car, each in its own time. */
    private fun sparkles(c: Canvas, t: Float) {
        val spots = floatArrayOf(110f, 166f, 12f, 0f, 292f, 156f, 10f, 1.6f, 122f, 214f, 7f, 3.1f, 288f, 208f, 8f, 4.4f)
        for (i in spots.indices step 4) {
            val pulse = .5f + .5f * sin(t * 2.8f + spots[i + 3])
            val r = spots[i + 2] * (.45f + .55f * pulse)
            val x = spots[i]
            val y = spots[i + 1]
            path.rewind()
            path.moveTo(x, y - r)
            path.quadTo(x, y, x + r, y)
            path.quadTo(x, y, x, y + r)
            path.quadTo(x, y, x - r, y)
            path.quadTo(x, y, x, y - r)
            path.close()
            fill.color = if (i % 8 == 0) GOLD else Color.WHITE
            fill.alpha = (130 + 125 * pulse).toInt()
            c.drawPath(path, fill)
        }
        fill.alpha = 255
    }

    // ---- the car

    private fun car(c: Canvas, t: Float, gone: Float, coat: com.bunnyos.AccentTints, moving: Boolean) {
        // leaving: a quick crouch, then it grows past the camera
        val crouch = if (gone > 0f && gone < .3f) sin(gone / .3f * PI.toFloat()) * .09f else 0f
        val rush = ((gone - .25f) / .75f).coerceIn(0f, 1f)
        val grow = 1f + rush * rush * 3.4f
        // every so often two happy hops; between them the engine keeps it jiggling
        val beat = if (!moving || gone > 0f) -1f else t % HOP_EVERY / HOP_TIME
        val hop = if (beat in 0f..2f) abs(sin(beat * PI.toFloat())) * (if (beat < 1f) 9f else 5f) else 0f
        val land = if (beat in 2f..2.6f) sin((beat - 2f) / .6f * PI.toFloat()) * .05f else 0f
        val purr = if (moving) sin(t * 9f) * .9f else 0f
        val lean = if (moving) sin(t * 1.9f) * 1.6f else 0f
        val squash = crouch + land

        c.save()
        c.translate(200f, GROUND + rush * rush * 150f)
        c.scale(grow, grow)

        // its shadow on the road, smaller while it is in the air
        fill.color = 0x66241F3D
        val shadow = 1f - hop / 40f
        box.set(-CAR * .7f * shadow, -8f, CAR * .7f * shadow, 12f)
        c.drawOval(box, fill)

        c.save()
        c.translate(0f, -hop + purr)
        c.rotate(lean, 0f, -CAR * .3f)
        c.scale(1f + squash * .7f, 1f - squash, 0f, 0f)
        body(c, coat)
        face(c, t, coat, moving, gone > 0f)
        c.restore()

        // the front tyres stay on the road until it hops
        c.save()
        c.translate(0f, -hop * .8f)
        tyre(c, -.67f, -.31f, .28f, .31f)
        tyre(c, .39f, -.31f, .28f, .31f)
        c.restore()
        c.restore()
    }

    /** A fat round-cornered tyre; [left] and [top] are in body widths from the middle and the road. */
    private fun tyre(c: Canvas, left: Float, top: Float, wide: Float, tall: Float) {
        box.set(CAR * left, CAR * top, CAR * (left + wide), CAR * (top + tall))
        fill.shader = LinearGradient(0f, box.top, 0f, box.bottom, TYRE_LIT, TYRE, Shader.TileMode.CLAMP)
        c.drawRoundRect(box, CAR * .085f, CAR * .085f, fill)
        fill.shader = null
        // a soft shine across the tread
        fill.color = Color.WHITE
        fill.alpha = 46
        c.drawRoundRect(box.left + CAR * .04f, box.top + CAR * .035f, box.right - CAR * .04f, box.top + CAR * .085f, CAR * .025f, CAR * .025f, fill)
        fill.alpha = 255
    }

    private fun body(c: Canvas, coat: com.bunnyos.AccentTints) {
        val u = CAR
        // the wing behind the roof, on two short posts
        fill.color = coat.shade
        c.drawRoundRect(-u * .2f, -u * .86f, -u * .15f, -u * .7f, u * .02f, u * .02f, fill)
        c.drawRoundRect(u * .15f, -u * .86f, u * .2f, -u * .7f, u * .02f, u * .02f, fill)
        box.set(-u * .43f, -u * .93f, u * .43f, -u * .83f)
        fill.shader = LinearGradient(0f, box.top, 0f, box.bottom, coat.base, coat.shade, Shader.TileMode.CLAMP)
        c.drawRoundRect(box, u * .05f, u * .05f, fill)

        // the roof, a round dome with the windscreen in it
        box.set(-u * .31f, -u * .8f, u * .31f, -u * .36f)
        fill.shader = LinearGradient(0f, box.top, 0f, box.bottom, coat.lit, coat.base, Shader.TileMode.CLAMP)
        c.drawRoundRect(box, u * .2f, u * .2f, fill)
        box.set(-u * .235f, -u * .735f, u * .235f, -u * .5f)
        fill.shader = LinearGradient(0f, box.top, 0f, box.bottom, 0xFFEAF8FF.toInt(), 0xFF9CD2F2.toInt(), Shader.TileMode.CLAMP)
        c.drawRoundRect(box, u * .12f, u * .12f, fill)
        fill.shader = null
        // a glint across the glass
        fill.color = Color.WHITE
        fill.alpha = 170
        c.save()
        c.clipRect(box)
        c.rotate(-24f, -u * .1f, -u * .62f)
        c.drawRoundRect(-u * .2f, -u * .69f, -u * .02f, -u * .645f, u * .03f, u * .03f, fill)
        c.restore()
        fill.alpha = 255

        // the body: one fat rounded block, lit from above
        box.set(-u * .5f, -u * .55f, u * .5f, -u * .07f)
        fill.shader = LinearGradient(0f, box.top, 0f, box.bottom, intArrayOf(coat.lit, coat.base, coat.shade), floatArrayOf(0f, .45f, 1f), Shader.TileMode.CLAMP)
        c.drawRoundRect(box, u * .19f, u * .19f, fill)
        fill.shader = null
        // light along the top of the bonnet
        fill.color = Color.WHITE
        fill.alpha = 70
        c.drawRoundRect(-u * .34f, -u * .525f, u * .34f, -u * .485f, u * .02f, u * .02f, fill)
        fill.alpha = 255
        // the racing stripe keeps its contrast on a pale colour and on a dark one
        fill.color = if (Accent.onColor(coat.base) == Color.WHITE) CREAM else coat.shade
        fill.alpha = 235
        c.drawRoundRect(-u * .055f, -u * .8f, u * .055f, -u * .735f, u * .02f, u * .02f, fill)
        fill.alpha = 255
    }

    /** Headlamp eyes, pink cheeks and a wide open smile. */
    private fun face(c: Canvas, t: Float, coat: com.bunnyos.AccentTints, moving: Boolean, leaving: Boolean) {
        val u = CAR
        val eye = u * .105f
        val y = -u * .37f
        val shut = moving && !leaving && t % 3.7f in 3.45f..3.58f
        val glance = if (moving && !leaving) sin(t * .7f) * eye * .14f else 0f
        for (side in intArrayOf(-1, 1)) {
            val x = side * u * .235f
            // a ring of shade seats each eye in the body
            fill.color = coat.shade
            c.drawOval(x - eye * 1.12f, y - eye * 1.3f, x + eye * 1.12f, y + eye * 1.3f, fill)
            if (shut) {
                stroke.color = Accent.onColor(coat.shade)
                stroke.strokeWidth = eye * .3f
                box.set(x - eye * .7f, y - eye * .5f, x + eye * .7f, y + eye * .5f)
                c.drawArc(box, 20f, 140f, false, stroke)
            } else {
                box.set(x - eye, y - eye * 1.18f, x + eye, y + eye * 1.18f)
                fill.shader = LinearGradient(0f, box.top, 0f, box.bottom, Color.WHITE, 0xFFDCD3C4.toInt(), Shader.TileMode.CLAMP)
                c.drawOval(box, fill)
                fill.shader = null
                fill.color = INK
                c.drawCircle(x + glance, y + eye * .12f, eye * .64f, fill)
                fill.color = Color.WHITE
                c.drawCircle(x + glance - eye * .22f, y - eye * .2f, eye * .22f, fill)
                c.drawCircle(x + glance + eye * .26f, y + eye * .36f, eye * .1f, fill)
            }
            fill.color = CHEEK
            fill.alpha = 150
            c.drawOval(x + side * eye * .75f - eye * .55f, y + eye * 1.5f, x + side * eye * .75f + eye * .55f, y + eye * 2.2f, fill)
            fill.alpha = 255
        }
        // the smile: wider when it is off
        val wide = u * (if (leaving) .13f else .105f)
        val top = -u * .245f
        path.rewind()
        path.moveTo(-wide, top)
        path.lineTo(wide, top)
        path.cubicTo(wide, top + wide * 1.25f, -wide, top + wide * 1.25f, -wide, top)
        path.close()
        fill.color = MOUTH
        c.drawPath(path, fill)
        c.save()
        c.clipPath(path)
        fill.color = 0xFFFF8FA3.toInt()
        c.drawCircle(0f, top + wide * 1.15f, wide * .62f, fill)
        c.restore()
        stroke.color = MOUTH
        stroke.strokeWidth = u * .028f
        c.drawLine(-wide, top, wide, top, stroke)
    }

    private const val HOP_EVERY = 2.8f
    private const val HOP_TIME = .3f
}
