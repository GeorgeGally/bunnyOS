package com.bunnyos.calc

import android.graphics.Paint
import android.graphics.Typeface
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.bunnyos.Accent
import com.bunnyos.alarms.SPLASH_MS
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The sum in hand. It outlives the page, so a look at another section does not lose it. */
internal object CalcWorld {
    var sum by mutableStateOf(Calculator())
        private set
    /** Counts the keys pressed, so the face can answer each one. */
    var presses by mutableIntStateOf(0)
        private set

    fun press(key: CalcKey) {
        sum = when (key) {
            is CalcKey.Digit -> sum.digit(key.value)
            is CalcKey.Sign -> sum.sign(key.op)
            CalcKey.Equals -> sum.equal()
            CalcKey.Clear -> Calculator()
        }
        presses++
    }

    /** Debug staging: types [keys] one by one, as in "12+34=" (x and / for times and divide, c to clear). */
    fun debugStage(keys: String) {
        sum = Calculator()
        for (k in keys) CalcKeys.all.firstOrNull { it.typed == k }?.let(::press)
    }
}

internal sealed class CalcKey(val label: String, val typed: Char) {
    class Digit(val value: Int) : CalcKey(value.toString(), '0' + value)
    class Sign(val op: Op, typed: Char) : CalcKey(op.spoken, typed)
    data object Equals : CalcKey("equals", '=')
    data object Clear : CalcKey("clear", 'c')
}

/** Where a key sits, in dial widths: its middle and how far its face reaches each way. */
internal class KeySpot(val key: CalcKey, val x: Float, val y: Float, val halfWidth: Float, val halfHeight: Float)

/**
 * The keys as on a pocket calculator, four across and four down, with the signs down the right:
 * 7 8 9 divide, 4 5 6 times, 1 2 3 minus, 0 clear equals plus. The whole dial is the calculator's body.
 */
internal object CalcKeys {
    const val ACROSS = .175f
    const val DOWN = .14f
    const val TOP_ROW = .392f
    const val HALF_WIDTH = .079f
    const val HALF_HEIGHT = .06f
    /** How round a key's corners are. */
    const val ROUND = .052f

    private fun sign(op: Op) = CalcKey.Sign(op, when (op) { Op.ADD -> '+'; Op.SUBTRACT -> '-'; Op.MULTIPLY -> 'x'; Op.DIVIDE -> '/' })
    private fun digits(vararg d: Int) = d.map { CalcKey.Digit(it) }
    private val rows: List<List<CalcKey>> = listOf(
        digits(7, 8, 9) + sign(Op.DIVIDE),
        digits(4, 5, 6) + sign(Op.MULTIPLY),
        digits(1, 2, 3) + sign(Op.SUBTRACT),
        listOf(CalcKey.Digit(0), CalcKey.Clear, CalcKey.Equals, sign(Op.ADD)),
    )

    val spots: List<KeySpot> = rows.flatMapIndexed { row, keys ->
        keys.mapIndexed { column, key -> KeySpot(key, .5f + (column - 1.5f) * ACROSS, TOP_ROW + row * DOWN, HALF_WIDTH, HALF_HEIGHT) }
    }

    val all: List<CalcKey> = spots.map { it.key }
}

/** The screen at the top of the dial, in dial widths. */
internal object CalcScreen {
    const val LEFT = .225f
    const val RIGHT = .775f
    const val TOP = .075f
    const val BOTTOM = .28f
    const val ROUND = .085f
    /** The face's middle while it has the screen to itself, and where it moves up to over a number. */
    const val FACE = .178f
    const val FACE_UP = .131f
    const val NUMBER = .229f
    /** The digits' size at their biggest, and the smallest they are ever drawn. */
    const val BIG = .092f
    const val SMALL = .075f
}

/** The calculator section: a squishy pocket calculator in the system colour, with a little face on its screen that reacts. */
@Composable
internal fun CalcPage(active: Boolean) {
    val context = LocalContext.current
    val view = LocalView.current
    val type = remember {
        runCatching { Typeface.Builder(context.assets, "fonts/Fredoka.ttf").setFontVariationSettings("'wght' 700").build() }
            .getOrDefault(Typeface.DEFAULT_BOLD)
    }
    val reading = remember(type) { Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = type; textAlign = Paint.Align.CENTER } }
    val accent = Accent.base
    val palette = remember(accent) { CalcPalette.of(accent) }
    val sum = CalcWorld.sum
    val presses = CalcWorld.presses

    // the splash greets every arrival, then makes way by itself (a tap hurries it); leaving the page brings it back
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(active) {
        if (!active) started = false
        else if (!started) { delay(SPLASH_MS); started = true }
    }

    // the face: a blink and a little wiggle for a key, a bounce for an answer, a wobble for an oops
    val wiggle = remember { Animatable(0f) }
    val bounce = remember { Animatable(0f) }
    val wobble = remember { Animatable(0f) }
    val pop = remember { Animatable(1f) }
    val dots = remember { Animatable(1f) }
    var seen by remember { mutableIntStateOf(presses) }
    LaunchedEffect(presses, active, started) {
        if (presses == seen || !active || !started) { seen = presses; return@LaunchedEffect }
        seen = presses
        when (sum.answer) {
            is Answer.Number -> coroutineScope {
                dots.snapTo(0f)
                pop.snapTo(.6f)
                launch { dots.animateTo(1f, tween(700, easing = LinearEasing)) }
                launch { pop.animateTo(1f, spring(dampingRatio = .45f, stiffness = 500f)) }
                bounce.snapTo(0f)
                bounce.animateTo(1f, tween(900, easing = LinearEasing))
                bounce.snapTo(0f)
            }
            Answer.DivideByZero, Answer.TooBig -> {
                wobble.snapTo(0f)
                wobble.animateTo(1f, tween(700, easing = LinearEasing))
                wobble.snapTo(0f)
            }
            null -> {
                wiggle.snapTo(0f)
                wiggle.animateTo(1f, tween(320, easing = LinearEasing))
                wiggle.snapTo(0f)
            }
        }
    }
    val fresh = sum == Calculator()
    // the face has the screen to itself until there is a number, then it moves up to look over it
    val lift by animateFloatAsState(if (fresh) 0f else 1f, spring(dampingRatio = .7f, stiffness = 400f), label = "face")

    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val dial = minOf(maxWidth, maxHeight)
        Box(Modifier.size(dial)) {
            Canvas(
                Modifier.fillMaxSize().semantics {
                    contentDescription = sum.spoken()
                    liveRegion = LiveRegionMode.Polite
                }
            ) {
                val s = size.minDimension
                body(palette)
                val lines = sum.lines()
                val mood = when (sum.answer) { is Answer.Number -> Mood.HAPPY; null -> Mood.CALM; else -> Mood.OOPS }
                // up and down again, with a second smaller bounce
                val b = (bounce.value / .7f).coerceAtMost(1f)
                val jump = if (b <= 0f || b >= 1f) 0f else if (b < .6f) sin(b / .6f * PI.toFloat()) else sin((b - .6f) / .4f * PI.toFloat()) * .4f
                val sway = sin(wobble.value * PI.toFloat() * 6f) * (1f - wobble.value)
                calcScreen(Offset(s * CalcScreen.LEFT, s * CalcScreen.TOP), Size(s * (CalcScreen.RIGHT - CalcScreen.LEFT), s * (CalcScreen.BOTTOM - CalcScreen.TOP)), s * CalcScreen.ROUND, palette)
                // two lines need the whole screen, so the face makes way
                if (lines.size == 1) {
                    val at = Offset(s * (.5f + sway * .012f), s * (CalcScreen.FACE + (CalcScreen.FACE_UP - CalcScreen.FACE) * lift - jump * .012f))
                    calcFace(at, s * (1f - .13f * lift), palette, mood, blink = sin(wiggle.value * PI.toFloat()),
                        glee = if (bounce.value > 0f) 1f else 0f, tilt = sin(wiggle.value * PI.toFloat() * 2f) * 5f * (1f - wiggle.value) + sway * 5f)
                }
                if (!fresh) scale(pop.value, pivot = Offset(s * .5f, s * CalcScreen.NUMBER)) { reading(lines, reading) }
                burst(dots.value, palette)
            }
            for (spot in CalcKeys.spots) {
                KeyButton(
                    Modifier.offset(dial * (spot.x - CalcKeys.ACROSS / 2f), dial * (spot.y - CalcKeys.DOWN / 2f)).size(dial * CalcKeys.ACROSS, dial * CalcKeys.DOWN),
                    spot, type, palette,
                    chosen = spot.key is CalcKey.Sign && spot.key.op == sum.op && sum.answer == null,
                ) {
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    CalcWorld.press(spot.key)
                }
            }
        }
        if (!started) CalcSplash(running = active) { started = true }
    }
}

/** One key. A touch counts anywhere in its square of the grid, a little past the face that is drawn. */
@Composable
private fun KeyButton(modifier: Modifier, spot: KeySpot, type: Typeface, p: CalcPalette, chosen: Boolean, onPress: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    val down by touch.collectIsPressedAsState()
    // squished under a finger, and springing back with a wobble; the chosen sign stays half down
    val press by animateFloatAsState(if (down) 1f else if (chosen) .55f else 0f, spring(dampingRatio = .38f, stiffness = 650f), label = "key")
    val text = remember(type) { Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = type; textAlign = Paint.Align.CENTER } }
    val deep = spot.key is CalcKey.Sign || spot.key == CalcKey.Equals
    Canvas(
        modifier
            .semantics { contentDescription = spot.key.label }
            .clickable(touch, indication = null, role = Role.Button, onClick = onPress)
    ) {
        val unit = size.width / CalcKeys.ACROSS
        val hh = unit * spot.halfHeight
        puffyKey(center, unit * spot.halfWidth, hh, unit * CalcKeys.ROUND, deep, p, press)
        val at = center + Offset(0f, pressDrop(hh, press))
        when (val key = spot.key) {
            is CalcKey.Digit -> embossedText(key.label, hh * 1.5f, at, p.ink, p.inkUnder, text)
            CalcKey.Clear -> embossedText("C", hh * 1.5f, at, p.ink, p.inkUnder, text)
            else -> embossedSign(key, hh * .4f, at, p.onSign, p.onSignUnder)
        }
    }
}

/** The body: the whole dial as one thick soft pillow, lit from the upper left and falling away at its edge. */
private fun DrawScope.body(p: CalcPalette) {
    val s = size.minDimension
    drawRect(p.body)
    drawCircle(Brush.radialGradient(listOf(p.bodyLit, p.body.copy(alpha = 0f)), Offset(s * .36f, s * .26f), s * .62f), s * .62f, Offset(s * .36f, s * .26f))
    drawCircle(Brush.radialGradient(0f to Color.Transparent, .84f to Color.Transparent, 1f to p.bodyShade, center = center, radius = s * .5f), s * .5f)
}

/** The number, as big as its line allows and never smaller than [CalcScreen.SMALL]. */
private fun DrawScope.reading(lines: List<String>, paint: Paint) {
    val s = size.minDimension
    paint.color = CalcPalette.eye.toArgb()
    val room = s * (CalcScreen.RIGHT - CalcScreen.LEFT - .075f)
    paint.textSize = s * if (lines.size == 1) CalcScreen.BIG else CalcScreen.SMALL + .006f
    val widest = lines.maxOf { paint.measureText(it) }
    if (widest > room) paint.textSize = (paint.textSize * room / widest).coerceAtLeast(s * CalcScreen.SMALL)
    val step = paint.textSize * 1.04f
    val middle = s * if (lines.size == 1) CalcScreen.NUMBER else (CalcScreen.TOP + CalcScreen.BOTTOM) / 2f + .004f
    val first = middle - (lines.size - 1) * step / 2f - (paint.ascent() + paint.descent()) / 2f
    drawIntoCanvas { c -> lines.forEachIndexed { i, line -> c.nativeCanvas.drawText(line, s * .5f, first + i * step, paint) } }
}

/** A few little dots that fly out from the screen when an answer lands. */
private fun DrawScope.burst(age: Float, p: CalcPalette) {
    if (age >= 1f) return
    val s = size.minDimension
    val from = Offset(s * .5f, s * (CalcScreen.TOP + CalcScreen.BOTTOM) / 2f)
    val colours = listOf(Color.White, p.signUnder, Color(0xFFFFE08A), CalcPalette.cream)
    for (i in 0 until 8) {
        val turn = (i * 360f / 8f - 70f) * PI.toFloat() / 180f
        val out = s * (.14f + .16f * (1f - (1f - age) * (1f - age)))
        val at = from + Offset(cos(turn) * out * 1.3f, sin(turn) * out * .55f)
        drawCircle(colours[i % colours.size].copy(alpha = 1f - age), s * .013f * (1f - age * .5f), at)
    }
}
