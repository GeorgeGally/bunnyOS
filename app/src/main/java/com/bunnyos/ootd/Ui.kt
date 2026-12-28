package com.bunnyos.ootd

import android.content.Context
import android.graphics.Typeface as AndroidTypeface
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.Typeface
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object Pal {
    val backdrops = listOf(0xFFDDEBE4, 0xFFFBE3D6, 0xFFE6DEF5, 0xFFFBF0C6, 0xFFD9ECF7, 0xFFF8DCE5).map(::Color)
    /** Every screen of the dress-up stands on the system colour. */
    val stage: Color get() = com.bunnyos.Ground.color
    /** Writing and marks straight on the stage: white on a dark system colour, near-black on a light one. */
    val stageInk: Color get() = Color(com.bunnyos.Ground.ink)
    val ink = Color(0xFF211F26)
    val button = Color(0xFFFDFBF9)
    val buttonDim = Color(0xFFEBE3D2)
    val ok = Color(0xFFE71371)
    val shadow = Color(0x24000000)
}

private var fredoka: FontFamily? = null

private var face: AndroidTypeface? = null

fun fontFace(context: Context): AndroidTypeface = face ?: (
    runCatching {
        // the file is a variable font; ask for a friendly, sturdy weight
        AndroidTypeface.Builder(context.assets, "fonts/Fredoka.ttf").setFontVariationSettings("'wght' 600").build()
    }.getOrNull() ?: AndroidTypeface.createFromAsset(context.assets, "fonts/Fredoka.ttf")
    ).also { face = it }

fun fontFamily(context: Context): FontFamily = fredoka ?: FontFamily(Typeface(fontFace(context))).also { fredoka = it }

/** The smallest a button answers to, whatever it looks like: a child's finger on a watch. */
val MIN_HIT = 52.dp

/**
 * A big round tap target: drawn [size] across, answering to at least [MIN_HIT]. Presses squash the picture, never the
 * place it answers to, so a press near its edge is not lost while it squashes.
 */
@Composable
fun RoundButton(
    size: Dp,
    description: String,
    modifier: Modifier = Modifier,
    fill: Color = Pal.button,
    faceScale: Float = 1f,
    hit: Dp = MIN_HIT,
    onClick: () -> Unit,
    content: DrawScope.(Float) -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) 0.9f else 1f, spring(dampingRatio = 0.5f, stiffness = 900f), label = "press")
    Box(
        modifier
            .size(maxOf(size, hit))
            .clip(CircleShape)
            .semantics { contentDescription = description; role = Role.Button }
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(size * faceScale).scale(s)) {
            drawCircle(Pal.shadow, radius = this.size.minDimension / 2, center = center.copy(y = center.y + 1.dp.toPx()))
            drawCircle(fill, radius = this.size.minDimension / 2)
            content(this.size.minDimension)
        }
    }
}

@Composable
fun IconButton(kind: String, size: Dp, description: String, modifier: Modifier = Modifier, fill: Color = Pal.button, ink: Color = Pal.ink, faceScale: Float = 1f, hit: Dp = MIN_HIT, onClick: () -> Unit) {
    RoundButton(size, description, modifier, fill, faceScale, hit, onClick) { s ->
        val inner = s * 0.54f
        val pad = (s - inner) / 2
        translate(pad, pad) { icon(kind, ink, inner, fill) }
    }
}

@Composable
fun Label(text: String, family: FontFamily, size: Int = 26, color: Color = Pal.stageInk) {
    BasicText(text, style = TextStyle(fontFamily = family, fontSize = size.sp, fontWeight = FontWeight.SemiBold, color = color))
}

internal fun DrawScope.ring(colour: Color, radius: Float, width: Float) =
    drawCircle(colour, radius, style = Stroke(width))
