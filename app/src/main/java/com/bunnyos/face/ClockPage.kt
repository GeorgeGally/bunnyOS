package com.bunnyos.face

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import com.bunnyos.faces.FaceChooser
import com.bunnyos.faces.FacesWorld
import com.bunnyos.friends.detectHold
import com.bunnyos.pages.PageContext
import com.bunnyos.pages.Vertical
import com.bunnyos.voice.VoiceNotice
import com.bunnyos.voice.VoiceNoticeView
import java.time.LocalTime

/** The clock app's state, shared so the crown can reach it from the pager. */
object ClockWorld {
    val scene = ClockScene()
    /** Application context for the timer's alarm; set once by MainActivity. */
    var context: android.content.Context? = null
    /** Staged time for screenshots: hour as a fraction, e.g. 10.15 = 10:09. */
    var timeOverride: Float? = null

    /** Crown down / swipe up shows digital; crown up / swipe down returns to the dial. */
    /** Crown or vertical swipe: down (+1) or up (-1) the stack analog → digital → alarms → timer → stopwatch. */
    fun scroll(dir: Int) {
        if (FacesWorld.open) { FacesWorld.scroll(dir); return }
        if (scene.mode == ClockScene.ALARMS && com.bunnyos.alarms.AlarmNav.take(dir)) return
        scene.scroll(dir, context)
    }

    fun vertical(): Vertical? = when {
        FacesWorld.open -> FacesWorld.vertical()
        // halfway through an alarm the stack does not move, so its pills step aside
        scene.mode == ClockScene.ALARMS && !com.bunnyos.alarms.AlarmNav.onList -> null
        else -> Vertical(ClockScene.FACES, scene.mode)
    }

    /** A long press chooses the watch face, on the analog clock only. True when it did. */
    fun longPress(): Boolean {
        if (scene.mode != ClockScene.ANALOG || FacesWorld.open) return false
        FacesWorld.show()
        return true
    }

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
    val view = LocalView.current
    val appContext = LocalContext.current.applicationContext
    LaunchedEffect(com.bunnyos.Accent.base) { FacesWorld.wear(appContext, scene) }
    // the speaking clock warms up while the clock is on screen and falls quiet when it leaves
    DisposableEffect(ctx.active) {
        if (ctx.active) ClockWorld.context?.let { SpeakingClock.warm(it) }
        onDispose { SpeakingClock.cancel("left the clock") }
    }
    // the timer and the stopwatch each open on a splash every time you arrive, unless one is already under way
    var onAnalog by remember { mutableStateOf(scene.mode == ClockScene.ANALOG) }
    var onTimer by remember { mutableStateOf(false) }
    var onStopwatch by remember { mutableStateOf(false) }
    var timerOpen by remember { mutableStateOf(false) }
    var stopwatchOpen by remember { mutableStateOf(false) }
    var timerIdle by remember { mutableStateOf(true) }
    var stopwatchIdle by remember { mutableStateOf(true) }
    var alarmsWeight by remember { mutableStateOf(0f) }
    var alarmsOffset by remember { mutableStateOf(0f) }
    val frame = rememberFrames(ctx.active) { dt ->
        val (h, m, s) = ClockWorld.now()
        scene.update(dt, h, m, s.toInt(), s - s.toInt())
        onAnalog = scene.mode == ClockScene.ANALOG
        if (!onAnalog && FacesWorld.open) FacesWorld.close()
        onTimer = scene.mode == ClockScene.TIMER
        onStopwatch = scene.mode == ClockScene.STOPWATCH
        if (!onTimer) timerOpen = false
        if (!onStopwatch) stopwatchOpen = false
        timerIdle = !Chrono.timerRunning && Chrono.finishedAt == 0L && Chrono.timerLeftMs() == Chrono.timerTotalMs()
        stopwatchIdle = !Chrono.swRunning && Chrono.stopwatchMs() == 0L && Chrono.laps.isEmpty()
        val w = scene.faceWeight(ClockScene.ALARMS)
        if (w != alarmsWeight) alarmsWeight = w
        val off = scene.faceOffset(ClockScene.ALARMS)
        if (off != alarmsOffset) alarmsOffset = off
    }
    LaunchedEffect(ctx.active) { if (!ctx.active) { timerOpen = false; stopwatchOpen = false; FacesWorld.close() } }
    fun chooseFace(): Boolean = ClockWorld.longPress().also { if (it) view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
    Box {
    Canvas(
        Modifier
            .fillMaxSize()
            .semantics { if (onAnalog) onLongClick("Choose watch face", ::chooseFace) }
            .pointerInput(onAnalog) {
                fun tap(pos: Offset) { ClockWorld.context?.let { ctx -> scene.tap(pos.x, pos.y, size.width.toFloat(), ctx) } }
                // only the analog clock listens for a hold (elsewhere a slow press is still a press), timed by the
                // touches themselves, so a hold on a busy watch does not turn into a tap
                if (onAnalog) detectHold(
                    onDown = {}, onHold = { chooseFace() }, onTap = { tap(Offset.Zero) }, onEnd = { _, _ -> },
                    holdMs = viewConfiguration.longPressTimeoutMillis,
                ) else detectTapGestures(onTap = ::tap)
            }
    ) {
        @Suppress("UNUSED_EXPRESSION") frame
        // a neighbour page sliding in shows the real time, not wherever the hands were last left
        if (!ctx.active) ClockWorld.now().let { (h, m, sec) -> scene.snap(h, m, sec.toInt(), scene.digital) }
        drawIntoCanvas { c -> scene.draw(c.nativeCanvas, size.minDimension) }
    }
    // the alarms are the third face of the stack: they slide in over the dial like the others
    if (alarmsWeight > 0.01f) {
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                alpha = alarmsWeight
                translationY = alarmsOffset * size.height * 0.16f
            }
        ) {
            com.bunnyos.alarms.AlarmsLayer(
                active = ctx.active && onAlarms(scene),
                onClose = { scene.mode = ClockScene.ANALOG },
            )
        }
    }
    val context = ClockWorld.context
    TimeSplash(
        "Timer", "${Chrono.timerMinutes}:00", ring = 1f,
        shown = onTimer && !timerOpen && timerIdle, active = ctx.active,
    ) { start ->
        timerOpen = true
        if (start && context != null) Chrono.timerToggle(context)
    }
    TimeSplash(
        "Stopwatch", "0:00", ring = 0f,
        shown = onStopwatch && !stopwatchOpen && stopwatchIdle, active = ctx.active,
    ) { start ->
        stopwatchOpen = true
        if (start) Chrono.stopwatchToggle()
    }
    // a tap that could not be answered aloud says so
    var toldFailures by remember { mutableIntStateOf(SpeakingClock.failures) }
    if (ctx.active && SpeakingClock.failures != toldFailures) {
        VoiceNoticeView(VoiceNotice.NO_SOUND, SpeakingClock.failures, onDone = { toldFailures = SpeakingClock.failures })
    }
    FaceChooser(scene)
    }
}

private fun onAlarms(scene: ClockScene) = scene.mode == ClockScene.ALARMS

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
