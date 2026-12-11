package com.bunnyos.alarms

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bunnyos.face.ClockDial
import com.bunnyos.face.ClockPalette
import com.bunnyos.face.Glyphs
import com.bunnyos.music.MusicType

internal val LocalAlarmDiameter = staticCompositionLocalOf { 450f }

internal val alarmInk = Color(ClockPalette.INK)

@Composable
internal fun AlarmPlate(modifier: Modifier = Modifier) {
    val dial = remember { ClockDial() }
    Canvas(modifier) { drawIntoCanvas { dial.drawDial(it.nativeCanvas, size.minDimension, 0f, 0f) } }
}

@Composable
internal fun AlarmText(
    text: String, size: Int = 13, color: Color = alarmInk, modifier: Modifier = Modifier,
    align: TextAlign = TextAlign.Center
) {
    val context = LocalContext.current
    MusicType.load(context)
    val density = LocalDensity.current
    val pixels = with(density) { size.sp.toPx() }
    val naturalWidth = MusicType.width(text, pixels)
    val width = with(density) { (naturalWidth + 4.dp.toPx()).toDp() }
    val height = with(density) { (pixels * 1.65f).toDp() }
    val tone = when (color) {
        Color.White -> MusicType.Tone.WHITE
        else -> if (color.copy(alpha = 1f) == muted) MusicType.Tone.SOFT else MusicType.Tone.INK
    }
    Canvas(modifier.width(width).height(height).semantics { contentDescription = text }) {
        val fitted = pixels * minOf(1f, (this.size.width - 2.dp.toPx()).coerceAtLeast(1f) / naturalWidth.coerceAtLeast(1f))
        val x = when (align) {
            TextAlign.Start -> MusicType.width(text, fitted) / 2f + 1.dp.toPx()
            TextAlign.End -> this.size.width - MusicType.width(text, fitted) / 2f - 1.dp.toPx()
            else -> this.size.width / 2f
        }
        drawIntoCanvas { MusicType.draw(it.nativeCanvas, text, x, this.size.height / 2f, fitted, tone, color.alpha) }
    }
}

@Composable
internal fun AlarmDigits(text: String, modifier: Modifier = Modifier, selected: Boolean = false) {
    val dial = remember { ClockDial() }
    val reference = LocalAlarmDiameter.current
    Canvas(modifier.semantics { contentDescription = text }) {
        val glyphWidth = Glyphs.width(text, ClockDial.DIGIT_GAP, tabular = true)
        val height = minOf(size.height * .66f, size.width * .88f * 10f / (glyphWidth + 3f))
        val factor = height / (reference / 2f * ClockDial.DIGIT_H)
        drawIntoCanvas {
            dial.drawPuffyText(it.nativeCanvas, reference, text, size.width / 2f, size.height / 2f,
                factor, 1f, orange = selected)
        }
    }
}

@Composable
internal fun MouldedSurface(primary: Boolean, modifier: Modifier = Modifier, round: Boolean = false) {
    val dial = remember { ClockDial() }
    val reference = LocalAlarmDiameter.current
    val fill = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    val stroke = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { strokeCap = android.graphics.Paint.Cap.ROUND } }
    Canvas(modifier) {
        drawIntoCanvas {
            val canvas = it.nativeCanvas
            if (round) {
                dial.drawButton(canvas, reference, center.x, center.y, size.minDimension * .41f,
                    primary, -1, 1f)
            } else {
                val hw = size.width * .43f
                val hh = size.height * .35f
                val lit = if (primary) ClockPalette.ORANGE_LIT else ClockPalette.DIAL_LIT
                val body = if (primary) ClockPalette.ORANGE else ClockPalette.DIAL
                val shade = if (primary) ClockPalette.ORANGE_SHADE else ClockPalette.DIAL_SHADE
                canvas.save()
                canvas.translate(center.x, center.y)
                fill.shader = null
                fill.color = android.graphics.Color.BLACK
                fill.alpha = 68
                fill.maskFilter = android.graphics.BlurMaskFilter(hh * .23f, android.graphics.BlurMaskFilter.Blur.NORMAL)
                canvas.drawRoundRect(-hw + 1.dp.toPx(), -hh + 3.dp.toPx(), hw + 1.dp.toPx(), hh + 3.dp.toPx(), hh, hh, fill)
                fill.maskFilter = null
                fill.shader = android.graphics.RadialGradient(-hw * .4f, -hh * .9f, hw * 1.6f,
                    intArrayOf(lit, body, shade), floatArrayOf(0f, .45f, 1f), android.graphics.Shader.TileMode.CLAMP)
                fill.alpha = 255
                canvas.drawRoundRect(-hw, -hh, hw, hh, hh, hh, fill)
                fill.shader = null
                stroke.color = android.graphics.Color.WHITE
                stroke.alpha = 140
                stroke.strokeWidth = hh * .12f
                stroke.maskFilter = android.graphics.BlurMaskFilter(hh * .08f, android.graphics.BlurMaskFilter.Blur.NORMAL)
                canvas.drawLine(-hw + hh * .9f, -hh * .66f, hw * .1f, -hh * .66f, stroke)
                stroke.maskFilter = null
                canvas.restore()
            }
        }
    }
}

@Composable
internal fun MouldedPress(
    label: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val amount by animateFloatAsState(if (pressed) .94f else 1f,
        spring(dampingRatio = .42f, stiffness = 420f), label = "alarm-button")
    Box(modifier.clickable(interactionSource = interactions, indication = null, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label }, contentAlignment = androidx.compose.ui.Alignment.Center) {
        Box(Modifier.fillMaxSize().scale(amount), contentAlignment = androidx.compose.ui.Alignment.Center, content = content)
    }
}

@Composable
internal fun AlarmChoice(label: String, caption: String, compact: Boolean, onClick: () -> Unit, icon: @Composable () -> Unit) {
    MouldedPress(label, onClick, Modifier.width(68.dp).height(if (compact) 50.dp else 64.dp)) {
        Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
            Box(Modifier.size(if (compact) 34.dp else 44.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                MouldedSurface(false, Modifier.fillMaxSize(), round = true)
                icon()
            }
            AlarmText(caption, 10)
        }
    }
}

@Composable
internal fun RepeatStamp(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(w * .075f)
        drawRoundRect(alarmInk, androidx.compose.ui.geometry.Offset(w * .16f, w * .20f),
            androidx.compose.ui.geometry.Size(w * .68f, w * .66f), androidx.compose.ui.geometry.CornerRadius(w * .1f), style = stroke)
        drawLine(orange, androidx.compose.ui.geometry.Offset(w * .22f, w * .40f),
            androidx.compose.ui.geometry.Offset(w * .78f, w * .40f), w * .08f, androidx.compose.ui.graphics.StrokeCap.Round)
        for (x in listOf(.34f, .66f)) drawLine(alarmInk, androidx.compose.ui.geometry.Offset(w * x, w * .12f),
            androidx.compose.ui.geometry.Offset(w * x, w * .29f), w * .08f, androidx.compose.ui.graphics.StrokeCap.Round)
        for (x in listOf(.36f, .62f)) drawCircle(alarmInk, w * .045f, androidx.compose.ui.geometry.Offset(w * x, w * .62f))
    }
}
