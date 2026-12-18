package com.bunnyos.steps

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** A medal's metal: the same three tones wherever a badge is drawn, whatever the system colour. */
internal class Metal(val lit: Color, val base: Color, val deep: Color, val ink: Color)

internal val Badge.metal: Metal
    get() = when (this) {
        Badge.GOLD -> Metal(Color(0xFFFFEFA8), Color(0xFFF7BC2B), Color(0xFFC98510), Color(0xFF8F5600))
        Badge.SILVER -> Metal(Color(0xFFFFFFFF), Color(0xFFCBD3DD), Color(0xFF8B96A6), Color(0xFF596475))
        else -> Metal(Color(0xFFFFD0AA), Color(0xFFDD8E57), Color(0xFFA85C2C), Color(0xFF7A3D17))
    }

private fun star(cx: Float, cy: Float, r: Float, inner: Float = .5f) = Path().apply {
    for (i in 0 until 10) {
        val rr = if (i % 2 == 0) r else r * inner
        val a = -PI / 2 + i * PI / 5
        val x = cx + rr * cos(a).toFloat()
        val y = cy + rr * sin(a).toFloat()
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

/**
 * One badge as a small struck medal: a dark rim so it holds its edge on the pale dial, a lit face and a
 * star pressed into it. Gold has a scalloped edge, silver a second ring, so the three differ by more than colour.
 */
internal fun DrawScope.drawMedal(badge: Badge, at: Offset, r: Float, alpha: Float = 1f) {
    if (badge == Badge.NONE) return
    val m = badge.metal
    fun Color.a() = copy(alpha = this.alpha * alpha)
    drawCircle(Color(0xFF3B2A22).copy(alpha = .22f * alpha), r, at + Offset(r * .05f, r * .13f))
    if (badge == Badge.GOLD) {
        // twelve soft bumps round the edge
        for (i in 0 until 12) {
            val a = i * PI.toFloat() / 6f
            drawCircle(m.deep.a(), r * .2f, at + Offset(cos(a) * r * .86f, sin(a) * r * .86f))
        }
    }
    val rim = if (badge == Badge.GOLD) r * .92f else r
    drawCircle(m.deep.a(), rim, at)
    val face = rim * .84f
    drawCircle(Brush.radialGradient(listOf(m.lit.a(), m.base.a(), m.base.a()), at - Offset(face * .4f, face * .5f), face * 1.9f), face, at)
    if (badge == Badge.SILVER) drawCircle(m.deep.copy(alpha = .55f * alpha), face * .8f, at, style = Stroke(r * .06f))
    val s = face * if (badge == Badge.SILVER) .6f else .7f
    drawPath(star(at.x, at.y + s * .06f, s), m.ink.a())
    drawPath(star(at.x, at.y + s * .06f, s * .62f), m.deep.copy(alpha = .5f * alpha))
    drawArc(Color.White.copy(alpha = .6f * alpha), 205f, 55f, false, at - Offset(face * .82f, face * .82f),
        Size(face * 1.64f, face * 1.64f), style = Stroke(r * .09f, cap = StrokeCap.Round))
}

/** An empty prize slot: a shallow dimple in the dial. It reads as "not yet", never as a cross. */
internal fun DrawScope.drawEmptySlot(at: Offset, r: Float, ink: Color) {
    drawCircle(ink.copy(alpha = .07f), r * .86f, at)
    drawArc(ink.copy(alpha = .13f), 180f, 180f, false, at - Offset(r * .86f, r * .86f), Size(r * 1.72f, r * 1.72f),
        style = Stroke(r * .08f, cap = StrokeCap.Round))
}

/** A small padlock, [size] tall, centred on [at]. */
internal fun DrawScope.drawPadlock(at: Offset, size: Float, body: Color, hole: Color) {
    val w = size * .78f
    val h = size * .56f
    val top = at.y - size * .06f
    val shackle = w * .56f
    drawArc(body, 180f, 180f, false, Offset(at.x - shackle / 2f, top - shackle * .62f), Size(shackle, shackle * 1.24f),
        style = Stroke(size * .15f, cap = StrokeCap.Round))
    drawRoundRect(body, Offset(at.x - w / 2f, top), Size(w, h), CornerRadius(size * .16f))
    drawCircle(hole, size * .085f, Offset(at.x, top + h * .42f))
    drawLine(hole, Offset(at.x, top + h * .42f), Offset(at.x, top + h * .7f), size * .09f, StrokeCap.Round)
}

/** The round soft type used for the small counts beside a medal. */
@Composable
internal fun rememberCountPaint(): Paint {
    val assets = LocalContext.current.assets
    return remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = runCatching {
                Typeface.Builder(assets, "fonts/Fredoka.ttf").setFontVariationSettings("'wght' 700, 'wdth' 100").build()
            }.getOrDefault(Typeface.DEFAULT_BOLD)
        }
    }
}

/** What a locked reward still needs: its medal and how many, side by side, centred on [at]. */
internal fun DrawScope.drawNeed(reward: Reward, at: Offset, height: Float, ink: Color, paint: Paint) {
    val text = reward.days.toString()
    paint.textSize = height * 1.02f
    paint.color = ink.toArgb()
    paint.textAlign = Paint.Align.LEFT
    val r = height * .5f
    val gap = height * .14f
    val width = r * 2f + gap + paint.measureText(text)
    val left = at.x - width / 2f
    drawMedal(reward.badge, Offset(left + r, at.y), r)
    drawIntoCanvas { it.nativeCanvas.drawText(text, left + r * 2f + gap, at.y + height * .36f, paint) }
}

/** The rewards the badges have unlocked so far; follows the steps as they are counted. */
@Composable
internal fun rememberUnlocked(): Set<Reward> {
    val context = LocalContext.current
    val badges by remember { StepHistoryStore.get(context) }.badges.collectAsState()
    return remember(badges) { Reward.unlocked(BadgeTally.of(badges)) }
}
