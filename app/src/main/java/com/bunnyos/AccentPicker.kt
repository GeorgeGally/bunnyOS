package com.bunnyos

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import com.bunnyos.face.ClockPalette
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private const val OUTER = 12       // swatches on the outer ring; the rest go on the inner ring
private const val OUTER_AT = 0.72f // ring radius, fraction of the screen radius
private const val INNER_AT = 0.40f
private const val SWATCH = 0.1f    // swatch radius
private const val PREVIEW = 0.17f  // preview disc radius

private fun swatchAt(i: Int, c: Offset, r: Float): Offset {
    val inner = i >= OUTER
    val count = if (inner) Accent.choices.size - OUTER else OUTER
    val slot = if (inner) i - OUTER else i
    val a = (-90f + (slot + if (inner) .5f else 0f) * 360f / count) * PI.toFloat() / 180f
    val ring = r * if (inner) INNER_AT else OUTER_AT
    return Offset(c.x + cos(a) * ring, c.y + sin(a) * ring)
}

/**
 * The Colour page: two rings of swatches round a preview of the choice. A tap on a swatch
 * applies it live.
 */
@Composable
fun AccentPicker() {
    val context = LocalContext.current
    val chosen = Accent.base
    val pop = remember { Animatable(1f) }
    LaunchedEffect(chosen) { pop.snapTo(0.86f); pop.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = 380f)) }
    Canvas(
        Modifier.fillMaxSize().pointerInput(Unit) {
            detectTapGestures { pos ->
                val r = size.width / 2f
                val c = Offset(r, size.height / 2f)
                val hit = Accent.choices.indices.minByOrNull { (swatchAt(it, c, r) - pos).getDistance() }
                if (hit != null && (swatchAt(hit, c, r) - pos).getDistance() <= r * SWATCH * 1.5f) Accent.choose(context, Accent.choices[hit])
            }
        },
    ) {
        val r = size.minDimension / 2f
        val c = center
        drawRect(Color(ClockPalette.DIAL))
        drawCircle(Brush.radialGradient(listOf(Color(ClockPalette.DIAL_LIT), Color(ClockPalette.DIAL), Color(ClockPalette.DIAL_SHADE)), c - Offset(r * 0.25f, r * 0.3f), r * 1.5f), r)
        // the preview: a moulded disc in the chosen colour, with a ring just outside it
        val t = Accent.tints(chosen)
        val pr = r * PREVIEW * pop.value
        drawCircle(Color.Black.copy(alpha = 0.16f), pr, c + Offset(0f, r * 0.02f))
        drawCircle(
            Brush.radialGradient(listOf(Color(t.lit), Color(t.base), Color(t.shade)), c - Offset(pr * 0.38f, pr * 0.5f), pr * 1.75f),
            pr, c,
        )
        drawCircle(Color(t.base), r * (PREVIEW + 0.04f), c, style = Stroke(r * 0.014f))
        // the swatches
        Accent.choices.forEachIndexed { i, color ->
            val at = swatchAt(i, c, r)
            val on = color == chosen
            val sr = r * SWATCH * (if (on) 1.08f else 1f)
            val st = Accent.tints(color)
            drawCircle(Color.Black.copy(alpha = 0.14f), sr, at + Offset(0f, r * 0.012f))
            drawCircle(
                Brush.radialGradient(listOf(Color(st.lit), Color(st.base), Color(st.shade)), at - Offset(sr * 0.38f, sr * 0.5f), sr * 1.75f),
                sr, at,
            )
            if (on) drawCircle(Color(ClockPalette.INK), sr + r * 0.03f, at, style = Stroke(r * 0.016f))
        }
    }
}
