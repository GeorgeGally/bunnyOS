package com.bunnyos.face

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import com.bunnyos.pages.AppIntro
import com.bunnyos.pages.PageContext
import java.time.LocalTime

/** The clock app's state, shared so the crown can reach it from the pager. */
object ClockWorld {
    val scene = ClockScene()
    /** Application context for the timer's alarm; set once by MainActivity. */
    var context: android.content.Context? = null
    /** Staged time for screenshots: hour as a fraction, e.g. 10.15 = 10:09. */
    var timeOverride: Float? = null

    /** Crown down / swipe up shows digital; crown up / swipe down returns to the dial. */
    /** Crown or vertical swipe: down (+1) or up (-1) the stack analog → digital → stopwatch → timer. */
    fun scroll(dir: Int) = scene.scroll(dir, context)

    fun now(): Triple<Int, Int, Float> {
        timeOverride?.let { h ->
            val hh = h.toInt(); val mm = ((h - hh) * 60f).toInt()
            return Triple(hh, mm, 0f)
        }
        val t = LocalTime.now()
        return Triple(t.hour, t.minute, t.second + t.nano / 1e9f)
    }
}

@Composable
fun ClockPage(ctx: PageContext) {
    val scene = ClockWorld.scene
    // the speaking clock warms up while the clock is on screen and falls quiet when it leaves
    DisposableEffect(ctx.active) {
        if (ctx.active) ClockWorld.context?.let { SpeakingClock.warm(it) }
        onDispose { SpeakingClock.cancel("left the clock") }
    }
    // the timer opens on its intro each time you arrive, unless a countdown is already under way
    var onTimer by remember { mutableStateOf(false) }
    var started by remember { mutableStateOf(false) }
    val eyes = remember { FaceBrain(seed = 47L).apply { hour = 12f } }
    val face = remember { FaceRenderer(cells = 300) }
    val frame = rememberFrames(ctx.active) { dt ->
        val (h, m, s) = ClockWorld.now()
        scene.update(dt, h, m, s.toInt(), s - s.toInt())
        onTimer = scene.mode == ClockScene.TIMER
        if (onTimer) eyes.update(dt) else started = false
    }
    var picking by remember { mutableStateOf(false) }
    LaunchedEffect(ctx.active) { if (!ctx.active) { started = false; picking = false } }
    val underWay = Chrono.timerRunning || Chrono.finishedAt != 0L || Chrono.timerLeftMs() != Chrono.timerTotalMs()
    Box {
    Canvas(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onLongPress = { if (scene.mode == ClockScene.ANALOG || scene.mode == ClockScene.DIGITAL) picking = true },
                ) { pos ->
                    ClockWorld.context?.let { ctx -> scene.tap(pos.x, pos.y, size.width.toFloat(), ctx) }
                }
            }
    ) {
        @Suppress("UNUSED_EXPRESSION") frame
        // a neighbour page sliding in shows the real time, not wherever the hands were last left
        if (!ctx.active) ClockWorld.now().let { (h, m, sec) -> scene.snap(h, m, sec.toInt(), scene.digital) }
        drawIntoCanvas { c -> scene.draw(c.nativeCanvas, size.minDimension) }
    }
    // the intro sits on the timer's own cream dial
    val dial = remember { ClockDial() }
    AppIntro(
        "Timer", shown = onTimer && !started && !underWay, active = ctx.active, onStart = { started = true },
        backdrop = { drawIntoCanvas { c -> dial.drawDial(c.nativeCanvas, size.minDimension, 0f, 0f) } },
        ink = Color(ClockPalette.INK),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            @Suppress("UNUSED_EXPRESSION") frame
            val s = size.minDimension * 2.6f
            translate((size.width - s) / 2f, (size.height - s) / 2f) {
                drawIntoCanvas { c -> face.draw(c.nativeCanvas, s, eyes, scale = 0.6f, eyesAt = 0f, clear = false) }
            }
        }
    }
    if (picking) com.bunnyos.AccentPicker { picking = false }
    }
}

/** The low-power clock shown while the watch is in ambient mode; redrawn once a minute. */
@Composable
fun AmbientClock(minuteTick: Long) {
    Canvas(Modifier.fillMaxSize()) {
        @Suppress("UNUSED_EXPRESSION") minuteTick
        val (h, m, _) = ClockWorld.now()
        val (dx, dy) = ClockScene.drift(System.currentTimeMillis() / 60000L)
        drawIntoCanvas { c -> ClockWorld.scene.drawAmbient(c.nativeCanvas, size.minDimension, h, m, dx, dy) }
    }
}
