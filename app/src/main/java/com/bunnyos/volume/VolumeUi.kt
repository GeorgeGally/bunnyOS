package com.bunnyos.volume

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bunnyos.Accent
import com.bunnyos.pages.PageContext
import kotlinx.coroutines.delay

private val off = Color(0xFF3A3532)

/** A speaker with [level] of five chunky bars lit, drawn in the box at [o] of size [sz]; no numbers. */
private fun DrawScope.speakerBars(level: Int, lit: Color, dim: Color, o: Offset = Offset.Zero, sz: Size = size) {
    val w = sz.width; val h = sz.height
    fun p(x: Float, y: Float) = Offset(o.x + w * x, o.y + h * y)
    val body = Path().apply {
        moveTo(p(.02f, .38f).x, p(.02f, .38f).y); lineTo(p(.13f, .38f).x, p(.13f, .38f).y); lineTo(p(.25f, .26f).x, p(.25f, .26f).y)
        lineTo(p(.25f, .74f).x, p(.25f, .74f).y); lineTo(p(.13f, .62f).x, p(.13f, .62f).y); lineTo(p(.02f, .62f).x, p(.02f, .62f).y); close()
    }
    drawPath(body, lit)
    val barW = w * .1f; val gap = w * .042f; val x0 = w * .36f
    for (i in 0 until VolumeLogic.STEPS) {
        val bh = h * (.2f + .14f * i)
        drawRoundRect(if (i < level) lit else dim, Offset(o.x + x0 + i * (barW + gap), o.y + (h - bh) / 2f), Size(barW, bh), CornerRadius(barW / 2f))
    }
}

/** The small friendly indicator: shown for [Volume.SHOW_MS] after every change, then gone. */
@Composable
fun VolumeIndicator() {
    val stamp = Volume.shown
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(stamp) {
        if (stamp == 0L) return@LaunchedEffect
        visible = true; delay(Volume.SHOW_MS); visible = false
    }
    val alpha by animateFloatAsState(if (visible) 1f else 0f, label = "VolumeShow")
    if (alpha <= .01f || Volume.onPage) return
    val level = Volume.level
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val s = if (maxWidth < maxHeight) maxWidth else maxHeight
        val w = s * .5f; val h = s * .26f
        Canvas(
            Modifier.size(w, h).offset((maxWidth - w) / 2, (maxHeight - s) / 2 + s * .1f)
                .semantics { contentDescription = "Volume" }
        ) {
            drawRoundRect(Color(0xF01E1B19).copy(alpha = .94f * alpha), Offset.Zero, size, CornerRadius(size.height / 2f))
            val padX = size.width * .12f; val padY = size.height * .2f
            speakerBars(level, Color.White.copy(alpha = alpha), Color(0xFF6A625C).copy(alpha = alpha),
                Offset(padX, padY), Size(size.width - 2 * padX, size.height - 2 * padY))
        }
    }
}

@Composable
private fun RoundButton(size: Dp, label: String, enabled: Boolean, onClick: () -> Unit, plus: Boolean) {
    val touch = remember { MutableInteractionSource() }
    val down by touch.collectIsPressedAsState()
    val scale by animateFloatAsState(if (down) .9f else 1f, label = "VolumePress")
    Canvas(
        Modifier.size(size)
            .semantics { contentDescription = label }
            .clickable(touch, null, enabled = enabled, role = Role.Button, onClick = onClick)
    ) {
        val r = size.toPx() / 2f * scale
        drawCircle(if (enabled) Color(Accent.base) else off, r)
        val on = if (enabled) Color(Accent.onBase) else Color(0xFF6A625C)
        val a = r * .46f; val w = r * .2f
        drawLine(on, center - Offset(a, 0f), center + Offset(a, 0f), w, StrokeCap.Round)
        if (plus) drawLine(on, center - Offset(0f, a), center + Offset(0f, a), w, StrokeCap.Round)
    }
}

/** Big minus and plus under a speaker with five bars. The crown works here too. */
@Composable
fun VolumePage(ctx: PageContext) {
    val level = Volume.level
    DisposableEffect(ctx.active) { Volume.onPage = ctx.active; onDispose { Volume.onPage = false } }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val s = if (maxWidth < maxHeight) maxWidth else maxHeight
        val iconW = s * .56f; val iconH = s * .3f
        Canvas(
            Modifier.size(iconW, iconH).offset((maxWidth - iconW) / 2, (maxHeight - s) / 2 + s * .2f)
                .semantics { contentDescription = "Volume" }
        ) { speakerBars(level, Color.White, Color(0xFF4A4440)) }
        val b = s * .27f
        val y = (maxHeight - s) / 2 + s * .6f
        val gap = s * .08f
        Box2(b, (maxWidth / 2) - gap / 2 - b, y) { RoundButton(b, "Quieter", level > VolumeLogic.MIN_LEVEL, { Volume.step(-1, test = true) }, plus = false) }
        Box2(b, (maxWidth / 2) + gap / 2, y) { RoundButton(b, "Louder", level < VolumeLogic.STEPS, { Volume.step(1, test = true) }, plus = true) }
    }
}

@Composable
private fun Box2(size: Dp, x: Dp, y: Dp, content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.Box(Modifier.offset(x, y).size(size)) { content() }
}
