package com.bunnyos.game

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.CornerPathEffect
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

/**
 * Maths Champion's splash. The race ([MoonshotPage]) starts by itself, or at once with a tap; a tap on the Friend makes it
 * jump and cheer first.
 */
@Composable
internal fun MathsChampionSplash(ctx: PageContext, onTap: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val fontScale = LocalDensity.current.fontScale
    remember { ChampionArt.load(context) }
    val calm = remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val frames = rememberFriendFrames(Figure.CHAMPION, 256)
    // animates only while this page is on screen
    val frame = rememberFrames(ctx.active && !calm) { }
    val start by rememberUpdatedState(onTap)
    var cheering by remember { mutableStateOf(false) }
    var cheerAt by remember { mutableStateOf(-10f) }
    val clock = remember { floatArrayOf(0f) }
    // when the podium started to build: the first frame this splash is the page on screen
    val built = remember { floatArrayOf(Float.NaN) }
    LaunchedEffect(cheering, ctx.active) {
        if (!cheering) return@LaunchedEffect
        if (ctx.active) {
            delay((ChampionArt.CHEER_TIME * 1000).toLong())
            start()
        }
        cheering = false
    }
    ComposeCanvas(
        Modifier
            .fillMaxSize()
            .semantics {
                contentDescription = MATHS_CHAMPION_TITLE
                onClick(label = "Play $MATHS_CHAMPION_TITLE") { start(); true }
            }
            .pointerInput(calm) {
                detectTapGestures { at ->
                    val s = minOf(size.width, size.height).toFloat()
                    if (!calm && !cheering && ChampionArt.hitsFriend(at.x / s, at.y / s)) {
                        cheerAt = clock[0]
                        cheering = true
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    } else start()
                }
            }
    ) {
        val t = if (calm) 0f else (frame / 1e9 % 3600.0).toFloat()
        clock[0] = t
        if (built[0].isNaN() && ctx.active && frame != 0L) built[0] = t
        val age = if (calm) Podium.BUILT else if (built[0].isNaN()) 0f else t - built[0]
        val shots = frames?.map { it.asAndroidBitmap() }
        drawIntoCanvas { ChampionArt.draw(it.nativeCanvas, size.minDimension, t, age, fontScale, shots, t - cheerAt) }
    }
}

/**
 * The winners' podium, in dial widths: four blocks side by side, one maths sign each, with the Friend
 * on the tallest. They pop up from the hill one by one, the tallest last, and it carries the Friend up.
 */
internal object Podium {
    /** [order] is its turn to pop up. */
    class Block(val sign: Char, val left: Float, val right: Float, val height: Float, val order: Int, val lit: Int, val dark: Int, val ink: Int)

    const val BASE = .92f
    private const val STEP = .17f
    private const val POP = .46f
    /** How long the whole podium takes to build. */
    const val BUILT = STEP * 3 + POP

    val blocks = listOf(
        Block('\u2212', .245f, .36f, .153f, 1, 0xFF7CCBFF.toInt(), 0xFF2F8FE6.toInt(), 0xFF1B5FA8.toInt()),
        Block('\u00D7', .36f, .53f, .204f, 3, 0xFFB79BFF.toInt(), 0xFF7B55E0.toInt(), 0xFF5233A6.toInt()),
        Block('+', .53f, .645f, .177f, 2, 0xFFFF9DB6.toInt(), 0xFFF0557F.toInt(), 0xFFB02C56.toInt()),
        Block('\u00F7', .645f, .755f, .128f, 0, 0xFF8BE3A6.toInt(), 0xFF35B56C.toInt(), 0xFF1D7C46.toInt()),
    )
    val top = blocks.maxBy { it.height }

    /** A low camera looks up, so everything draws in towards the middle the higher it stands. */
    fun lean(x: Float, y: Float) = .5f + (x - .5f) * (1f - (BASE - y) * .22f)

    /** How far up [block] has popped: 0 in the hill, a little over 1 on the way, then 1. */
    fun rise(block: Block, age: Float): Float {
        val u = ((age - block.order * STEP) / POP).coerceIn(0f, 1f) - 1f
        return 1f + 2.9f * u * u * u + 1.9f * u * u
    }
}

/**
 * The scene as a low camera sees it: the podium stands on a hill near the bottom, the Friend cheers on
 * its tallest block, a little wider at the feet than at the head, and the name is in the sky.
 * The sky, clouds, hills, name and blocks never change, so they are painted once per size and the frame
 * only moves the blocks, the Friend and the sparkle ticks.
 */
private object ChampionArt {
    const val CHEER_TIME = .75f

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
    private var blocks: List<Bitmap> = emptyList()
    private var made = ""

    fun load(context: android.content.Context) {
        if (loaded) return
        loaded = true
        type = runCatching {
            Typeface.Builder(context.assets, "fonts/Fredoka.ttf").setFontVariationSettings("'wght' 700, 'wdth' 100").build()
        }.getOrDefault(Typeface.DEFAULT_BOLD)
    }

    // ---- layout, in dial widths

    private const val FRIEND_W = .465f
    private val FRIEND_X = Podium.lean((Podium.top.left + Podium.top.right) / 2f, Podium.BASE - Podium.top.height)
    fun hitsFriend(x: Float, y: Float) = abs(x - FRIEND_X) < .19f && y in .3f..Podium.BASE - Podium.top.height

    /** Room round a block's picture for its soft shadow. */
    private const val PAD = .03f

    // ---- the frame

    /** [age] is the time since the podium started to build. */
    fun draw(c: Canvas, s: Float, t: Float, age: Float, fontScale: Float, shots: List<Bitmap>?, cheerAge: Float) {
        val stamp = "${s.toInt()}/${(fontScale * 10).toInt()}/${com.bunnyos.Ground.colour}"
        if (stamp != made || back == null) paintStill(s, fontScale, stamp)
        c.drawBitmap(back!!, 0f, 0f, null)
        val cheer = cheerAge in 0f..CHEER_TIME
        podium(c, s, age)
        friend(c, s, t, age, shots, cheerAge)
        if (age >= Podium.BUILT) sparkles(c, s, t, cheer)
    }

    private fun paintStill(s: Float, fontScale: Float, stamp: String) {
        made = stamp
        val side = s.toInt().coerceAtLeast(1)
        val a = back?.takeIf { it.width == side } ?: Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        a.eraseColor(0)
        val back = Canvas(a)
        sky(back, s)
        clouds(back, s)
        hill(back, s, .79f, 0xFFFFE6C8.toInt(), 0xFFFAD0B4.toInt(), -.2f, 2.35f, 1.5f)
        hill(back, s, .865f, 0xFFFFDE8E.toInt(), 0xFFF2B34C.toInt(), .5f, 2.12f, 1.19f, grass = true)
        title(back, s, "Maths\nChampion", fontScale)
        this.back = a
        blocks = Podium.blocks.map { block(s, it) }
    }

    private fun sky(c: Canvas, s: Float) {
        paint.color = Color.WHITE
        paint.alpha = 255
        // the system colour, lit a little from above, with a soft glow behind the podium
        val ground = com.bunnyos.Accent.tints(com.bunnyos.Ground.colour)
        paint.shader = LinearGradient(0f, 0f, 0f, s, ground.lit, ground.base, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, s, s, paint)
        paint.shader = RadialGradient(s * .5f, s * .72f, s * .55f, 0x55FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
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
        val grown = (1f + (fontScale - 1f) * .45f).coerceIn(.9f, 1.15f)
        text.textSize = s * .108f * grown
        val widest = lines.maxOf { text.measureText(it) }
        val room = s * .62f
        if (widest > room) text.textSize *= room / widest
        val leading = text.textSize * 1.04f
        // grows upwards, away from the Friend's ears
        val first = s * .27f - leading * (lines.size - 1)
        lines.forEachIndexed { i, line ->
            val y = first + i * leading
            text.shader = null
            // the colour's own ink, with a soft drop away from it
            val dark = com.bunnyos.Ground.dark
            text.color = if (dark) Color.BLACK else Color.WHITE
            text.alpha = if (dark) 70 else 150
            c.drawText(line, s * .5f + s * .003f, y + s * .007f, text)
            text.alpha = 255
            text.color = com.bunnyos.Ground.ink
            c.drawText(line, s * .5f, y, text)
        }
    }

    // ---- the podium

    private fun podium(c: Canvas, s: Float, age: Float) {
        Podium.blocks.forEachIndexed { i, b ->
            val up = Podium.rise(b, age)
            if (up <= 0f) return@forEachIndexed
            // a block grows out of the hill: its foot stays put
            c.save()
            c.scale(1f, up, 0f, s * Podium.BASE)
            c.drawBitmap(blocks[i], s * (b.left - PAD), s * (Podium.BASE - b.height - PAD), picture)
            c.restore()
        }
    }

    /** One block's picture: a moulded front with a lit top edge, its sign pressed into the middle. */
    private fun block(s: Float, b: Podium.Block): Bitmap {
        val top = Podium.BASE - b.height
        val picture = Bitmap.createBitmap(
            ceil(s * (b.right - b.left + PAD * 2)).toInt().coerceAtLeast(1),
            ceil(s * (b.height + PAD * 2)).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888,
        )
        val c = Canvas(picture)
        c.translate(-s * (b.left - PAD), -s * (top - PAD))
        val gap = .003f
        val round = CornerPathEffect(s * .038f)
        fun front(drop: Float) {
            val y0 = top + drop
            path.reset()
            path.moveTo(s * (Podium.lean(b.left, y0) + gap), s * y0)
            path.lineTo(s * (Podium.lean(b.right, y0) - gap), s * y0)
            path.lineTo(s * (b.right - gap), s * Podium.BASE)
            path.lineTo(s * (b.left + gap), s * Podium.BASE)
            path.close()
        }
        paint.pathEffect = round
        // its shadow on the hill
        front(b.height * .6f)
        paint.color = 0x55814A20
        paint.maskFilter = BlurMaskFilter(s * .012f, BlurMaskFilter.Blur.NORMAL)
        c.save()
        c.translate(0f, s * .01f)
        c.drawPath(path, paint)
        c.restore()
        paint.maskFilter = null
        // the top edge catches the light, the front falls into shade towards its foot
        front(0f)
        paint.color = mix(b.lit, Color.WHITE, .55f)
        c.drawPath(path, paint)
        front(.016f)
        paint.color = Color.WHITE
        paint.shader = LinearGradient(s * b.left, s * top, s * (b.left + (b.right - b.left) * .5f), s * Podium.BASE, b.lit, b.dark, Shader.TileMode.CLAMP)
        c.drawPath(path, paint)
        paint.shader = null
        paint.pathEffect = null
        val cy = top + .016f + (b.height - .016f) * .5f
        val cx = Podium.lean((b.left + b.right) / 2f, cy)
        val size = s * minOf(b.right - b.left, b.height) * .3f
        sign(c, b.sign, s * cx, s * cy + size * .1f, size, b.ink)
        sign(c, b.sign, s * cx, s * cy, size, Color.WHITE)
        return picture
    }

    private fun mix(a: Int, b: Int, u: Float): Int {
        fun part(shift: Int) = ((a shr shift and 255) * (1f - u) + (b shr shift and 255) * u).toInt() shl shift
        return Color.BLACK or part(16) or part(8) or part(0)
    }

    /** A thick round-ended maths sign reaching [r] each way from its middle. */
    private fun sign(c: Canvas, sign: Char, cx: Float, cy: Float, r: Float, ink: Int) {
        stroke.color = ink
        stroke.strokeWidth = r * .5f
        when (sign) {
            '+' -> { c.drawLine(cx - r, cy, cx + r, cy, stroke); c.drawLine(cx, cy - r, cx, cy + r, stroke) }
            '\u2212' -> c.drawLine(cx - r, cy, cx + r, cy, stroke)
            '\u00D7' -> { val d = r * .78f; c.drawLine(cx - d, cy - d, cx + d, cy + d, stroke); c.drawLine(cx - d, cy + d, cx + d, cy - d, stroke) }
            else -> {
                c.drawLine(cx - r, cy, cx + r, cy, stroke)
                paint.color = ink
                c.drawCircle(cx, cy - r * .86f, r * .3f, paint)
                c.drawCircle(cx, cy + r * .86f, r * .3f, paint)
            }
        }
    }

    // ---- the Friend

    private fun friend(c: Canvas, s: Float, t: Float, age: Float, shots: List<Bitmap>?, cheerAge: Float) {
        val pics = shots ?: return
        val cheer = cheerAge in 0f..CHEER_TIME
        val u = if (cheer) cheerAge / CHEER_TIME else 0f
        // crouch, spring up, come down, settle
        val air = if (cheer) sin(u * PI.toFloat()).coerceAtLeast(0f) else 0f
        // between cheers, two happy little hops every so often
        val beat = if (cheer || age < Podium.BUILT) -1f else (age - Podium.BUILT) % HOP_EVERY / HOP_TIME
        val hop = if (beat in 0f..2f) abs(sin(beat * PI.toFloat())) * (if (beat < 1f) .026f else .016f) else 0f
        val squash = when {
            beat in 2f..2.6f -> sin((beat - 2f) / .6f * PI.toFloat()) * .05f
            !cheer -> 0f
            u < .16f -> sin(u / .16f * PI.toFloat() * .5f) * .07f
            u > .8f -> sin((u - .8f) / .2f * PI.toFloat()) * .06f
            else -> 0f
        }
        val breathe = sin(t * 2.2f) * .008f
        val w = s * FRIEND_W
        // the tallest block carries it up as it pops
        val stand = s * (Podium.BASE - Podium.top.height * Podium.rise(Podium.top, age))
        val feet = stand + s * FOOT_DROP - (air * .022f + hop) * s
        val tall = 1f + breathe - squash + air * .02f
        val h = w * tall
        // a low camera looks up: the feet are nearest and wide, the head farther and a touch narrower
        val topW = w * .93f
        val botW = w * 1.1f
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
        // a soft shadow where it stands
        paint.color = 0x55402070
        box.set(cx - w * .2f, stand - s * .002f, cx + w * .2f, stand + s * .014f)
        c.drawOval(box, paint)
        paint.color = Color.WHITE
        paint.alpha = 255
        c.drawBitmap(pic, matrix, picture)
    }

    private const val HOP_EVERY = 2.6f
    private const val HOP_TIME = .3f
    /** The feet sit this far over the block's lit top edge. */
    private const val FOOT_DROP = .02f

    private fun blinking(t: Float) = t % 3.7f in 3.45f..3.58f

    // ---- the sparkle ticks

    private fun sparkles(c: Canvas, s: Float, t: Float, cheer: Boolean) {
        // short rounded strokes fanning out from the Friend's head, pulsing in turn
        val centreX = s * FRIEND_X
        val centreY = s * .505f
        val rays = listOf(Triple(-36f, .21f, 0f), Triple(-13f, .215f, .9f), Triple(10f, .21f, 1.8f), Triple(-144f, .21f, 2.7f), Triple(-167f, .215f, 3.6f))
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
