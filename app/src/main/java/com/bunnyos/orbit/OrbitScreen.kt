package com.bunnyos.orbit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun OrbitScreen(active: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val sensors = remember(context) { OrbitSensors(context) { context.display?.rotation ?: 0 } }
    val physics = remember { OrbitPhysics() }
    var balls by remember { mutableStateOf(physics.angles) }
    DisposableEffect(sensors, active) {
        if (active) sensors.start()
        onDispose { sensors.stop() }
    }
    LaunchedEffect(active, sensors) {
        if (!active) return@LaunchedEffect
        var previous = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                physics.advance((now - previous) / 1_000_000_000.0, sensors.gravity.x.toDouble(), sensors.gravity.y.toDouble())
                previous = now
                balls = physics.angles
            }
        }
    }
    OrbitTrack(balls, modifier)
}

@Composable
private fun OrbitTrack(balls: List<Double>, modifier: Modifier) {
    Canvas(modifier.fillMaxSize().semantics { contentDescription = "Five silver balls rolling in a circular groove." }) {
        val unit = size.minDimension
        val ring = unit * 0.381f
        val ball = unit * 0.057f
        val light = center + Offset(-unit * 0.35f, -unit * 0.4f)
        // the dish is moulded from the system colour; depth comes from shade and a little black, never a brown
        val g = com.bunnyos.Accent.tints(com.bunnyos.Ground.colour)
        val lit = Color(g.lit); val base = Color(g.base); val shade = Color(g.shade); val deep = Color(g.pressed)
        drawRect(Brush.linearGradient(listOf(lit, base, shade), Offset.Zero, Offset(size.width, size.height)))
        drawCircle(Brush.radialGradient(listOf(deep, shade, lit), center, unit * 0.468f), unit * 0.468f, center + Offset(0f, unit * 0.008f))
        drawCircle(
            Brush.linearGradient(listOf(deep, shade, lit), light, center + Offset(unit * 0.35f, unit * 0.42f)),
            ring, style = Stroke(unit * 0.147f)
        )
        drawCircle(Color.Black.copy(alpha = 0.12f), ring, style = Stroke(unit * 0.147f))
        drawCircle(lit.copy(alpha = 0.5f), unit * 0.457f, style = Stroke(unit * 0.0025f))
        drawCircle(Color.Black.copy(alpha = 0.22f), unit * 0.306f, center + Offset(0f, unit * 0.009f))
        drawCircle(
            Brush.radialGradient(listOf(lit, base, shade), light, unit * 0.8f),
            unit * 0.305f
        )
        drawCircle(lit.copy(alpha = 0.45f), unit * 0.305f, style = Stroke(unit * 0.002f))

        balls.forEach { angle ->
            val point = center + Offset(cos(angle).toFloat() * ring, sin(angle).toFloat() * ring)
            val shadow = point + Offset(ball * 0.32f, ball * 0.48f)
            drawCircle(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent), shadow, ball * 1.6f), ball * 1.6f, shadow)
            drawCircle(
                Brush.radialGradient(
                    listOf(Color(0xFFF4F9EC), Color(0xFFD2E2DE), Color(0xFF91B0B8), Color(0xFF4E6B7D)),
                    point + Offset(-ball * 0.36f, -ball * 0.43f), ball * 1.65f
                ), ball, point
            )
            drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.55f), Color.Transparent), point + Offset(-ball * 0.36f, -ball * 0.43f), ball * 0.45f), ball * 0.45f, point + Offset(-ball * 0.36f, -ball * 0.43f))
        }
    }
}
