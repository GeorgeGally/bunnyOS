package com.bunnyos.face

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import com.bunnyos.alarms.PageSplash
import com.bunnyos.alarms.SPLASH_ACT
import com.bunnyos.alarms.SPLASH_PACE
import com.bunnyos.alarms.brass
import com.bunnyos.alarms.brassDeep
import com.bunnyos.alarms.brassLit
import com.bunnyos.alarms.heroInk
import com.bunnyos.alarms.heroTime
import com.bunnyos.alarms.mix
import com.bunnyos.alarms.steel
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The timer's and the stopwatch's splash: the same one as the alarms'. It slides in with its face of
 * the clock stack, stays until it is tapped, and is back on the next visit. Turning the crown or swiping still moves on.
 *
 * @param settled the clock is the page being looked at
 * @param here its face is the one asked for
 * @param weight how present that face is in the stack, 0..1
 * @param offset how far that face is from its place, in faces
 * @param idle nothing is being timed; a clock under way is never covered
 */
@Composable
internal fun TimeSplash(
    title: String, settled: Boolean, here: Boolean, weight: Float, offset: Float, idle: Boolean,
    veil: (Boolean) -> Unit,
    hero: @Composable (Modifier, running: Boolean) -> Unit,
) {
    var done by remember { mutableStateOf(false) }
    val active = settled && here
    // nothing under way: wait for the tap. A clock already going is never covered
    LaunchedEffect(active, idle) { if (active && !idle) done = true }
    // put back only once the face is out of sight, so leaving does not flash it
    val gone = !settled || (!here && weight <= 0.01f)
    LaunchedEffect(gone) { if (gone) done = false }
    // while the splash is still to come, the face under it is not drawn: it slides in as the splash, digits never first
    val covering = !done && idle
    androidx.compose.runtime.SideEffect { veil(covering) }
    if (done || !idle || weight <= 0.01f) return
    Box(
        Modifier.fillMaxSize().graphicsLayer {
            alpha = weight
            translationY = offset * size.height * 0.16f
        }
    ) {
        PageSplash(title, onSkip = { done = true }) { hero(it, active) }
    }
}

private val shadow = Color(0xFF352A24).copy(alpha = .13f)
private val faceLit = Color(0xFFFFFDFA)
private val faceMid = Color(0xFFFFF1EA)
private val faceDeep = Color(0xFFF0D9D1)

/** A pocket stopwatch in the Friend's candy, the alarm clock's sibling: its crown clicks and the hand sweeps round. */
@Composable
internal fun StopwatchHero(modifier: Modifier = Modifier, running: Boolean) {
    val body = com.bunnyos.Ground.candyColor
    val time by heroTime(running, SPLASH_ACT, SPLASH_PACE)
    Canvas(modifier) {
        val s = size.minDimension
        val cx = size.width / 2f
        val cy = size.height * .57f
        val r = s * .36f
        // the crown goes down as the hand sets off
        val click = if (time < .24f) sin(time / .24f * PI.toFloat()) else 0f
        drawOval(shadow, Offset(cx - r, cy + r * 1.02f), Size(r * 2f, r * .2f))
        // two side buttons, then the crown on its stem
        for (side in listOf(-1f, 1f)) rotate(side * 42f, Offset(cx, cy)) {
            drawRoundRect(steel, Offset(cx - r * .07f, cy - r * 1.14f), Size(r * .14f, r * .2f))
            drawRoundRect(Brush.horizontalGradient(listOf(brassLit, brass, brassDeep), cx - r * .17f, cx + r * .17f),
                Offset(cx - r * .17f, cy - r * 1.27f), Size(r * .34f, r * .19f), CornerRadius(r * .08f))
        }
        val top = cy - r * 1.48f + click * r * .09f
        drawRect(Brush.horizontalGradient(listOf(steel.mix(Color.White, .35f), steel), cx - r * .12f, cx + r * .12f),
            Offset(cx - r * .12f, top + r * .2f), Size(r * .24f, r * .4f))
        drawRoundRect(Brush.horizontalGradient(listOf(brassLit, brass, brassDeep), cx - r * .29f, cx + r * .29f),
            Offset(cx - r * .29f, top), Size(r * .58f, r * .3f), CornerRadius(r * .11f))
        // case: depth, then lit front
        drawCircle(body.mix(Color.Black, .32f), r, Offset(cx + r * .035f, cy + r * .06f))
        drawCircle(Brush.radialGradient(listOf(body.mix(Color.White, .35f), body, body.mix(Color.Black, .22f)),
            Offset(cx - r * .4f, cy - r * .5f), r * 1.7f), r, Offset(cx, cy))
        drawArc(Color.White.copy(alpha = .45f), 200f, 60f, false, Offset(cx - r * .93f, cy - r * .93f),
            Size(r * 1.86f, r * 1.86f), style = Stroke(r * .07f, cap = StrokeCap.Round))
        val fr = r * .8f
        drawCircle(body.mix(Color.Black, .25f), fr + r * .03f, Offset(cx, cy + r * .015f))
        drawCircle(Brush.radialGradient(listOf(faceLit, faceMid, faceDeep), Offset(cx - fr * .3f, cy - fr * .4f), fr * 1.7f), fr, Offset(cx, cy))
        // the time swept so far, then the marks and the one hand over it
        val turn = sweep(time)
        drawArc(body.copy(alpha = .28f), -90f, turn * 360f, true, Offset(cx - fr * .64f, cy - fr * .64f), Size(fr * 1.28f, fr * 1.28f))
        for (i in 0 until 12) {
            val a = i * PI.toFloat() / 6f
            val major = i % 3 == 0
            val from = fr * if (major) .72f else .8f
            drawLine(heroInk, Offset(cx + sin(a) * from, cy - cos(a) * from), Offset(cx + sin(a) * fr * .9f, cy - cos(a) * fr * .9f),
                r * if (major) .075f else .045f, StrokeCap.Round)
        }
        val a = turn * 2f * PI.toFloat()
        drawLine(heroInk, Offset(cx - sin(a) * fr * .18f, cy + cos(a) * fr * .18f), Offset(cx + sin(a) * fr * .66f, cy - cos(a) * fr * .66f),
            r * .085f, StrokeCap.Round)
        drawCircle(body, r * .11f, Offset(cx, cy))
        drawCircle(Color.White.copy(alpha = .6f), r * .035f, Offset(cx - r * .03f, cy - r * .035f))
    }
}

/** Most of one turn over the splash: off quickly, then easing. It rests at ten past, so the still icon reads too. */
private fun sweep(time: Float): Float {
    val t = (time / SPLASH_ACT).coerceIn(0f, 1f)
    return .12f + .76f * (1f - (1f - t) * (1f - t))
}

/** An hourglass in the Friend's candy for the timer: the sand runs down while it is looked at. */
@Composable
internal fun HourglassHero(modifier: Modifier = Modifier, running: Boolean) {
    val body = com.bunnyos.Ground.candyColor
    val time by heroTime(running, SPLASH_ACT, SPLASH_PACE)
    Canvas(modifier) {
        val s = size.minDimension
        val cx = size.width / 2f
        val cy = size.height * .52f
        val h = s * .36f     // centre to the inside of a cap
        val w = s * .245f    // half width of the glass
        val neck = s * .028f
        val cap = s * .095f
        drawOval(shadow, Offset(cx - w * 1.4f, cy + h + cap * .75f), Size(w * 2.8f, s * .07f))
        // both bulbs in one outline
        val glass = Path().apply {
            moveTo(cx - w, cy - h)
            lineTo(cx + w, cy - h)
            cubicTo(cx + w, cy - h * .36f, cx + neck, cy - h * .3f, cx + neck, cy)
            cubicTo(cx + neck, cy + h * .3f, cx + w, cy + h * .36f, cx + w, cy + h)
            lineTo(cx - w, cy + h)
            cubicTo(cx - w, cy + h * .36f, cx - neck, cy + h * .3f, cx - neck, cy)
            cubicTo(cx - neck, cy - h * .3f, cx - w, cy - h * .36f, cx - w, cy - h)
            close()
        }
        drawPath(glass, Brush.linearGradient(listOf(faceLit, faceMid, faceDeep), Offset(cx - w, cy - h), Offset(cx + w, cy + h)))
        clipPath(glass) {
            val t = (time / SPLASH_ACT).coerceIn(0f, 1f)
            val sand = Brush.horizontalGradient(listOf(brassLit, brass, brassDeep), cx - w, cx + w)
            // what is left above, dipping in the middle
            val level = cy - h * (.72f - .3f * t)
            drawPath(Path().apply {
                moveTo(cx - w, level); quadraticTo(cx, level + h * .2f * t, cx + w, level)
                lineTo(cx + w, cy); lineTo(cx - w, cy); close()
            }, sand)
            drawRect(brass, Offset(cx - neck * .5f, cy - h * .05f), Size(neck, h))
            // the heap below
            val heap = cy + h * (.82f - .36f * t)
            drawPath(Path().apply {
                moveTo(cx - w, heap + h * .3f); quadraticTo(cx, heap - h * .3f, cx + w, heap + h * .3f)
                lineTo(cx + w, cy + h); lineTo(cx - w, cy + h); close()
            }, sand)
        }
        drawPath(glass, steel.copy(alpha = .55f), style = Stroke(s * .016f, join = StrokeJoin.Round))
        drawLine(Color.White.copy(alpha = .8f), Offset(cx - w * .72f, cy - h * .84f), Offset(cx - w * .66f, cy - h * .6f), s * .024f, StrokeCap.Round)
        plate(cx, cy - h - cap * .55f, w * 1.28f, cap, body)
        plate(cx, cy + h + cap * .55f, w * 1.28f, cap, body)
    }
}

/** One end of the hourglass: a rounded bar with the same depth and shine as the alarm clock's case. */
private fun DrawScope.plate(cx: Float, cy: Float, half: Float, height: Float, body: Color) {
    val at = Offset(cx - half, cy - height / 2f)
    val bar = Size(half * 2f, height)
    val round = CornerRadius(height / 2f)
    drawRoundRect(body.mix(Color.Black, .32f), at + Offset(height * .06f, height * .16f), bar, round)
    drawRoundRect(Brush.linearGradient(listOf(body.mix(Color.White, .35f), body, body.mix(Color.Black, .22f)), at, at + Offset(bar.width, bar.height)),
        at, bar, round)
    drawLine(Color.White.copy(alpha = .45f), at + Offset(height * .6f, height * .28f), at + Offset(half * .8f, height * .28f), height * .12f, StrokeCap.Round)
}
