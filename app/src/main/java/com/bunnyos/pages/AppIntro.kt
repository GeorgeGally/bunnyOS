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
import androidx.compose.foundation.layout.padding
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
 * An app's opening screen: a disc with its character and name, black unless the app passes its
 * own [backdrop] and [ink].
 *
 * On arrival the disc opens and the two pieces spring up one after another; after a beat (or a tap)
 * they fall away and the disc closes to nothing, uncovering the app.
 *
 * @param shown the intro has not been dismissed yet
 * @param active the page is settled and visible; the entrance plays when this turns true
 * @param coverWhenIdle keep the disc up while the page is still sliding in
 */
/** How long the opening screen stays before moving on by itself. */
private const val HOLD_MS = 1300L

@Composable
fun AppIntro(
    name: String, shown: Boolean, active: Boolean, onStart: () -> Unit,
    coverWhenIdle: Boolean = false,
    backdrop: DrawScope.() -> Unit = { drawRect(Color.Black) },
    ink: Color = Color(0xFFF2ECE1),
    holdMillis: Long = HOLD_MS,
    onTap: () -> Unit = onStart,
    instruction: String? = null,
    hero: @Composable () -> Unit,
) {
    val disc = remember { Animatable(if (coverWhenIdle) 1f else 0f) }
    val parts = remember { List(2) { Animatable(0f) } }
    val start by rememberUpdatedState(onStart)
    val tap by rememberUpdatedState(onTap)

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

    LaunchedEffect(shown, active) {
        if (shown && active) {
            delay(holdMillis)
            start()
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
                    .pointerInput(Unit) { detectTapGestures { tap() } }
                    .semantics {
                        contentDescription = "Open $name"
                        role = Role.Button
                        onClick { tap(); true }
                    }
            ),
        contentAlignment = Alignment.Center,
    ) {
        val heroSize = maxWidth * 0.36f
        Canvas(Modifier.fillMaxSize()) {
            val radius = size.maxDimension * 0.72f * disc.value
            clipPath(Path().apply { addOval(Rect(center, radius)) }) { backdrop() }
        }
        Column(
            modifier = Modifier.padding(bottom = if (instruction == null) 0.dp else 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(piece(0).size(heroSize), contentAlignment = Alignment.Center) { hero() }
            Spacer(Modifier.height(6.dp))
            Column(piece(1), horizontalAlignment = Alignment.CenterHorizontally) {
                BasicText(name, style = TextStyle(color = ink, fontSize = 18.sp, fontWeight = FontWeight.Bold))
                if (instruction != null) {
                    Spacer(Modifier.height(3.dp))
                    BasicText(instruction, style = TextStyle(
                        color = Color(0xFFFF915B), fontSize = 16.sp, fontWeight = FontWeight.SemiBold
                    ))
                }
            }
        }
    }
}
