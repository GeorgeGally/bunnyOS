package com.bunnyos.steps

import android.graphics.BlurMaskFilter
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.bunnyos.alarms.heroTime
import com.bunnyos.face.ClockPalette
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/** One print of the splash's trail, in dial widths: its middle, the way it points in degrees from straight up, and which paw. */
internal class PawPrint(val x: Float, val y: Float, val turn: Float, val left: Boolean)

/**
 * The trail across the dial: prints to either side of a gentle bend, from the lower left up to the upper right, passing
 * behind the title in the middle: three prints below it, then three above.
 */
internal object PawTrail {
    const val COUNT = 6
    /** A print's length. */
    const val LENGTH = .15f
    /** Seconds between paw prints; the last lands well before the splash makes way. */
    const val BEAT = .19f
    /** How far the trail bends off a straight line. */
    private const val BEND = .012f
    /** How far each paw lands to its own side of the trail. */
    private const val SIDE = .044f
    /** Degrees each paw turns out from the way along the trail. */
    private const val SPLAY = 5f
    // where the trail starts and how far it runs; halfway it goes behind the title, so it is higher by BEHIND after
    private const val X0 = .27f
    private const val ACROSS = .46f
    private const val Y0 = .83f
    private const val UP = .3f
    private const val BEHIND = .38f

    val prints: List<PawPrint> = List(COUNT) { i ->
        val t = i / (COUNT - 1f)
        val x = X0 + ACROSS * t
        val y = Y0 - UP * t - if (t > .5f) BEHIND else 0f
        val bend = BEND * sin(t * 2f * PI.toFloat())
        // the way along the bend, and the side step across it
        val slope = BEND * 2f * PI.toFloat() * cos(t * 2f * PI.toFloat())
        val dx = ACROSS + slope * .73f
        val dy = -UP + slope * .68f
        val long = kotlin.math.hypot(dx, dy)
        val side = if (i % 2 == 0) -1f else 1f
        PawPrint(x + bend * .73f - dy / long * SIDE * side, y + bend * .68f + dx / long * SIDE * side,
            atan2(dx, -dy) * 180f / PI.toFloat() + SPLAY * side, i % 2 == 0)
    }

    /** How far print [i] has landed at [time] seconds: 0 before its turn, then a gentle pop that settles at 1. */
    fun landed(i: Int, time: Float): Float {
        val t = time - i * BEAT
        return if (t <= 0f) 0f else 1f - exp(-t * 11f) * cos(t * 15f)
    }
}

/** The page's name in the middle of the dial, in dial widths: a title in the round type, the candy inside a white border. */
internal object StepsTitle {
    const val TEXT = "Steps"
    const val SIZE = .17f
    /** The white border, either side of the letters' edge. */
    const val BORDER = .03f
    /** How high the capitals stand, in text sizes (Fredoka's are a little over .7). */
    const val CAP = .72f
    /** Low enough that the capitals stand centred on the dial. */
    const val BASELINE = .5f + SIZE * CAP / 2f
}

/** The splash of the Steps page: paw prints hopping across the dial, one after another. A tap hurries it on. */
@Composable
internal fun StepsSplash(running: Boolean, onSkip: () -> Unit) {
    val time by heroTime(running, pace = com.bunnyos.alarms.SPLASH_PACE)
    val accent = ClockPalette.ORANGE
    val ground = accent
    val tint = remember(accent) { Color(com.bunnyos.Candy.behind(accent)) }
    val edge = remember(accent) { Color(pawEdge(ground)) }
    val context = LocalContext.current
    val type = remember {
        runCatching {
            Typeface.Builder(context.assets, "fonts/Fredoka.ttf").setFontVariationSettings("'wght' 700, 'wdth' 100").build()
        }.getOrDefault(Typeface.DEFAULT_BOLD)
    }
    val letters = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; strokeJoin = Paint.Join.ROUND } }
    Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Steps" }
        .clickable(remember { MutableInteractionSource() }, null, onClick = onSkip)) {
        val d = size.minDimension
        drawRect(Color(ground))
        PawTrail.prints.forEachIndexed { i, print ->
            // at rest the whole trail is down, so the page reads while it slides in
            val k = if (running) PawTrail.landed(i, time) else 1f
            if (k > 0f) drawPawPrint(print, d, k, tint, edge)
        }
        drawTitle(d, letters.apply { typeface = type }, tint.toArgb())
    }
}

/** "Steps" in the candy with a white border and a soft shadow under both, so it reads on every system colour. */
private fun DrawScope.drawTitle(d: Float, letters: Paint, candy: Int) {
    val c = drawContext.canvas.nativeCanvas
    val x = size.width / 2f
    val y = size.height / 2f + d * (StepsTitle.BASELINE - .5f)
    letters.textSize = d * StepsTitle.SIZE
    letters.style = Paint.Style.FILL_AND_STROKE
    letters.strokeWidth = d * StepsTitle.BORDER * 2f
    letters.color = 0x40000000
    letters.maskFilter = BlurMaskFilter(d * .01f, BlurMaskFilter.Blur.NORMAL)
    c.drawText(StepsTitle.TEXT, x + d * .004f, y + d * .012f, letters)
    letters.maskFilter = null
    letters.color = android.graphics.Color.WHITE
    c.drawText(StepsTitle.TEXT, x, y, letters)
    letters.style = Paint.Style.FILL
    letters.color = candy
    c.drawText(StepsTitle.TEXT, x, y, letters)
}

/** The thin sticker edge round a paw in the Friend's candy: the paw keeps its own light colour, and the edge makes it stand out on [ground]. */
internal fun pawEdge(ground: Int): Int = com.bunnyos.Candy.ink(ground)

/** A bunny's paw: a round pad under four toe beans, each with a soft shine. */
private fun DrawScope.drawPawPrint(print: PawPrint, d: Float, k: Float, tint: Color, edge: Color) {
    val h = d * PawTrail.LENGTH
    val alpha = k.coerceIn(0f, 1f)
    val color = tint.copy(alpha = alpha)
    val rim = Stroke(h * .06f)
    val outline = edge.copy(alpha = alpha)
    val shine = Color.White.copy(alpha = .3f * alpha)
    withTransform({
        translate(d * print.x, d * print.y)
        rotate(print.turn, Offset.Zero)
        scale(k, k, Offset.Zero)
    }) {
        drawPath(Path().apply {
            moveTo(0f, -h * .1f)
            cubicTo(h * .17f, -h * .1f, h * .33f, h * .1f, h * .33f, h * .27f)
            cubicTo(h * .33f, h * .43f, h * .2f, h * .5f, 0f, h * .5f)
            cubicTo(-h * .2f, h * .5f, -h * .33f, h * .43f, -h * .33f, h * .27f)
            cubicTo(-h * .33f, h * .1f, -h * .17f, -h * .1f, 0f, -h * .1f)
            close()
        }.also { drawPath(it, outline, style = rim) }, color)
        drawOval(shine, Offset(-h * .17f, h * .02f), Size(h * .2f, h * .11f))
        for ((x, y, lean) in TOES) {
            withTransform({ translate(h * x, h * y); rotate(lean, Offset.Zero) }) {
                drawOval(outline, Offset(-h * .095f, -h * .125f), Size(h * .19f, h * .25f), style = rim)
                drawOval(color, Offset(-h * .095f, -h * .125f), Size(h * .19f, h * .25f))
                drawOval(shine, Offset(-h * .05f, -h * .085f), Size(h * .07f, h * .07f))
            }
        }
    }
}

/** The toe beans in print lengths from its middle, and how far each leans outward. */
private val TOES = listOf(Triple(-.37f, -.08f, -28f), Triple(-.135f, -.3f, -8f), Triple(.135f, -.3f, 8f), Triple(.37f, -.08f, 28f))
