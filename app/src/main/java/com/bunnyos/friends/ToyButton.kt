package com.bunnyos.friends

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

internal val plum = Color(0xff674557)

@Composable
internal fun ToyButton(
    modifier: Modifier,
    label: String,
    onClick: () -> Unit,
    art: DrawScope.() -> Unit,
) {
    val touch = remember { MutableInteractionSource() }
    val down by touch.collectIsPressedAsState()
    val scale by animateFloatAsState(if (down) .88f else 1f, label = "Press")
    Canvas(modifier.semantics {
        contentDescription = label
    }.clickable(touch, indication = null, role = Role.Button, onClick = onClick)) {
        val r = size.width * .395f * scale
        val shadow = center + Offset(r * .06f, r * .15f)
        drawCircle(Brush.radialGradient(listOf(Color(0x66603844), Color(0x33603844),
            Color(0x00603844)), shadow, r * 1.29f), r * 1.29f, shadow)
        drawCircle(Color(0xffd6aeb1), r, center + Offset(0f, r * .07f))
        drawCircle(Brush.radialGradient(listOf(Color.White, Color(0xfffff8ed), Color(0xfff2dfd9)),
            center - Offset(r * .32f, r * .48f), r * 1.53f), r)
        withTransform({ translate(center.x, center.y); scale(r, r, Offset.Zero) }) { art() }
    }
}

internal fun DrawScope.backArrow() {
    val tip = Offset(-.416f, 0f)
    drawLine(plum, tip, Offset(.427f, 0f), .155f, StrokeCap.Round)
    for (s in listOf(-1f, 1f)) {
        drawLine(plum, tip, Offset(-.045f, s * .376f), .155f, StrokeCap.Round)
    }
}

internal fun DrawScope.symbol(option: Picker) {
    when (option) {
        Picker.COLOR -> {
            drawCircle(Color(0xfff35d7d), .326f, Offset(-.247f, -.164f))
            drawCircle(Color(0xfffcb533), .326f, Offset(.247f, -.164f))
            drawCircle(Color(0xff44cdb5), .326f, Offset(0f, .258f))
        }
        Picker.HAT -> {
            drawRoundRect(Color(0xff563780), Offset(-.413f, -.486f), Size(.826f, .84f),
                androidx.compose.ui.geometry.CornerRadius(.14f))
            drawRect(Color(0xffe09bfc), Offset(-.413f, .022f), Size(.826f, .19f))
            drawOval(Color(0xff463067), Offset(-.657f, .189f), Size(1.314f, .283f))
            drawCircle(Color(0xffffbb35), .093f, Offset(.169f, .119f))
        }
        Picker.GLASSES -> {
            drawLine(plum, Offset(-.15f, -.04f), Offset(.15f, -.04f), .117f)
            for (s in listOf(-1f, 1f)) {
                drawCircle(plum, .265f, Offset(s * .34f, 0f), style = Stroke(.125f))
            }
        }
        Picker.FRIEND -> {
            for (side in listOf(-1f, 1f)) {
                drawCircle(plum, .142f, Offset(side * .178f, -.415f))
                drawCircle(plum, .13f, Offset(side * .46f, -.164f))
                drawCircle(plum, .236f, Offset(side * .16f, .26f))
            }
            drawCircle(plum, .255f, Offset(0f, .126f))
        }
        Picker.EXTRA -> {
            for (side in listOf(-1f, 1f)) {
                rotate(-side * 28f, Offset.Zero) {
                    drawRoundRect(Color(0xffc92c57), Offset(-.106f, .038f), Size(.212f, .51f),
                        androidx.compose.ui.geometry.CornerRadius(.063f))
                }
                val c = Offset(side * .33f, -.09f)
                drawOval(Brush.radialGradient(listOf(Color(0xffff8098), Color(0xffe1305b)),
                    c - Offset(.12f, .18f), .55f), c - Offset(.258f, .338f), Size(.516f, .676f))
            }
            drawCircle(Color(0xffbc2954), .20f, Offset(0f, -.028f))
            drawCircle(Color(0xffff6482), .17f, Offset(0f, -.076f))
        }
    }
}
