package com.bunnyos.game

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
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
import kotlin.math.sin

/** One game's opening screen in the games stack: its own picture and name. */
internal enum class Splash(val title: String) {
    PEEKABOO("Peekaboo"),
    MATHS_CHAMPION(MATHS_CHAMPION_TITLE),
    DOWNHILL("Downhill"),
    RACE(RACE_TITLE),
    PUDDLE_HOP(PUDDLE_HOP_TITLE),
    MAZE(MAZE_TITLE),
    OOTD("OOTD"),
    ORBIT("Orbit"),
    EIGHT_BALL("Eight Ball"),
    ZOO("Zoo"),
    NOUGHTS("Noughts & Crosses"),
}

/** A full-screen splash, up until it is tapped; the tap starts the game. */
@Composable
internal fun GameSplash(ctx: PageContext, splash: Splash, onTap: () -> Unit) {
    // Maths Champion draws its own scene: the Friend in a headband, cheering, with a low camera
    if (splash == Splash.MATHS_CHAMPION) {
        MathsChampionSplash(ctx, onTap)
        return
    }
    // Puddle Hop shows the Friend hopping in its own meadow
    if (splash == Splash.PUDDLE_HOP) {
        PuddleHopSplash(ctx, onTap)
        return
    }
    // Race opens on its own track, with the hero ahead of two rivals
    if (splash == Splash.RACE) {
        RaceSplash(ctx, onTap)
        return
    }
    // A-Maze-zing shows the Friend at the way in to its hedge maze
    if (splash == Splash.MAZE) {
        MazeSplash(ctx, onTap)
        return
    }
    val context = LocalContext.current
    remember { SplashArt.load(context) }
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
internal const val SNOW_LIT = 0xFFFFFDFA.toInt()
internal const val SNOW = 0xFFF5EDE9.toInt()
private const val SNOW_INK = 0xFF1E1B19.toInt()

/** The Downhill name on the snow: the system colour where it reads on white, else near-black. */
internal fun snowInk(colour: Int = com.bunnyos.Ground.colour): Int =
    if (com.bunnyos.faces.FaceContrast.contrast(colour, SNOW) >= 3.0) colour else SNOW_INK

private object SplashArt {
    private const val CREAM = ClockPalette.DIAL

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
    private lateinit var lion: Bitmap
    private lateinit var elephant: Bitmap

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
        fun animal(name: String) = context.assets.open("zoo/$name/idle/0.webp").use { BitmapFactory.decodeStream(it) }
        lion = animal("lion")
        elephant = animal("elephant")
    }

    fun draw(c: Canvas, s: Float, splash: Splash, t: Float) {
        when (splash) {
            // every splash stands on the system colour, lit a little from above
            Splash.PEEKABOO -> c.drawColor(com.bunnyos.Ground.colour)
            // the hill is snow, white on every system colour, as in the game
            Splash.DOWNHILL -> flat(c, s, SNOW_LIT, SNOW)
            Splash.OOTD, Splash.EIGHT_BALL, Splash.ZOO, Splash.NOUGHTS -> ground(c, s)
            Splash.ORBIT -> orbitBackdrop(c, s)
            Splash.MATHS_CHAMPION, Splash.RACE, Splash.PUDDLE_HOP, Splash.MAZE -> Unit
        }
        val bob = sin(t * 1.7f) * s * 0.008f
        c.save()
        c.translate(0f, bob)
        when (splash) {
            Splash.PEEKABOO -> peekaboo(c, s)
            Splash.DOWNHILL -> downhill(c, s)
            Splash.OOTD -> ootd(c, s)
            Splash.ORBIT -> orbit(c, s, t)
            Splash.EIGHT_BALL -> eightBall(c, s, t)
            Splash.ZOO -> zoo(c, s)
            Splash.NOUGHTS -> noughts(c, s)
            Splash.MATHS_CHAMPION, Splash.RACE, Splash.PUDDLE_HOP, Splash.MAZE -> Unit
        }
        c.restore()
        // the names are in the colour's own ink: white on a dark colour, near-black on a light one
        val ink = com.bunnyos.Ground.ink
        val dark = com.bunnyos.Ground.dark
        when (splash) {
            Splash.PEEKABOO -> name(c, s, splash.title, ink, ink, dark)
            Splash.DOWNHILL -> snowInk().let { name(c, s, splash.title, it, it, false) }
            Splash.OOTD -> name(c, s, splash.title, ink, ink, dark, baseline = 0.87f, size = 0.13f, width = 0.5f)
            Splash.ORBIT -> name(c, s, splash.title, ink, ink, dark, baseline = 0.545f, size = 0.15f, width = 0.5f)
            Splash.EIGHT_BALL -> name(c, s, splash.title, ink, ink, dark)
            Splash.ZOO -> name(c, s, splash.title, ink, ink, dark, baseline = 0.79f, size = 0.17f)
            Splash.NOUGHTS -> name(c, s, "Noughts &\nCrosses", ink, ink, dark, lines = "Noughts &\nCrosses", baseline = 0.72f, size = 0.105f, leading = 0.115f)
            Splash.MATHS_CHAMPION, Splash.RACE, Splash.PUDDLE_HOP, Splash.MAZE -> Unit
        }
    }

    private const val PLATE = 0xFFFCF0EB.toInt()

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

    /** The system colour, from its lit tint at the top to the colour itself. */
    private fun ground(c: Canvas, s: Float) {
        val tints = com.bunnyos.Accent.tints(com.bunnyos.Ground.colour)
        flat(c, s, tints.lit, tints.base)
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

    // ------------------------------------------------------------------ the games

    private fun peekaboo(c: Canvas, s: Float) {
        // the cloud peeks over two clay tiles
        picture(c, cloud, s * 0.5f, s * 0.29f, s * 0.46f)
        picture(c, tileBack, s * 0.385f, s * 0.5f, s * 0.27f, -7f)
        picture(c, tileFace, s * 0.625f, s * 0.5f, s * 0.27f, 6f)
        picture(c, heart, s * 0.625f, s * 0.5f, s * 0.15f, 6f)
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

    private fun ootd(c: Canvas, s: Float) {
        val pim = OotdArt.splash ?: return
        box.set(s * 0.255f, s * 0.06f, s * 0.745f, s * 0.06f + s * 0.49f * pim.height / pim.width)
        c.drawBitmap(pim, null, box, body)
    }

    private fun orbitBackdrop(c: Canvas, s: Float) {
        ground(c, s)
        // the groove the balls roll in, a shade deeper than the colour
        line.strokeCap = Paint.Cap.BUTT
        line.color = com.bunnyos.Accent.tints(com.bunnyos.Ground.colour).pressed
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
            shade.shader = RadialGradient(x + r * 0.32f, y + r * 0.48f, r * 1.6f, 0x73000000, 0, Shader.TileMode.CLAMP)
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

    private fun zoo(c: Canvas, s: Float) {
        // the lion out in front of the elephant; each frame holds a lot of empty space, so only the animal is taken
        fun animal(b: Bitmap, left: Float, top: Float, right: Float, bottom: Float, cx: Float, cy: Float, width: Float) {
            src.set((left * b.width).toInt(), (top * b.height).toInt(), (right * b.width).toInt(), (bottom * b.height).toInt())
            picture(c, b, src, s * cx, s * cy, s * width, 0f, 255)
        }
        animal(elephant, 0.14f, 0.26f, 0.70f, 0.69f, 0.33f, 0.31f, 0.50f)
        animal(lion, 0.16f, 0.24f, 0.68f, 0.65f, 0.58f, 0.43f, 0.56f)
    }

    private fun noughts(c: Canvas, s: Float) {
        // the game's glossy board, tipped a little, half played: her chunky crosses and the Friend's cream noughts
        val size = s * 0.4f
        val left = s * 0.5f - size / 2f
        val top = s * 0.135f
        val cell = size / 3f
        c.save()
        c.rotate(-6f, s * 0.5f, top + size / 2f)
        NoughtsArt.board(c, body, left, top, size)
        fun at(i: Int) = (left + cell * (i % 3 + .5f)) to (top + cell * (i / 3 + .5f))
        for (i in intArrayOf(0, 4)) at(i).let { (x, y) -> NoughtsArt.cross(c, x, y, cell * .31f, com.bunnyos.Ground.candy) }
        for (i in intArrayOf(2, 6)) at(i).let { (x, y) -> NoughtsArt.nought(c, x, y, cell * .31f, NoughtsArt.CREAM) }
        at(8).let { (x, y) -> NoughtsArt.star(c, body, x, y, cell * .22f, 0xFFFFFFFF.toInt(), 0f) }
        c.restore()
        body.shader = null
        body.alpha = 255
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
