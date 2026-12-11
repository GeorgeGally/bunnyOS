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
    Canvas(modifier.fillMaxSize().semantics { contentDescription = "Five silver balls rolling in an orange circular groove." }) {
        val unit = size.minDimension
        val ring = unit * 0.381f
        val ball = unit * 0.057f
        val light = center + Offset(-unit * 0.35f, -unit * 0.4f)
        drawRect(Brush.linearGradient(listOf(Color(0xFFFF962C), Color(0xFFED6A00), Color(0xFFC64A00)), Offset.Zero, Offset(size.width, size.height)))
        drawCircle(Brush.radialGradient(listOf(Color(0xFF8D3100), Color(0xFFB74900), Color(0xFFFC8B1B)), center, unit * 0.468f), unit * 0.468f, center + Offset(0f, unit * 0.008f))
        drawCircle(
            Brush.linearGradient(listOf(Color(0xFF6A2500), Color(0xFFA34100), Color(0xFFFFA03B)), light, center + Offset(unit * 0.35f, unit * 0.42f)),
            ring, style = Stroke(unit * 0.147f)
        )
        drawCircle(Color(0xFFFFB04E).copy(alpha = 0.5f), unit * 0.457f, style = Stroke(unit * 0.0025f))
        drawCircle(Color(0xFF9A3500).copy(alpha = 0.65f), unit * 0.306f, center + Offset(0f, unit * 0.009f))
        drawCircle(
            Brush.radialGradient(listOf(Color(0xFFFF9022), Color(0xFFE56800), Color(0xFFCB5000)), light, unit * 0.8f),
            unit * 0.305f
        )
        drawCircle(Color(0xFFFFAA3F).copy(alpha = 0.45f), unit * 0.305f, style = Stroke(unit * 0.002f))

        balls.forEach { angle ->
            val point = center + Offset(cos(angle).toFloat() * ring, sin(angle).toFloat() * ring)
            val shadow = point + Offset(ball * 0.32f, ball * 0.48f)
            drawCircle(Brush.radialGradient(listOf(Color(0xFF3D1600).copy(alpha = 0.65f), Color.Transparent), shadow, ball * 1.6f), ball * 1.6f, shadow)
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
