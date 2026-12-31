package com.bunnyos.alarms

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import kotlin.math.*

internal val brassLit = Color(0xFFFFE27A)
internal val brass = Color(0xFFFFC93C)
internal val brassDeep = Color(0xFFD9961A)
internal val steel = Color(0xFF8E7C78)
internal val heroInk = Color(0xFF3A2A2C)

internal fun Color.mix(other: Color, k: Float) = Color(
    red + (other.red - red) * k, green + (other.green - green) * k, blue + (other.blue - blue) * k, 1f)

/** One bell: a smooth dome tipped outward by [tilt], with a knob on top. */
private fun DrawScope.bell(cx: Float, cy: Float, r: Float, tilt: Float) {
    rotate(tilt, Offset(cx, cy + r * .9f)) {
        val dome = Path().apply {
            moveTo(cx - r, cy + r * .55f)
            cubicTo(cx - r, cy - r * .55f, cx - r * .5f, cy - r * .95f, cx, cy - r * .95f)
            cubicTo(cx + r * .5f, cy - r * .95f, cx + r, cy - r * .55f, cx + r, cy + r * .55f)
            close()
        }
        drawPath(dome, Brush.radialGradient(listOf(brassLit, brass, brassDeep),
            Offset(cx - r * .35f, cy - r * .5f), r * 1.9f))
        drawRoundRect(brassDeep, Offset(cx - r * 1.08f, cy + r * .42f), Size(r * 2.16f, r * .2f),
            androidx.compose.ui.geometry.CornerRadius(r * .1f))
        drawArc(Color.White.copy(alpha = .55f), 200f, 50f, false, Offset(cx - r * .72f, cy - r * .7f),
            Size(r * 1.44f, r * 1.44f), style = Stroke(r * .12f, cap = StrokeCap.Round))
        drawCircle(steel, r * .16f, Offset(cx, cy - r * 1.02f))
    }
}

/**
 * Seconds since [running] turned true, for an icon's own little motion; 0 while it rests. [pace] of them go by in each
 * real second (a splash plays at [SPLASH_PACE]), and it stops at [until] of them.
 */
@Composable
internal fun heroTime(running: Boolean, until: Float = Float.POSITIVE_INFINITY, pace: Float = 1f): State<Float> {
    val time = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(running) {
        time.floatValue = 0f
        if (!running) return@LaunchedEffect
        val start = withFrameNanos { it }
        // a splash that waits for a tap plays its little act once, then rests and asks for no more frames
        do {
            val t = (withFrameNanos { it } - start) / 1_000_000_000f * pace
            time.floatValue = minOf(t, until)
        } while (t < until)
    }
    return time
}

/** An old twin-bell alarm clock, drawn as smooth clay-like vectors at any size; [ringing] gives the gentle ring-shake. */
@Composable
internal fun AlarmClockHero(modifier: Modifier = Modifier, ringing: Boolean = false, hour: Int = 7, minute: Int = 0, once: Boolean = false) {
    val body = orange
    val time by heroTime(ringing && LocalAlarmActive.current, if (once) SPLASH_ACT else Float.POSITIVE_INFINITY, if (once) SPLASH_PACE else 1f)
    Canvas(modifier) {
        val w = size.width; val h = size.height
        val s = minOf(w, h * 1.04f)
        val cx = w / 2f
        val r = s * .36f
        val cy = h * .56f
        // a burst of .7 s every 1.6 s
        val phase = time % 1.6f
        val burst = if (ringing && phase < .7f) sin(phase / .7f * PI.toFloat()) else 0f
        val wobble = sin(time * 2f * PI.toFloat() * 11f) * burst
        drawOval(Color(0xFF352A24).copy(alpha = .13f), Offset(cx - r * 1.0f, cy + r * 1.02f), Size(r * 2f, r * .2f))
        rotate(wobble * 4.5f, Offset(cx, cy + r)) {
            // feet
            for (side in listOf(-1f, 1f)) rotate(side * 24f, Offset(cx + side * r * .62f, cy + r * .9f)) {
                drawRoundRect(Brush.verticalGradient(listOf(steel.mix(Color.White, .3f), steel), cy + r * .8f, cy + r * 1.2f),
                    Offset(cx + side * r * .62f - r * .13f, cy + r * .78f), Size(r * .26f, r * .4f),
                    androidx.compose.ui.geometry.CornerRadius(r * .12f))
            }
            // bells and the striker between them
            bell(cx - r * .62f, cy - r * .95f, r * .4f, -26f)
            bell(cx + r * .62f, cy - r * .95f, r * .4f, 26f)
            val hx = cx + wobble * r * .2f
            drawLine(steel, Offset(cx, cy - r * .95f), Offset(hx, cy - r * 1.28f), r * .07f, StrokeCap.Round)
            drawCircle(Brush.radialGradient(listOf(brassLit, brassDeep), Offset(hx - r * .04f, cy - r * 1.34f), r * .2f),
                r * .12f, Offset(hx, cy - r * 1.3f))
            // case: depth, then lit face of the case
            drawCircle(body.mix(Color.Black, .32f), r, Offset(cx + r * .035f, cy + r * .06f))
            drawCircle(Brush.radialGradient(listOf(body.mix(Color.White, .35f), body, body.mix(Color.Black, .22f)),
                Offset(cx - r * .4f, cy - r * .5f), r * 1.7f), r, Offset(cx, cy))
            drawArc(Color.White.copy(alpha = .45f), 200f, 60f, false, Offset(cx - r * .93f, cy - r * .93f),
                Size(r * 1.86f, r * 1.86f), style = Stroke(r * .07f, cap = StrokeCap.Round))
            // face
            val fr = r * .8f
            drawCircle(body.mix(Color.Black, .25f), fr + r * .03f, Offset(cx, cy + r * .015f))
            drawCircle(Brush.radialGradient(listOf(Color(0xFFFFFDFA), Color(0xFFFFF1EA), Color(0xFFF0D9D1)),
                Offset(cx - fr * .3f, cy - fr * .4f), fr * 1.7f), fr, Offset(cx, cy))
            for (i in 0 until 12) {
                val a = i * PI.toFloat() / 6f
                val major = i % 3 == 0
                val from = fr * if (major) .72f else .8f
                drawLine(heroInk, Offset(cx + sin(a) * from, cy - cos(a) * from), Offset(cx + sin(a) * fr * .9f, cy - cos(a) * fr * .9f),
                    r * if (major) .075f else .045f, StrokeCap.Round)
            }
            fun hand(deg: Float, len: Float, width: Float) {
                val a = deg * PI.toFloat() / 180f
                drawLine(heroInk, Offset(cx, cy), Offset(cx + sin(a) * fr * len, cy - cos(a) * fr * len), width, StrokeCap.Round)
            }
            hand(((hour % 12) + minute / 60f) * 30f, .46f, r * .1f)
            hand(minute * 6f, .68f, r * .075f)
            drawCircle(body, r * .09f, Offset(cx, cy))
            drawCircle(Color.White.copy(alpha = .6f), r * .03f, Offset(cx - r * .025f, cy - r * .03f))
        }
    }
}
