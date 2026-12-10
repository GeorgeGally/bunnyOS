package com.bunnyos.pages

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val Light = Color(0xFFFFF6EA)

@Composable
private fun rememberClock(active: Boolean): Float {
    var t by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        var last = 0L
        while (true) withFrameNanos { now ->
            if (last != 0L) t += (now - last) / 1e9f
            last = now
        }
    }
    return t
}

/** Stand-in until the weather module lands: a sun peeking over a soft cloud. */
@Composable
fun WeatherPlaceholder(ctx: PageContext) {
    val t = rememberClock(ctx.active)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Canvas(Modifier.fillMaxSize()) {
            val u = size.minDimension / 60f
            val c = Offset(size.width / 2f + 4f * u, size.height / 2f - 4f * u)
            rotate(t * 8f, c) {
                for (i in 0 until 8) {
                    val a = i * (PI / 4).toFloat()
                    drawLine(
                        Light.copy(alpha = 0.9f),
                        Offset(c.x + cos(a) * 9.5f * u, c.y + sin(a) * 9.5f * u),
                        Offset(c.x + cos(a) * 12f * u, c.y + sin(a) * 12f * u),
                        strokeWidth = 1.5f * u, cap = StrokeCap.Round
                    )
                }
            }
            drawCircle(Light, 6.5f * u, c)
            val cloudY = size.height / 2f + 5f * u + sin(t * 1.2f) * 0.6f * u
            val cx = size.width / 2f - 3f * u
            drawCircle(Color.Black, 9f * u, Offset(cx + 1f * u, cloudY - 3.5f * u))
            drawRoundRect(Color.Black, Offset(cx - 13f * u, cloudY - 5.5f * u), Size(26f * u, 12f * u), CornerRadius(6f * u))
            drawRoundRect(Light, Offset(cx - 11.5f * u, cloudY - 1f * u), Size(23f * u, 8f * u), CornerRadius(4f * u))
            drawCircle(Light, 5.5f * u, Offset(cx - 3f * u, cloudY - 1.2f * u))
            drawCircle(Light, 7f * u, Offset(cx + 3.5f * u, cloudY - 2.5f * u))
        }
    }
}
