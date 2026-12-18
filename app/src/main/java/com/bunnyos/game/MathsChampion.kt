package com.bunnyos.game

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import com.bunnyos.face.rememberFrames
import com.bunnyos.friends.Figure
import com.bunnyos.friends.rememberFriendFrames
import com.bunnyos.pages.PageContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Maths Champion's place in the games stack: its splash until tapped, then a friendly "coming soon" until you leave. */
internal object MathsChampionWorld {
    var atSplash by mutableStateOf(true)
        private set

    fun begin() { atSplash = false }

    fun leave() { atSplash = true }
}

internal const val MATHS_CHAMPION_TITLE = "Maths Champion"

/** The splash, and after a tap the "coming soon" page, share one scene; the soon page only swaps the title. */
@Composable
internal fun MathsChampionSplash(ctx: PageContext, onTap: () -> Unit) = ChampionScene(ctx, soon = false, onTap = onTap)

@Composable
internal fun MathsChampionPage(ctx: PageContext) = ChampionScene(ctx, soon = true, onTap = MathsChampionWorld::leave)

@Composable
private fun ChampionScene(ctx: PageContext, soon: Boolean, onTap: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val fontScale = LocalDensity.current.fontScale
    remember { ChampionArt.load(context) }
    val calm = remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val frames = rememberFriendFrames(Figure.CHAMPION, 256)
    // animates only while this page is on screen
    val frame = rememberFrames(ctx.active && !calm) { }
    var cheerAt by remember { mutableStateOf(-10f) }
    val clock = remember { floatArrayOf(0f) }
    val label = if (soon) "$MATHS_CHAMPION_TITLE. Coming soon. Tap to go back." else MATHS_CHAMPION_TITLE
    ComposeCanvas(
        Modifier
            .fillMaxSize()
            .semantics {
                contentDescription = label
                onClick(label = if (soon) "Back" else "Play $MATHS_CHAMPION_TITLE") { onTap(); true }
            }
            .pointerInput(soon) {
                detectTapGestures { at ->
                    val s = minOf(size.width, size.height).toFloat()
                    if (ChampionArt.hitsFriend(at.x / s, at.y / s) && cheerAt < clock[0] - ChampionArt.CHEER_TIME) {
                        cheerAt = clock[0]
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    } else if (!ChampionArt.hitsFriend(at.x / s, at.y / s)) onTap()
                }
            }
    ) {
        val t = if (calm) 0f else (frame / 1e9 % 3600.0).toFloat()
        clock[0] = t
        val shots = frames?.map { it.asAndroidBitmap() }
        drawIntoCanvas { ChampionArt.draw(it.nativeCanvas, size.minDimension, t, soon, fontScale, shots, t - cheerAt) }
    }
}

/**
 * The scene as a low camera sees it: the horizon sits near the bottom, the Friend rises from the hill
 * a little wider at its feet than at its head, and the keys and the name float above in the sky.
 * The sky, clouds, hills and name never change, so they are painted once per size and the frame
 * only moves the keys, the Friend and the sparkle ticks.
 */
private object ChampionArt {
    const val CHEER_TIME = .75f

    private const val INK = 0xFF563B35.toInt()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val picture = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val path = Path()
    private val box = RectF()
    private val matrix = Matrix()
    private val quadFrom = FloatArray(8)
    private val quadTo = FloatArray(8)
    private var type: Typeface = Typeface.DEFAULT_BOLD
    private var loaded = false

    private var back: Bitmap? = null
    private var front: Bitmap? = null
    private var made = ""

    fun load(context: android.content.Context) {
        if (loaded) return
        loaded = true
        type = runCatching {
            Typeface.Builder(context.assets, "fonts/Fredoka.ttf").setFontVariationSettings("'wght' 700, 'wdth' 100").build()
        }.getOrDefault(Typeface.DEFAULT_BOLD)
    }

    // ---- layout, in dial widths

    private const val FRIEND_W = .62f
    private const val FRIEND_TOP = .385f
    private const val FRIEND_X = .5f
    /** Where the head ends and the Friend's body begins, used to tap the Friend. */
    fun hitsFriend(x: Float, y: Float) = abs(x - FRIEND_X) < .27f && y in .45f..HILL

    private const val HILL = .915f

    private val keys = listOf(
        Key("+", 0xFFFFF1CC.toInt(), 0xFFEFD08C.toInt(), 0xFF8A5A3A.toInt(), -.18f, .135f),
        Key("\u2212", 0xFFE4D9FC.toInt(), 0xFFB9A6EC.toInt(), 0xFF6A559A.toInt(), -.06f, .108f),
        Key("\u00D7", 0xFFFFD2BE.toInt(), 0xFFEF9A82.toInt(), 0xFF9C4A3A.toInt(), .06f, .108f),
        Key("\u00F7", 0xFFD3F1E0.toInt(), 0xFF93D1B0.toInt(), 0xFF3F7D62.toInt(), .18f, .135f),
    )

    private class Key(val glyph: String, val lit: Int, val dark: Int, val ink: Int, val dx: Float, val y: Float)

    // ---- the frame

    fun draw(c: Canvas, s: Float, t: Float, soon: Boolean, fontScale: Float, shots: List<Bitmap>?, cheerAge: Float) {
        val stamp = "${s.toInt()}/$soon/${(fontScale * 10).toInt()}"
        if (stamp != made || back == null) paintStill(s, soon, fontScale, stamp)
        c.drawBitmap(back!!, 0f, 0f, null)
        val cheer = cheerAge in 0f..CHEER_TIME
        keys(c, s, t, if (cheer) cheerAge / CHEER_TIME else -1f)
        friend(c, s, t, shots, cheerAge)
        c.drawBitmap(front!!, 0f, 0f, null)
        sparkles(c, s, t, cheer)
    }

    private fun paintStill(s: Float, soon: Boolean, fontScale: Float, stamp: String) {
        made = stamp
        val side = s.toInt().coerceAtLeast(1)
        val a = back?.takeIf { it.width == side } ?: Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val b = front?.takeIf { it.width == side } ?: Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        a.eraseColor(0); b.eraseColor(0)
        val back = Canvas(a)
        sky(back, s)
        clouds(back, s)
        hill(back, s, .86f, 0xFFFFE6C8.toInt(), 0xFFFAD0B4.toInt(), -.2f, 2.35f, 1.5f)
        title(back, s, if (soon) "Coming\nsoon!" else "Maths\nChampion", fontScale)
        hill(Canvas(b), s, HILL, 0xFFFFDE8E.toInt(), 0xFFF2B34C.toInt(), .5f, 2.12f, 1.19f, grass = true)
        this.back = a
        this.front = b
    }

    private fun sky(c: Canvas, s: Float) {
        paint.color = Color.WHITE
        paint.alpha = 255
        paint.shader = LinearGradient(0f, 0f, 0f, s, 0xFFFFF8EE.toInt(), 0xFFFDE2CF.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, s, s, paint)
        paint.shader = RadialGradient(s * .5f, s * .72f, s * .55f, 0xAAFFFFFF.toInt(), 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, s, s, paint)
        paint.shader = null
    }

    private fun clouds(c: Canvas, s: Float) {
        // each cloud is a flat-bottomed pile of puffs
        fun cloud(cx: Float, cy: Float, w: Float, alpha: Int) {
            paint.color = Color.WHITE
            paint.alpha = alpha
            paint.maskFilter = BlurMaskFilter(s * .012f, BlurMaskFilter.Blur.NORMAL)
            val r = w * .26f
            c.drawCircle(s * cx - w * s * .26f, s * cy, r * s * .82f, paint)
            c.drawCircle(s * cx + w * s * .24f, s * cy + r * s * .08f, r * s * .74f, paint)
            c.drawCircle(s * cx, s * cy - r * s * .34f, r * s * 1.02f, paint)
            box.set(s * (cx - w * .5f), s * cy, s * (cx + w * .5f), s * cy + r * s * .8f)
            c.drawRoundRect(box, r * s * .4f, r * s * .4f, paint)
            paint.maskFilter = null
            paint.alpha = 255
        }
        cloud(.1f, .8f, .38f, 255)
        cloud(.93f, .74f, .32f, 245)
        cloud(.12f, .42f, .2f, 120)
        cloud(.9f, .5f, .18f, 110)
    }

    /** A low round hill: the crest is at [crest], [cx] and [cy] place its circle in dial widths. */
    private fun hill(c: Canvas, s: Float, crest: Float, lit: Int, dark: Int, cx: Float, cy: Float, r: Float, grass: Boolean = false) {
        // the circle's crest sits at cy - r; shift it so the crest lands where asked
        val shift = crest - (cy - r)
        path.reset()
        path.addCircle(s * (if (grass) .5f else cx + .5f), s * (cy + shift), s * r, Path.Direction.CW)
        paint.shader = LinearGradient(0f, s * crest, 0f, s * 1.05f, lit, dark, Shader.TileMode.CLAMP)
        c.drawPath(path, paint)
        paint.shader = null
        if (grass) {
            // a soft rim of light along the crest
            stroke.color = 0x66FFFFFF
            stroke.strokeWidth = s * .012f
            c.save()
            c.clipPath(path)
            c.drawCircle(s * .5f, s * (cy + shift) + s * .012f, s * r, stroke)
            c.restore()
        }
    }

    private fun title(c: Canvas, s: Float, words: String, fontScale: Float) {
        text.typeface = type
        val lines = words.split('\n')
        // grows a little with the system font size, but always inside the dial's width
        val grown = (1f + (fontScale - 1f) * .45f).coerceIn(.9f, 1.25f)
        text.textSize = s * .108f * grown
        val widest = lines.maxOf { text.measureText(it) }
        val room = s * .62f
        if (widest > room) text.textSize *= room / widest
        val leading = text.textSize * 1.04f
        val first = s * (.292f + (grown - 1f) * .06f)
        lines.forEachIndexed { i, line ->
            val y = first + i * leading
            text.shader = null
            text.color = Color.WHITE
            text.alpha = 190
            c.drawText(line, s * .5f + s * .003f, y + s * .007f, text)
            text.alpha = 255
            text.color = INK
            c.drawText(line, s * .5f, y, text)
        }
    }

    // ---- the keys

    private fun keys(c: Canvas, s: Float, t: Float, hop: Float) {
        val size = s * .1f
        keys.forEachIndexed { i, k ->
            val bob = sin(t * 1.9f + i * 1.4f) * s * .006f
            val lift = if (hop >= 0f) -sin(hop * PI.toFloat()) * s * .035f else 0f
            val cx = s * (.5f + k.dx)
            val cy = s * k.y + bob + lift
            c.save()
            c.rotate((i - 1.5f) * 4f + sin(t * 1.3f + i * 2f) * 2.5f, cx, cy)
            // soft shadow, then the moulded tile, then its glyph
            box.set(cx - size / 2f, cy - size / 2f, cx + size / 2f, cy + size / 2f)
            paint.color = 0x2E6B4A4E
            c.save()
            c.translate(s * .003f, s * .012f)
            c.drawRoundRect(box, size * .3f, size * .3f, paint)
            c.restore()
            paint.shader = RadialGradient(cx - size * .2f, cy - size * .25f, size * 1.1f, k.lit, k.dark, Shader.TileMode.CLAMP)
            c.drawRoundRect(box, size * .3f, size * .3f, paint)
            paint.shader = null
            stroke.color = k.dark
            stroke.strokeWidth = size * .035f
            c.drawRoundRect(box, size * .3f, size * .3f, stroke)
            paint.color = 0x88FFFFFF.toInt()
            box.set(cx - size * .36f, cy - size * .42f, cx - size * .06f, cy - size * .33f)
            c.drawRoundRect(box, size * .05f, size * .05f, paint)
            glyph(c, k, cx, cy, size)
            c.restore()
        }
    }

    private fun glyph(c: Canvas, k: Key, cx: Float, cy: Float, size: Float) {
        stroke.color = k.ink
        stroke.strokeWidth = size * .115f
        val r = size * .22f
        when (k.glyph) {
            "+" -> { c.drawLine(cx - r, cy, cx + r, cy, stroke); c.drawLine(cx, cy - r, cx, cy + r, stroke) }
            "\u2212" -> c.drawLine(cx - r, cy, cx + r, cy, stroke)
            "\u00D7" -> { c.drawLine(cx - r * .86f, cy - r * .86f, cx + r * .86f, cy + r * .86f, stroke); c.drawLine(cx - r * .86f, cy + r * .86f, cx + r * .86f, cy - r * .86f, stroke) }
            else -> {
                c.drawLine(cx - r, cy, cx + r, cy, stroke)
                paint.color = k.ink
                c.drawCircle(cx, cy - r * .82f, size * .06f, paint)
                c.drawCircle(cx, cy + r * .82f, size * .06f, paint)
            }
        }
    }

    // ---- the Friend

    private fun friend(c: Canvas, s: Float, t: Float, shots: List<Bitmap>?, cheerAge: Float) {
        val pics = shots ?: return
        val cheer = cheerAge in 0f..CHEER_TIME
        val u = if (cheer) cheerAge / CHEER_TIME else 0f
        // crouch, spring up, come down, settle
        val air = if (cheer) sin(u * PI.toFloat()).coerceAtLeast(0f) else 0f
        val squash = when {
            !cheer -> 0f
            u < .16f -> sin(u / .16f * PI.toFloat() * .5f) * .07f
            u > .8f -> sin((u - .8f) / .2f * PI.toFloat()) * .06f
            else -> 0f
        }
        val breathe = sin(t * 2.2f) * .008f
        val w = s * FRIEND_W
        val top = s * FRIEND_TOP - air * s * .04f
        val feet = top + w * 1.0f
        val tall = 1f + breathe - squash + air * .04f
        val h = w * tall
        // a low camera looks up: the feet are nearest and wide, the head farther and a touch narrower
        val topW = w * .94f
        val botW = w * 1.06f
        val yTop = feet - h
        quadFrom[0] = 0f; quadFrom[1] = 0f; quadFrom[2] = 256f; quadFrom[3] = 0f
        quadFrom[4] = 256f; quadFrom[5] = 256f; quadFrom[6] = 0f; quadFrom[7] = 256f
        val cx = s * FRIEND_X
        quadTo[0] = cx - topW / 2f; quadTo[1] = yTop; quadTo[2] = cx + topW / 2f; quadTo[3] = yTop
        quadTo[4] = cx + botW / 2f; quadTo[5] = feet; quadTo[6] = cx - botW / 2f; quadTo[7] = feet
        matrix.reset()
        val pic = pics[if (cheer || blinking(t)) 1 else 0]
        quadFrom[2] = pic.width.toFloat(); quadFrom[4] = pic.width.toFloat()
        quadFrom[5] = pic.height.toFloat(); quadFrom[7] = pic.height.toFloat()
        matrix.setPolyToPoly(quadFrom, 0, quadTo, 0, 4)
        // a soft contact shadow on the hill
        paint.color = 0x33814A20
        box.set(cx - w * .36f, s * HILL - s * .012f, cx + w * .36f, s * HILL + s * .03f)
        paint.maskFilter = BlurMaskFilter(s * .012f, BlurMaskFilter.Blur.NORMAL)
        c.drawOval(box, paint)
        paint.maskFilter = null
        paint.color = Color.WHITE
        paint.alpha = 255
        c.drawBitmap(pic, matrix, picture)
    }

    private fun blinking(t: Float) = t % 3.7f in 3.45f..3.58f

    // ---- the sparkle ticks

    private fun sparkles(c: Canvas, s: Float, t: Float, cheer: Boolean) {
        // short rounded strokes fanning out from the Friend's head, pulsing in turn
        val centreX = s * .5f
        val centreY = s * .66f
        val rays = listOf(Triple(-50f, .26f, 0f), Triple(-24f, .27f, .9f), Triple(2f, .26f, 1.8f), Triple(-130f, .26f, 2.7f), Triple(-156f, .27f, 3.6f))
        for ((angle, reach, phase) in rays) {
            val pulse = .5f + .5f * sin(t * 3.2f + phase)
            val boost = if (cheer) 1.3f else 1f
            val from = s * (reach + .008f * pulse)
            val to = from + s * (.024f + .02f * pulse) * boost
            val a = angle * PI.toFloat() / 180f
            stroke.color = 0xFFF4B73C.toInt()
            stroke.alpha = (150 + 105 * pulse).toInt()
            stroke.strokeWidth = s * .013f
            c.drawLine(centreX + cos(a) * from, centreY + sin(a) * from, centreX + cos(a) * to, centreY + sin(a) * to, stroke)
        }
        stroke.alpha = 255
    }
}
