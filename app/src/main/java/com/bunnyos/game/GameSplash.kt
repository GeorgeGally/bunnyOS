package com.bunnyos.game

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.CornerPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.provider.Settings
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import com.bunnyos.R
import com.bunnyos.face.ClockPalette
import com.bunnyos.face.rememberFrames
import com.bunnyos.ootd.OotdArt
import com.bunnyos.pages.PageContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** One game's opening screen in the games stack: its own picture and name. */
internal enum class Splash(val title: String) {
    PEEKABOO("Peekaboo"),
    MATH_RACE(MATH_RACE_TITLE),
    DOWNHILL("Downhill"),
    RACE("Race"),
    HURDLES("Hurdles"),
    MAZE("A-Maze-zing"),
    OOTD("OOTD"),
    ORBIT("Orbit"),
    EIGHT_BALL("Eight Ball"),
    MATHS_CHAMPION(MATHS_CHAMPION_TITLE),
}

/** A full-screen splash; tapping it starts the game. */
@Composable
internal fun GameSplash(ctx: PageContext, splash: Splash, onTap: () -> Unit) {
    // Maths Champion draws its own scene: the Friend in a headband, cheering, with a low camera
    if (splash == Splash.MATHS_CHAMPION) {
        MathsChampionSplash(ctx, onTap)
        return
    }
    val context = LocalContext.current
    remember { SplashArt.load(context) }
    remember(com.bunnyos.friends.FriendStore.get(context).look) { SplashArt.friend(context) }
    val calm = remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val frame = rememberFrames(ctx.active && !calm) { }
    ComposeCanvas(
        Modifier
            .fillMaxSize()
            .semantics {
                contentDescription = splash.title
                onClick(label = "Play ${splash.title}") { onTap(); true }
            }
            .pointerInput(Unit) { detectTapGestures { onTap() } }
    ) {
        val t = if (calm) 0f else (frame / 1e9 % 3600.0).toFloat()
        drawIntoCanvas { SplashArt.draw(it.nativeCanvas, size.minDimension, splash, t) }
    }
}

/** The splashes' drawing: each game's own art on its own colours, with the game's name in the soft round type. */
private object SplashArt {
    private const val CREAM = ClockPalette.DIAL
    private const val CREAM_LIT = ClockPalette.DIAL_LIT
    private const val CREAM_SHADE = ClockPalette.DIAL_SHADE
    private const val INK = ClockPalette.INK

    private val body = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val path = Path()
    private val box = RectF()
    private val src = Rect()
    private var type: Typeface = Typeface.DEFAULT_BOLD
    private var loaded = false

    private lateinit var cloud: Bitmap
    private lateinit var tileBack: Bitmap
    private lateinit var tileFace: Bitmap
    private lateinit var heart: Bitmap
    private lateinit var peekStar: Bitmap
    private lateinit var moon: Bitmap
    private lateinit var pine: Bitmap
    private lateinit var skier: Bitmap
    private lateinit var car: Bitmap
    private lateinit var hurdler: Bitmap
    private lateinit var friend: Bitmap

    /** The Friend in the math-race icon follows the one the child has chosen. */
    fun friend(context: Context) { friend = com.bunnyos.friends.friendHeadBitmap(context) }

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        type = runCatching {
            Typeface.Builder(context.assets, "fonts/Fredoka.ttf").setFontVariationSettings("'wght' 700, 'wdth' 100").build()
        }.getOrDefault(Typeface.DEFAULT_BOLD)
        fun art(@DrawableRes id: Int) = BitmapFactory.decodeResource(context.resources, id)
        cloud = art(R.drawable.peek_cloud_smile)
        tileBack = art(R.drawable.peek_back)
        tileFace = art(R.drawable.peek_face)
        heart = art(R.drawable.peek_heart)
        peekStar = art(R.drawable.peek_star)
        moon = art(R.drawable.peek_moon)
        pine = art(R.drawable.downhill_pine)
        skier = art(R.drawable.downhill_skier)
        car = art(R.drawable.circuit_race)
        hurdler = art(R.drawable.hurdler_red)
    }

    fun draw(c: Canvas, s: Float, splash: Splash, t: Float) {
        when (splash) {
            Splash.PEEKABOO -> c.drawColor(PLATE)
            Splash.MATH_RACE -> mathRaceBackdrop(c, s)
            Splash.DOWNHILL -> c.drawColor(SNOW)
            Splash.RACE -> flat(c, s, 0xffcf3d30.toInt(), 0xffac2728.toInt())
            Splash.HURDLES -> flat(c, s, 0xfff09a58.toInt(), 0xffc66839.toInt())
            Splash.MAZE -> flat(c, s, 0xfff48aab.toInt(), 0xffe0587f.toInt())
            Splash.OOTD -> flat(c, s, 0xFFFFF1EC.toInt(), 0xFFF3C6D2.toInt())
            Splash.ORBIT -> orbitBackdrop(c, s)
            Splash.EIGHT_BALL -> flat(c, s, 0xFF8C7BD6.toInt(), 0xFF4B3C97.toInt())
            Splash.MATHS_CHAMPION -> Unit
        }
        val bob = sin(t * 1.7f) * s * 0.008f
        c.save()
        c.translate(0f, bob)
        when (splash) {
            Splash.PEEKABOO -> peekaboo(c, s)
            Splash.MATH_RACE -> mathRace(c, s)
            Splash.DOWNHILL -> downhill(c, s)
            Splash.RACE -> race(c, s)
            Splash.HURDLES -> hurdles(c, s)
            Splash.MAZE -> maze(c, s, t)
            Splash.OOTD -> ootd(c, s)
            Splash.ORBIT -> orbit(c, s, t)
            Splash.EIGHT_BALL -> eightBall(c, s, t)
            Splash.MATHS_CHAMPION -> Unit
        }
        c.restore()
        when (splash) {
            Splash.RACE -> name(c, s, splash.title, CREAM_LIT, CREAM_SHADE, true)
            Splash.PEEKABOO -> name(c, s, splash.title, COCOA, COCOA, false)
            Splash.MATH_RACE -> name(c, s, splash.title, MATH_INK, MATH_INK, false)
            Splash.DOWNHILL -> name(c, s, splash.title, 0xFF386B6A.toInt(), 0xFF386B6A.toInt(), false)
            Splash.HURDLES -> name(c, s, splash.title, 0xff203139.toInt(), 0xff203139.toInt(), false)
            Splash.MAZE -> name(c, s, splash.title, 0xFFFFF4E0.toInt(), 0xFFFFE2C2.toInt(), true, "A-Maze-\nzing", 0.55f, 0.135f, 0.38f, 0.12f)
            Splash.OOTD -> name(c, s, splash.title, 0xFFB0305F.toInt(), 0xFF8E2349.toInt(), false, baseline = 0.87f, size = 0.13f, width = 0.5f)
            Splash.ORBIT -> name(c, s, splash.title, CREAM_LIT, CREAM_SHADE, true, baseline = 0.545f, size = 0.15f, width = 0.5f)
            Splash.EIGHT_BALL -> name(c, s, splash.title, CREAM_LIT, CREAM_SHADE, true)
            Splash.MATHS_CHAMPION -> Unit
        }
    }

    private const val PLATE = 0xFFFCF0EB.toInt()
    private const val COCOA = 0xFF6B4A4E.toInt()
    private const val SNOW = 0xFFFFFCF7.toInt()
    private const val MATH_INK = 0xFF563B35.toInt()

    // ------------------------------------------------------------------ shared pieces

    private fun dotRing(c: Canvas, s: Float) {
        for (i in 0 until 60) {
            val a = i * 6.0 * PI / 180.0
            val hour = i % 5 == 0
            body.shader = null
            body.color = CREAM
            body.alpha = if (hour) 88 else 41
            c.drawCircle(s / 2f + s * 0.443f * sin(a).toFloat(), s / 2f - s * 0.443f * cos(a).toFloat(), s * if (hour) 0.0048f else 0.0028f, body)
        }
        body.alpha = 255
    }

    /** A soft light-to-dark wash filling the dial. */
    private fun flat(c: Canvas, s: Float, lit: Int, dark: Int) {
        body.shader = RadialGradient(s * 0.5f, s * 0.38f, s * 0.75f, lit, dark, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, s, s, body)
        body.shader = null
    }

    /** The game's name in the soft round type, on one line that always fits the dial. */
    private fun name(
        c: Canvas, s: Float, title: String, lit: Int, dark: Int, onDark: Boolean,
        lines: String = title, baseline: Float = 0.73f, size: Float = 0.115f, width: Float = 0.72f, leading: Float = 0f,
    ) {
        text.typeface = type
        text.textSize = s * size
        val parts = lines.split('\n')
        val widest = parts.maxOf { text.measureText(it) }
        val room = s * width
        if (widest > room) text.textSize *= room / widest
        parts.forEachIndexed { i, part ->
            val y = s * (baseline + i * leading)
            text.shader = null
            text.color = if (onDark) Color.BLACK else Color.WHITE
            text.alpha = if (onDark) 120 else 200
            text.maskFilter = BlurMaskFilter(s * 0.012f, BlurMaskFilter.Blur.NORMAL)
            c.drawText(part, s / 2f + s * 0.004f, y + s * 0.012f, text)
            text.maskFilter = null
            text.alpha = 255
            text.shader = LinearGradient(0f, y - text.textSize * 0.7f, 0f, y + text.textSize * 0.1f, lit, dark, Shader.TileMode.CLAMP)
            c.drawText(part, s / 2f, y, text)
            text.shader = null
        }
    }

    /** A moulded shape: soft shadow below, a lit-to-shaded body, and a small highlight. */
    private fun clay(c: Canvas, p: Path, lit: Int, dark: Int, s: Float, round: Float = 0f, shine: Boolean = true) {
        p.computeBounds(box, true)
        val l = box.left; val tp = box.top; val w = box.width(); val h = box.height()
        val effect = if (round > 0f) CornerPathEffect(round) else null
        shade.pathEffect = effect
        shade.shader = null
        shade.color = Color.BLACK
        shade.alpha = 90
        shade.maskFilter = BlurMaskFilter(s * 0.02f, BlurMaskFilter.Blur.NORMAL)
        c.save()
        c.translate(s * 0.004f, s * 0.018f)
        c.drawPath(p, shade)
        c.restore()
        shade.maskFilter = null
        body.pathEffect = effect
        body.alpha = 255
        body.shader = RadialGradient(l + w * 0.3f, tp + h * 0.22f, max(w, h) * 0.95f, lit, dark, Shader.TileMode.CLAMP)
        c.drawPath(p, body)
        body.shader = null
        body.pathEffect = null
        shade.pathEffect = null
        if (shine) {
            body.color = Color.WHITE
            body.alpha = 90
            c.save()
            c.rotate(-28f, l + w * 0.3f, tp + h * 0.2f)
            box.set(l + w * 0.2f, tp + h * 0.12f, l + w * 0.4f, tp + h * 0.2f)
            c.drawOval(box, body)
            c.restore()
            body.alpha = 255
        }
    }

    private fun roundRect(p: Path, cx: Float, cy: Float, w: Float, h: Float, r: Float) {
        p.reset()
        p.addRoundRect(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f, r, r, Path.Direction.CW)
    }

    /** A bitmap centred at ([cx], [cy]), [width] wide, turned by [turn] degrees. */
    private fun picture(c: Canvas, b: Bitmap, cx: Float, cy: Float, width: Float, turn: Float = 0f, alpha: Int = 255) {
        picture(c, b, null, cx, cy, width, turn, alpha)
    }

    private fun picture(c: Canvas, b: Bitmap, from: Rect?, cx: Float, cy: Float, width: Float, turn: Float, alpha: Int) {
        val w = from?.width() ?: b.width
        val h = from?.height() ?: b.height
        val height = width * h / w
        box.set(cx - width / 2f, cy - height / 2f, cx + width / 2f, cy + height / 2f)
        body.shader = null
        body.alpha = alpha
        c.save()
        c.rotate(turn, cx, cy)
        c.drawBitmap(b, from, box, body)
        c.restore()
        body.alpha = 255
    }

    /** The companion's look: two puffy white eyes with big dark pupils, a smile and warm cheeks. */
    private fun face(c: Canvas, cx: Float, cy: Float, eye: Float, ink: Int = INK) {
        val gap = eye * 1.55f
        for (side in intArrayOf(-1, 1)) {
            val x = cx + side * gap
            box.set(x - eye, cy - eye * 1.2f, x + eye, cy + eye * 1.2f)
            body.shader = LinearGradient(0f, box.top, 0f, box.bottom, Color.WHITE, CREAM_SHADE, Shader.TileMode.CLAMP)
            c.drawOval(box, body)
            body.shader = null
            body.color = ink
            c.drawCircle(x, cy + eye * 0.12f, eye * 0.62f, body)
            body.color = Color.WHITE
            c.drawCircle(x - eye * 0.2f, cy - eye * 0.22f, eye * 0.2f, body)
            body.color = 0xFFFF8A9A.toInt()
            body.alpha = 130
            c.drawCircle(x + side * eye * 0.95f, cy + eye * 1.65f, eye * 0.42f, body)
            body.alpha = 255
        }
        line.color = ink
        line.strokeWidth = eye * 0.3f
        box.set(cx - eye * 0.55f, cy + eye * 0.95f, cx + eye * 0.55f, cy + eye * 1.9f)
        c.drawArc(box, 25f, 130f, false, line)
    }

    private fun star(p: Path, cx: Float, cy: Float, r: Float, inner: Float, turn: Float) {
        p.reset()
        for (i in 0 until 10) {
            val rr = if (i % 2 == 0) r else r * inner
            val a = turn - PI / 2 + i * PI / 5
            val x = cx + rr * cos(a).toFloat(); val y = cy + rr * sin(a).toFloat()
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close()
    }

    // ------------------------------------------------------------------ the games

    private fun peekaboo(c: Canvas, s: Float) {
        // the cloud peeks over two clay tiles
        picture(c, cloud, s * 0.5f, s * 0.29f, s * 0.46f)
        picture(c, tileBack, s * 0.385f, s * 0.5f, s * 0.27f, -7f)
        picture(c, tileFace, s * 0.625f, s * 0.5f, s * 0.27f, 6f)
        picture(c, heart, s * 0.625f, s * 0.5f, s * 0.15f, 6f)
    }

    private fun mathRaceBackdrop(c: Canvas, s: Float) = ringBackdrop(c, s, 0xFFFFEBEF.toInt(), 0xFFF8ACCA.toInt(), 0xFFFFD2E1.toInt())

    private fun ringBackdrop(c: Canvas, s: Float, fill: Int, outer: Int, inner: Int) {
        c.drawColor(fill)
        // the track's grooves, ring on ring
        line.strokeCap = Paint.Cap.BUTT
        for ((r, color) in listOf(0.49f to outer, 0.435f to inner)) {
            line.color = color
            line.strokeWidth = s * 0.04f
            c.drawCircle(s * 0.5f, s * 0.5f, s * r, line)
        }
        line.strokeCap = Paint.Cap.ROUND
    }

    private fun mathRace(c: Canvas, s: Float) {
        bunny(c, s, s * 0.64f, s * 0.35f, s * 0.085f, 0xFFFFECFC.toInt(), 0xFFF0B5E5.toInt(), 0xFFD483BA.toInt())
        val r = s * 0.125f
        val side = r * 2.44f
        c.drawBitmap(friend, null, RectF(s * 0.43f - side / 2f, s * 0.42f - side * 0.561f, s * 0.43f + side / 2f, s * 0.42f + side * 0.439f), Paint(Paint.FILTER_BITMAP_FLAG))
    }

    private fun bunny(c: Canvas, s: Float, cx: Float, cy: Float, r: Float, lit: Int, mid: Int, dark: Int) {
        for (side in intArrayOf(-1, 1)) {
            c.save()
            c.rotate(side * 14f, cx + side * r * 0.45f, cy - r * 0.7f)
            box.set(cx + side * r * 0.45f - r * 0.3f, cy - r * 2.0f, cx + side * r * 0.45f + r * 0.3f, cy - r * 0.6f)
            path.reset(); path.addOval(box, Path.Direction.CW)
            clay(c, path, lit, dark, s, 0f, false)
            body.color = 0xFFFFC2D4.toInt()
            box.inset(r * 0.14f, r * 0.2f)
            c.drawOval(box, body)
            c.restore()
        }
        path.reset()
        path.addCircle(cx, cy, r, Path.Direction.CW)
        clay(c, path, lit, mid, s)
        body.color = dark
        body.alpha = 60
        c.drawCircle(cx, cy + r * 0.4f, r * 0.55f, body)
        body.alpha = 255
        face(c, cx, cy - r * 0.05f, r * 0.2f, MATH_INK)
    }

    private fun downhill(c: Canvas, s: Float) {
        // the carved trail, pines either side, and the skier coming down it
        line.color = 0xFF8CDEF6.toInt()
        line.strokeWidth = s * 0.022f
        path.reset()
        path.moveTo(s * 0.64f, -s * 0.02f)
        path.cubicTo(s * 0.64f, s * 0.12f, s * 0.46f, s * 0.14f, s * 0.5f, s * 0.3f)
        c.drawPath(path, line)
        picture(c, pine, s * 0.21f, s * 0.33f, s * 0.15f)
        picture(c, pine, s * 0.8f, s * 0.38f, s * 0.13f)
        picture(c, pine, s * 0.3f, s * 0.57f, s * 0.1f)
        val cell = skier.width / 7
        src.set(cell * 3, 0, cell * 4, cell)
        picture(c, skier, src, s * 0.5f, s * 0.42f, s * 0.36f, 0f, 255)
    }

    private fun race(c: Canvas, s: Float) {
        // kerbs either side, then the car on a lean
        line.strokeCap = Paint.Cap.BUTT
        line.color = 0xffe5c6a7.toInt()
        line.strokeWidth = s * 0.02f
        for (x in floatArrayOf(0.12f, 0.88f)) for (i in 0 until 6) {
            val y = s * (0.06f + i * 0.12f)
            c.drawLine(s * x, y, s * x, y + s * 0.07f, line)
        }
        line.strokeCap = Paint.Cap.ROUND
        picture(c, car, s * 0.5f, s * 0.38f, s * 0.31f, -12f)
    }

    private fun hurdles(c: Canvas, s: Float) {
        // lane lines, a hurdle seen from above, and the runner flying over it
        line.color = 0xffffefce.toInt()
        line.alpha = 70
        line.strokeWidth = s * 0.008f
        for (x in floatArrayOf(0.2f, 0.8f)) c.drawLine(s * x, 0f, s * x, s, line)
        line.alpha = 255
        roundRect(path, s * 0.5f, s * 0.555f, s * 0.46f, s * 0.04f, s * 0.02f)
        clay(c, path, 0xffffefce.toInt(), 0xffe8c9a0.toInt(), s, 0f, false)
        val cell = hurdler.width / 5
        src.set(cell * 2, cell * 2, cell * 3, cell * 3)
        picture(c, hurdler, src, s * 0.5f, s * 0.36f, s * 0.64f, 0f, 255)
    }

    private fun ootd(c: Canvas, s: Float) {
        val pim = OotdArt.splash ?: return
        box.set(s * 0.255f, s * 0.06f, s * 0.745f, s * 0.06f + s * 0.49f * pim.height / pim.width)
        c.drawBitmap(pim, null, box, body)
    }

    private fun maze(c: Canvas, s: Float, t: Float) {
        // the round maze: cream lanes with a gap each, the little star and the name in the middle
        line.color = 0xFFFFF4E0.toInt()
        line.strokeWidth = s * 0.05f
        for ((r, gap) in listOf(0.275f to 200f, 0.355f to 40f, 0.435f to 280f)) {
            box.set(s * 0.5f - s * r, s * 0.5f - s * r, s * 0.5f + s * r, s * 0.5f + s * r)
            c.drawArc(box, gap + 28f, 304f, false, line)
        }
        star(path, s * 0.5f, s * 0.335f, s * 0.05f, 0.55f, sin(t * 0.9f) * 0.08f)
        clay(c, path, 0xFFFFE27A.toInt(), 0xFFFFB92E.toInt(), s, s * 0.012f, false)
        face(c, s * 0.5f, s * 0.338f, s * 0.008f, 0xFF5E2C32.toInt())
    }

    private fun orbitBackdrop(c: Canvas, s: Float) {
        flat(c, s, 0xFFFF962C.toInt(), 0xFFC64A00.toInt())
        // the groove the balls roll in
        line.strokeCap = Paint.Cap.BUTT
        line.color = 0xFF9A3B00.toInt()
        line.strokeWidth = s * 0.147f
        c.drawCircle(s * 0.5f, s * 0.5f, s * 0.381f, line)
        line.strokeCap = Paint.Cap.ROUND
    }

    private fun orbit(c: Canvas, s: Float, t: Float) {
        // five glossy balls rolled together at the bottom of the groove, rocking gently
        val sway = sin(t * 1.1f) * 0.05f
        val r = s * 0.057f
        for (i in 0 until 5) {
            val a = PI / 2 + (i - 2) * 0.31 + sway
            val x = s * 0.5f + s * 0.381f * cos(a).toFloat()
            val y = s * 0.5f + s * 0.381f * sin(a).toFloat()
            shade.shader = RadialGradient(x + r * 0.32f, y + r * 0.48f, r * 1.6f, 0xA63D1600.toInt(), 0, Shader.TileMode.CLAMP)
            c.drawCircle(x + r * 0.32f, y + r * 0.48f, r * 1.6f, shade)
            shade.shader = null
            body.shader = RadialGradient(x - r * 0.36f, y - r * 0.43f, r * 1.65f,
                intArrayOf(0xFFF4F9EC.toInt(), 0xFFD2E2DE.toInt(), 0xFF91B0B8.toInt(), 0xFF4E6B7D.toInt()), null, Shader.TileMode.CLAMP)
            c.drawCircle(x, y, r, body)
            body.shader = null
            body.color = Color.WHITE
            body.alpha = 140
            c.drawCircle(x - r * 0.36f, y - r * 0.43f, r * 0.3f, body)
            body.alpha = 255
        }
    }

    private fun eightBall(c: Canvas, s: Float, t: Float) {
        // a glossy black ball with its white 8, rocking a little
        val cx = s * 0.5f
        val cy = s * 0.37f + sin(t * 1.3f) * s * 0.006f
        val r = s * 0.235f
        shade.shader = RadialGradient(cx + r * 0.1f, cy + r * 1.05f, r * 1.1f, 0x66000000, 0, Shader.TileMode.CLAMP)
        c.drawCircle(cx + r * 0.1f, cy + r * 1.05f, r * 1.1f, shade)
        shade.shader = null
        body.shader = RadialGradient(cx - r * 0.35f, cy - r * 0.4f, r * 1.7f,
            intArrayOf(0xFF6A6D80.toInt(), 0xFF22232E.toInt(), 0xFF07070C.toInt()), null, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, body)
        body.shader = null
        body.color = Color.WHITE
        c.drawCircle(cx, cy - r * 0.08f, r * 0.42f, body)
        text.typeface = type
        text.textSize = r * 0.66f
        text.color = 0xFF0B0B12.toInt()
        text.shader = null
        c.drawText("8", cx, cy - r * 0.08f + r * 0.23f, text)
        body.color = Color.WHITE
        body.alpha = 120
        c.save()
        c.rotate(-30f, cx - r * 0.45f, cy - r * 0.6f)
        box.set(cx - r * 0.6f, cy - r * 0.72f, cx - r * 0.3f, cy - r * 0.55f)
        c.drawOval(box, body)
        c.restore()
        body.alpha = 255
    }
}
