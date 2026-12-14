package com.bunnyos.pages

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * An app's opening screen: a disc with its character, name and start button, black unless the app
 * passes its own [backdrop] and [ink].
 *
 * On arrival the disc opens and the three pieces spring up one after another; on start they fall
 * away and the disc closes to nothing, uncovering the app.
 *
 * @param shown the intro has not been dismissed yet
 * @param active the page is settled and visible; the entrance plays when this turns true
 * @param coverWhenIdle keep the disc up while the page is still sliding in
 */
@Composable
fun AppIntro(
    name: String, shown: Boolean, active: Boolean, onStart: () -> Unit,
    coverWhenIdle: Boolean = false,
    backdrop: DrawScope.() -> Unit = { drawRect(Color.Black) },
    ink: Color = Color(0xFFF2ECE1),
    hero: @Composable () -> Unit,
) {
    val disc = remember { Animatable(if (coverWhenIdle) 1f else 0f) }
    val parts = remember { List(3) { Animatable(0f) } }
    val start by rememberUpdatedState(onStart)

    LaunchedEffect(shown, active) {
        when {
            shown && active -> {
                launch { disc.animateTo(1f, tween(240)) }
                parts.forEachIndexed { i, part ->
                    launch { delay(90L + 80L * i); part.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 260f)) }
                }
            }
            shown -> {
                parts.forEach { it.snapTo(0f) }
                disc.snapTo(if (coverWhenIdle) 1f else 0f)
            }
            !active -> {
                parts.forEach { it.snapTo(0f) }
                disc.snapTo(0f)
            }
            else -> {
                parts.forEachIndexed { i, part -> launch { delay(40L * i); part.animateTo(0f, tween(170)) } }
                delay(150L)
                disc.animateTo(0f, tween(280))
            }
        }
    }

    if (!shown && disc.value == 0f) return

    fun piece(i: Int) = Modifier.graphicsLayer {
        val v = parts[i].value
        alpha = v.coerceIn(0f, 1f)
        scaleX = 0.4f + 0.6f * v
        scaleY = 0.4f + 0.6f * v
        translationY = (1f - v) * 26.dp.toPx()
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .then(
                if (!shown) Modifier else Modifier
                    .pointerInput(Unit) { detectTapGestures { start() } }
                    .semantics {
                        contentDescription = "Start $name"
                        role = Role.Button
                        onClick { start(); true }
                    }
            ),
        contentAlignment = Alignment.Center,
    ) {
        val heroSize = maxWidth * 0.36f
        Canvas(Modifier.fillMaxSize()) {
            val radius = size.maxDimension * 0.72f * disc.value
            clipPath(Path().apply { addOval(Rect(center, radius)) }) { backdrop() }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Box(piece(0).size(heroSize), contentAlignment = Alignment.Center) { hero() }
            Spacer(Modifier.height(6.dp))
            BasicText(name, piece(1), style = TextStyle(color = ink, fontSize = 18.sp, fontWeight = FontWeight.Bold))
            Spacer(Modifier.height(10.dp))
            Canvas(piece(2).size(48.dp)) {
                val r = size.minDimension / 2f
                drawCircle(Brush.verticalGradient(listOf(Color(0xFFFF8A52), Color(0xFFE0480F))), r)
                drawPath(Path().apply {
                    moveTo(center.x - r * 0.24f, center.y - r * 0.36f)
                    lineTo(center.x + r * 0.42f, center.y)
                    lineTo(center.x - r * 0.24f, center.y + r * 0.36f)
                    close()
                }, Color.White)
            }
        }
    }
}
