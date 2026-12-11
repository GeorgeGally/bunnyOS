package com.bunnyos.alarms

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate

internal val cream = Color(0xFFF2ECE1)
internal val orange = Color(0xFFFF5A1F)
internal val muted = Color(0xFFB4AB9D)
internal val charcoal = Color(0xFF24211E)

@Composable
internal fun AlarmCharacter(sound: AlarmSound, playing: Boolean, modifier: Modifier = Modifier) {
    val bounce = remember { Animatable(0f) }
    LaunchedEffect(playing) {
        if (playing) while (true) {
            bounce.animateTo(1f, tween(200))
            bounce.animateTo(0f, tween(340))
        } else bounce.snapTo(0f)
    }
    Canvas(modifier) {
        scale(size.minDimension / 100f, pivot = Offset.Zero) {
            translate(top = -bounce.value * 5f) {
                when (sound) {
                    AlarmSound.BUNNY -> {
                        rotate(-9f, Offset(35f, 38f)) { drawOval(cream, Offset(26f, 3f), Size(18f, 46f)) }
                        rotate(9f, Offset(65f, 38f)) { drawOval(cream, Offset(56f, 3f), Size(18f, 46f)) }
                        drawOval(orange, Offset(32f, 12f), Size(6f, 24f))
                        drawOval(orange, Offset(62f, 12f), Size(6f, 24f))
                        drawOval(cream, Offset(15f, 32f), Size(70f, 59f))
                        drawCircle(Color.Black, 4f, Offset(36f, 57f))
                        drawCircle(Color.Black, 4f, Offset(64f, 57f))
                        drawCircle(orange.copy(alpha = .55f), 5f, Offset(27f, 69f))
                        drawCircle(orange.copy(alpha = .55f), 5f, Offset(73f, 69f))
                        drawOval(Color.Black, Offset(45f, 67f), Size(10f, if (playing) 12f else 6f))
                        drawOval(cream, Offset(22f, 85f), Size(20f, 10f))
                        drawOval(cream, Offset(58f, 85f), Size(20f, 10f))
                    }
                    AlarmSound.ROOSTER -> {
                        rotate(-20f, Offset(35f, 65f)) {
                            drawOval(orange, Offset(8f, 32f), Size(15f, 44f))
                            drawOval(cream, Offset(18f, 24f), Size(15f, 50f))
                        }
                        drawOval(cream, Offset(25f, 39f), Size(53f, 43f))
                        drawCircle(cream, 19f, Offset(64f, 36f))
                        listOf(Offset(51f, 18f), Offset(61f, 12f), Offset(72f, 17f)).forEach { drawCircle(orange, 7f, it) }
                        drawOval(orange, Offset(71f, 42f), Size(10f, 18f))
                        drawPath(Path().apply { moveTo(80f, 32f); lineTo(97f, 39f); lineTo(80f, 44f); close() }, orange)
                        drawCircle(Color.Black, 3.5f, Offset(69f, 32f))
                        drawArc(orange, 20f, 130f, false, Offset(37f, 49f), Size(28f, 22f), style = Stroke(3f, cap = StrokeCap.Round))
                        for (x in listOf(43f, 64f)) {
                            drawLine(orange, Offset(x, 79f), Offset(x, 92f), 4f, StrokeCap.Round)
                            drawLine(orange, Offset(x - 6, 94f), Offset(x + 5, 94f), 4f, StrokeCap.Round)
                        }
                    }
                    AlarmSound.TRUMPET -> {
                        rotate(-10f + bounce.value * 6f, Offset(50f, 50f)) {
                            drawPath(Path().apply { moveTo(62f, 40f); lineTo(89f, 23f); lineTo(89f, 74f); lineTo(62f, 57f); close() }, orange)
                            drawRoundRect(cream, Offset(12f, 41f), Size(53f, 14f), androidx.compose.ui.geometry.CornerRadius(5f))
                            drawRoundRect(cream, Offset(24f, 48f), Size(40f, 29f), androidx.compose.ui.geometry.CornerRadius(12f), style = Stroke(7f))
                            drawLine(cream, Offset(7f, 39f), Offset(7f, 57f), 5f, StrokeCap.Round)
                            for (x in listOf(30f, 41f, 52f)) {
                                drawLine(orange, Offset(x, 31f), Offset(x, 48f), 4f, StrokeCap.Round)
                                drawLine(cream, Offset(x - 3, 30f), Offset(x + 3, 30f), 4f, StrokeCap.Round)
                            }
                            drawOval(charcoal, Offset(85f, 25f), Size(9f, 47f))
                            drawCircle(Color.Black, 2f, Offset(73f, 44f))
                            drawCircle(Color.Black, 2f, Offset(80f, 44f))
                        }
                        if (playing) drawCircle(cream, 3f, Offset(95f, 13f))
                    }
                }
            }
        }
    }
}
