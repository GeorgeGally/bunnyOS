package com.bunnyos.face

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import com.bunnyos.pages.PageContext
import java.time.LocalTime

/**
 * Process-wide creature, so it keeps its mood while the pager moves between pages.
 * `demo` lets adb pose it for screenshots (see MainActivity).
 */
object FaceWorld {
    val brain = FaceBrain()
    val renderer = FaceRenderer()
    var hourOverride: Float? = null
    var frozen = false
    var lastInteractionNanos = 0L

    fun hourNow(): Float = hourOverride ?: LocalTime.now().let { it.hour + it.minute / 60f }

    fun timeText(hour: Float): String {
        val h = hour.toInt()
        val m = ((hour - h) * 60f).toInt().coerceIn(0, 59)
        val h12 = if (h % 12 == 0) 12 else h % 12
        return "$h12:" + m.toString().padStart(2, '0')
    }

    fun timeTextNow(): String {
        hourOverride?.let { return timeText(it) }
        val now = LocalTime.now()
        val h12 = if (now.hour % 12 == 0) 12 else now.hour % 12
        return "$h12:" + now.minute.toString().padStart(2, '0')
    }
}

private const val AUTO_CLOCK_SECONDS = 25f

@Composable
fun FacePage(ctx: PageContext) {
    val brain = FaceWorld.brain
    val renderer = FaceWorld.renderer
    var frame by remember { mutableLongStateOf(0L) }
    val focus = remember { FocusRequester() }

    LaunchedEffect(ctx.active) {
        if (!ctx.active) return@LaunchedEffect
        runCatching { focus.requestFocus() }
        var last = 0L
        var quiet = 0f
        while (true) {
            withFrameNanos { now ->
                val dt = if (last == 0L) 0.016f else ((now - last) / 1e9f).coerceAtMost(0.05f)
                last = now
                brain.hour = FaceWorld.hourNow()
                if (!FaceWorld.frozen) {
                    quiet = if (FaceWorld.lastInteractionNanos > now - 200_000_000L) 0f else quiet + dt
                    if (quiet > AUTO_CLOCK_SECONDS && !brain.clockTarget) brain.setClock(true)
                }
                brain.update(dt)
                frame = now
            }
        }
    }

    fun interacted() {
        FaceWorld.lastInteractionNanos = System.nanoTime()
    }

    Canvas(
        Modifier
            .fillMaxSize()
            .focusRequester(focus)
            .focusable()
            .onRotaryScrollEvent {
                interacted()
                if (brain.clockTarget) brain.setClock(false)
                brain.crown(it.verticalScrollPixels)
                true
            }
            .pointerInput(Unit) {
                // Eyes follow the finger. Observe only; never consume, so the pager can still swipe.
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent(PointerEventPass.Initial)
                        val p = e.changes.firstOrNull() ?: continue
                        val w = size.width.toFloat()
                        val h = size.height.toFloat()
                        if (p.pressed) {
                            interacted()
                            brain.touch((p.position.x / w) * 2f - 1f, (p.position.y / h) * 2f - 1f)
                        } else brain.release()
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        interacted()
                        tryAwaitRelease()
                        brain.longPressEnd()
                    },
                    onTap = { pos ->
                        if (brain.clockTarget) { brain.setClock(false); return@detectTapGestures }
                        val nx = pos.x / size.width * 2f - 1f
                        val ny = pos.y / size.height * 2f - 1f
                        brain.tap(brain.eyeAt(nx, ny, FaceWorld.renderer.scene.layout))
                    },
                    onDoubleTap = { brain.setClock(false); brain.doubleTap() },
                    onLongPress = { brain.setClock(false); brain.longPressStart() },
                )
            }
            .pointerInput(Unit) {
                var total = 0f
                detectVerticalDragGestures(
                    onDragStart = { total = 0f },
                    onDragEnd = {
                        interacted()
                        if (total < -40f) brain.setClock(true) else if (total > 40f) brain.setClock(false)
                    },
                ) { change, dy ->
                    change.consume()
                    total += dy
                }
            }
    ) {
        @Suppress("UNUSED_EXPRESSION") frame
        drawIntoCanvas { c ->
            renderer.draw(c.nativeCanvas, size.minDimension, brain, FaceWorld.timeTextNow())
        }
    }
}

/** The low-power face shown while the watch is in ambient mode; redrawn once a minute. */
@Composable
fun AmbientFace(minuteTick: Long, burnInDrift: Boolean) {
    Canvas(Modifier.fillMaxSize()) {
        val m = minuteTick
        val dx = if (burnInDrift) (kotlin.math.sin(m * 0.7) * 1.6).toFloat() else 0f
        val dy = if (burnInDrift) (kotlin.math.cos(m * 1.3) * 1.6).toFloat() else 0f
        drawIntoCanvas { c ->
            FaceWorld.renderer.draw(c.nativeCanvas, size.minDimension, FaceWorld.brain, FaceWorld.timeTextNow(), ambient = true, driftX = dx, driftY = dy)
        }
    }
}
