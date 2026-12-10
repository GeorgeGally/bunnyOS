package com.bunnyos.face

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import com.bunnyos.pages.PageContext
import java.time.LocalTime

/**
 * Process-wide creature, so it keeps its mood while moving between apps.
 * `hourOverride` lets adb stage a time of day for screenshots (see MainActivity).
 */
object FaceWorld {
    val brain = FaceBrain()
    val renderer = FaceRenderer()
    var hourOverride: Float? = null

    fun hourNow(): Float = hourOverride ?: LocalTime.now().let { it.hour + it.minute / 60f }
}

/** A frame clock for a page: ticks the creature while the page is active and returns the frame time. */
@Composable
internal fun rememberFrames(active: Boolean, onFrame: (dt: Float) -> Unit): Long {
    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                val dt = if (last == 0L) 0.016f else ((now - last) / 1e9f).coerceAtMost(0.05f)
                last = now
                onFrame(dt)
                frame = now
            }
        }
    }
    return frame
}

/**
 * The home face. Taps, double taps, long presses and a finger to follow are the page's own;
 * crown and vertical swipes step through expressions (wired by the page registry).
 */
@Composable
fun FacePage(ctx: PageContext) {
    val brain = FaceWorld.brain
    val frame = rememberFrames(ctx.active) { dt ->
        brain.hour = FaceWorld.hourNow()
        brain.update(dt)
    }

    Canvas(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                // Eyes follow the finger. Observe only; never consume, so swipes still work.
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent(PointerEventPass.Initial)
                        val p = e.changes.firstOrNull() ?: continue
                        if (p.pressed) brain.touch(p.position.x / size.width * 2f - 1f, p.position.y / size.height * 2f - 1f)
                        else brain.release()
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        tryAwaitRelease()
                        brain.longPressEnd()
                    },
                    onTap = { pos ->
                        val nx = pos.x / size.width * 2f - 1f
                        val ny = pos.y / size.height * 2f - 1f
                        brain.tap(brain.eyeAt(nx, ny, FaceWorld.renderer.scene.layout))
                    },
                    onDoubleTap = { brain.doubleTap() },
                    onLongPress = { brain.longPressStart() },
                )
            }
    ) {
        @Suppress("UNUSED_EXPRESSION") frame
        drawIntoCanvas { c -> FaceWorld.renderer.draw(c.nativeCanvas, size.minDimension, brain) }
    }
}
