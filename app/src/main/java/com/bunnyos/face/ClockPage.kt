package com.bunnyos.face

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import android.os.SystemClock
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.bunnyos.faces.FaceChooser
import com.bunnyos.faces.FacesWorld
import com.bunnyos.friends.detectHold
import com.bunnyos.pages.PageContext
import com.bunnyos.pages.Vertical
import com.bunnyos.voice.VoiceNotice
import com.bunnyos.voice.VoiceNoticeView
import java.time.LocalTime
import kotlinx.coroutines.delay

/** The clock app's state, shared so the crown can reach it from the pager. */
object ClockWorld {
    val scene = ClockScene()
    /** Application context for the timer's alarm; set once by MainActivity. */
    var context: android.content.Context? = null
    /** When the screen last woke or bunnyOS last came to front, on [SystemClock.uptimeMillis]. */
    @Volatile var awakeAt = 0L
    fun woke() { awakeAt = SystemClock.uptimeMillis() }
    /** A picker or editor of the clock is in use: the face chooser, an alarm being made, the timer's minutes being set. */
    fun holding(): Boolean = com.bunnyos.faces.FacesWorld.open ||
        scene.mode == ClockScene.ALARMS && !com.bunnyos.alarms.AlarmNav.onList ||
        scene.mode == ClockScene.TIMER && Chrono.editing
    /** The last tap that asked the clock to speak, on [SystemClock.elapsedRealtime]. */
    @Volatile var spokenTapAt = 0L
    /** Staged time for screenshots: hour as a fraction, e.g. 10.15 = 10:09. */
    var timeOverride: Float? = null

    /** Crown or vertical swipe: down (+1) or up (-1) the stack analog → alarms → timer → stopwatch. */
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

/** How long a colour or Friend picked away from the clock settles before the clock reads its face again. */
private const val FACE_AFTER_PICK_MS = 1_500L

@Composable
fun ClockPage(ctx: PageContext) {
    val scene = ClockWorld.scene
    val view = LocalView.current
    val appContext = LocalContext.current.applicationContext
    // only the Friend face shows the Friend, so picking one does not make the clock read its face again for any other
    val shownFriend = com.bunnyos.faces.FaceFriend.current(appContext)
        .takeIf { com.bunnyos.faces.FaceChoiceStore(appContext).choice == com.bunnyos.faces.FaceChoice.FRIEND }
    var worn by remember { mutableStateOf(false) }
    LaunchedEffect(com.bunnyos.Accent.base, shownFriend) {
        // a pick made on another page waits until it settles, so the picked Friend is drawn there first
        if (worn && !ctx.active) delay(FACE_AFTER_PICK_MS)
        worn = true
        FacesWorld.wear(appContext, scene)
    }
    // the speaking clock warms up while the clock is on screen and falls quiet when it leaves
    DisposableEffect(ctx.active) {
        if (ctx.active) ClockWorld.context?.let { SpeakingClock.warm(it) }
        onDispose { SpeakingClock.cancel("left the clock") }
    }
    var onAnalog by remember { mutableStateOf(scene.mode == ClockScene.ANALOG) }
    // when the page, and the face on it, last changed; taps that soon after are not meant
    var shownAt by remember { mutableLongStateOf(0L) }
    LaunchedEffect(ctx.active) { if (ctx.active) shownAt = SystemClock.uptimeMillis() }
    var faceAt by remember { mutableLongStateOf(0L) }
    var lastFace by remember { mutableIntStateOf(-1) }
    val touch = remember { TouchWatch() }
    var alarmsWeight by remember { mutableStateOf(0f) }
    var alarmsOffset by remember { mutableStateOf(0f) }
    val frame = rememberFrames(ctx.active, still = { scene.still }) { dt ->
        val (h, m, s) = ClockWorld.now()
        scene.update(dt, h, m, s.toInt(), s - s.toInt())
        onAnalog = scene.mode == ClockScene.ANALOG
        val face = scene.mode * 2 + if (FacesWorld.open) 1 else 0
        if (face != lastFace) { lastFace = face; faceAt = SystemClock.uptimeMillis() }
        if (!onAnalog && FacesWorld.open) FacesWorld.close()
        val w = scene.faceWeight(ClockScene.ALARMS)
        if (w != alarmsWeight) alarmsWeight = w
        val off = scene.faceOffset(ClockScene.ALARMS)
        if (off != alarmsOffset) alarmsOffset = off
    }
    LaunchedEffect(ctx.active) { if (!ctx.active) { FacesWorld.close() } }
    FeelMovement(ctx.active && onAnalog && !FacesWorld.open && FacesWorld.moves, { x, y, z -> scene.look?.feel(x, y, z) }) { x, y, z -> scene.look?.turn(x, y, z) }
    fun chooseFace(): Boolean = ClockWorld.longPress().also { if (it) view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
    Box {
    Canvas(
        Modifier
            .fillMaxSize()
            .semantics { if (onAnalog) onLongClick("Choose watch face", ::chooseFace) }
            .pointerInput(Unit) { touch.follow(this) }
            .pointerInput(onAnalog) {
                fun tap(pos: Offset) {
                    val context = ClockWorld.context ?: return
                    if (scene.mode == ClockScene.ANALOG) {
                        // only a deliberate tap speaks: not the end of a swipe, a brush while waking, or one on a face still arriving
                        // the tap is heard as the finger lifts, before the watcher sees the lift
                        val upAt = minOf(touch.upAt, SystemClock.uptimeMillis())
                        val meant = ClockTap.meant(touch.downAt, upAt, touch.travel, viewConfiguration.touchSlop, touch.taken,
                            shownAt, faceAt, ClockWorld.awakeAt)
                        if (!meant) { android.util.Log.i("bunnyOS.speak", "tap ignored: not meant"); return }
                        if (SpeakingClock.phase == SpeakingClock.Phase.IDLE) ClockWorld.spokenTapAt = SystemClock.elapsedRealtime()
                    }
                    scene.tap(pos.x, pos.y, size.width.toFloat(), context)
                }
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
        if (!ctx.active) ClockWorld.now().let { (h, m, sec) -> scene.snap(h, m, sec.toInt()) }
        drawIntoCanvas { c -> scene.draw(c.nativeCanvas, size.minDimension) }
    }
    // a special day can leave a few small marks round the top of the clock: off, see Rim
    val day = com.bunnyos.occasions.OccasionWorld.moment?.occasion
    if (com.bunnyos.occasions.Rim.shown && day != null && onAnalog && !FacesWorld.open) {
        val accent = com.bunnyos.Accent.base
        Canvas(Modifier.fillMaxSize()) { with(com.bunnyos.occasions.Rim) { draw(day, accent) } }
    }
    // the captain: "now that the friend isn't on the front page, how does she see there's a new message?" The
    // Friend's walkie sign stands under the hands on every watch face while a message waits; a tap opens it and plays
    if (onAnalog && !FacesWorld.open && alarmsWeight < 0.01f) WalkieSign(width = 0.27f, bottom = 16.dp)
    // the alarms are the second face of the stack: they slide in over the dial like the others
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
                onLeave = { ClockWorld.scroll(it) },
            )
        }
    }
    // the timer and the stopwatch greet with their icon like the alarms, unless one is already under way
    TimeSplash(
        "Timer", ctx.active, scene.mode == ClockScene.TIMER,
        scene.faceWeight(ClockScene.TIMER), scene.faceOffset(ClockScene.TIMER), Chrono.timerIdle,
        veil = { scene.veiled[ClockScene.TIMER] = it },
    ) { modifier, running -> HourglassHero(modifier, running) }
    TimeSplash(
        "Stopwatch", ctx.active, scene.mode == ClockScene.STOPWATCH,
        scene.faceWeight(ClockScene.STOPWATCH), scene.faceOffset(ClockScene.STOPWATCH), Chrono.stopwatchIdle,
        veil = { scene.veiled[ClockScene.STOPWATCH] = it },
    ) { modifier, running -> StopwatchHero(modifier, running) }
    // a tap that could not be answered aloud says so, straight after that tap and only then
    var toldFailures by remember { mutableIntStateOf(SpeakingClock.failures) }
    val failures = SpeakingClock.failures
    val tell = failures != toldFailures && ctx.active &&
        ClockTap.tell(SpeakingClock.failedAt, ClockWorld.spokenTapAt, SystemClock.elapsedRealtime())
    LaunchedEffect(failures, tell) { if (!tell) toldFailures = failures }
    if (tell) VoiceNoticeView(VoiceNotice.NO_SOUND, failures, onDone = { toldFailures = failures })
    FaceChooser(scene)
    }
}

/**
 * Watches every finger on the clock after everything else has seen it, so a tap can be told from the end of a swipe the
 * pager took: where and when it came down and lifted, how far it went, and whether another handler took it.
 */
private class TouchWatch {
    var downAt = 0L; private set
    var upAt = 0L; private set
    var travel = 0f; private set
    var taken = false; private set

    suspend fun follow(scope: PointerInputScope) = scope.awaitPointerEventScope {
        var start = Offset.Zero
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Final)
            val c = event.changes.firstOrNull() ?: continue
            if (c.changedToDownIgnoreConsumed()) { downAt = c.uptimeMillis; upAt = Long.MAX_VALUE; start = c.position; travel = 0f; taken = false }
            travel = maxOf(travel, (c.position - start).getDistance())
            if (c.isConsumed && c.positionChange() != Offset.Zero) taken = true
            if (event.changes.size > 1) taken = true
            if (c.changedToUpIgnoreConsumed()) upAt = c.uptimeMillis
        }
    }
}

/**
 * The accelerometer and the gyroscope, at game rate, only while a clock that answers to them is on show and the app is
 * in front: never in always-on, and never behind another page. A watch without a gyroscope gives the accelerometer alone.
 */
@Composable
private fun FeelMovement(on: Boolean, onFeel: (Float, Float, Float) -> Unit, onTurn: (Float, Float, Float) -> Unit) {
    val context = LocalContext.current
    LifecycleResumeEffect(on) {
        val sensors = context.getSystemService(SensorManager::class.java)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) =
                if (e.sensor.type == Sensor.TYPE_GYROSCOPE) onTurn(e.values[0], e.values[1], e.values[2]) else onFeel(e.values[0], e.values[1], e.values[2])
            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}
        }
        if (on) for (type in intArrayOf(Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_GYROSCOPE)) {
            sensors.getDefaultSensor(type)?.let { sensors.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME) }
        }
        onPauseOrDispose { sensors.unregisterListener(listener) }
    }
}

private fun onAlarms(scene: ClockScene) = scene.mode == ClockScene.ALARMS

/** The low-power clock shown while the watch is in ambient mode; redrawn once a minute. */
@Composable
fun AmbientClock(minuteTick: Long) {
    val waiting by com.bunnyos.talk.TalkUnread.ids.collectAsState()
    Canvas(Modifier.fillMaxSize()) {
        @Suppress("UNUSED_EXPRESSION") minuteTick
        val (h, m, _) = ClockWorld.now()
        val (dx, dy) = ClockScene.drift(System.currentTimeMillis() / 60000L)
        drawIntoCanvas { c -> ClockWorld.scene.drawAmbient(c.nativeCanvas, size.minDimension, h, m, dx, dy) }
        if (waiting.isNotEmpty()) drawAmbientWalkie(dx, dy)
    }
}
