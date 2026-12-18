package com.bunnyos.location

import android.Manifest
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.location.Location
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.bunnyos.Accent
import com.bunnyos.face.Bouncy
import com.bunnyos.face.ClockDial
import com.bunnyos.face.ClockPalette
import com.bunnyos.face.Glyphs
import com.bunnyos.music.MusicType
import com.bunnyos.ootd.Shutter
import com.bunnyos.ootd.icon
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * The walk being drawn. Lives outside the page so the drawing survives switching apps; it is
 * kept in memory only (never stored or sent). [WalkTrack] cleans the fixes into a line.
 */
object DrawWorld {
    private val track = WalkTrack()
    /** Path points in metres east / north of the first fix. */
    val points: List<FloatArray> get() = track.points
    /** Where the walker is now, up to a step ahead of the last point. */
    internal val here get() = track.here
    var metres by mutableFloatStateOf(0f)
    /** Bumped on every change so the canvas redraws. */
    var version by mutableIntStateOf(0)
    /** When the line last grew, in elapsed real time. */
    internal var movedAt = 0L
        private set

    /** Reset: wipe the line and start a fresh drawing from the next fix. */
    fun clear() {
        track.clear(); metres = 0f; version++
    }

    fun onFix(fix: Location) = add(fix.latitude, fix.longitude, if (fix.hasAccuracy()) fix.accuracy else 50f,
        fix.elapsedRealtimeNanos / 1_000_000, SystemClock.elapsedRealtime())

    private fun add(lat: Double, lon: Double, accuracy: Float, at: Long, now: Long) {
        val before = points.size
        if (!track.onFix(lat, lon, accuracy, at, now)) return
        if (points.size != before) movedAt = now
        metres = track.metres
        version++
    }

    /** True while good fixes are coming in. */
    internal fun located(): Boolean = track.heardAt.let { it != null && SystemClock.elapsedRealtime() - it < SIGNAL_MS }

    /**
     * Save: keep this drawing on the watch (app-private files, never sent anywhere). Up to
     * [MAX_SAVED] are kept; the oldest is replaced. Returns false when there is nothing to keep.
     */
    fun save(context: android.content.Context): Boolean {
        if (points.size < 2) return false
        val dir = java.io.File(context.filesDir, "drawings").apply { mkdirs() }
        val text = buildString {
            append(String.format(Locale.US, "%.1f\n", metres))
            for (p in points) append(String.format(Locale.US, "%.1f %.1f\n", p[0], p[1]))
        }
        java.io.File(dir, "${System.currentTimeMillis()}.txt").writeText(text)
        dir.listFiles()?.sortedBy { it.name }?.dropLast(MAX_SAVED)?.forEach { it.delete() }
        return true
    }

    /** A heart traced round a park, for the board and for trying the page without walking. */
    fun demoHeart() {
        clear()
        val lat0 = 51.5074; val lon0 = -0.1278
        val start = SystemClock.elapsedRealtime()
        for (i in 0..90) {
            val t = i / 90.0 * 2 * PI
            val hx = 16 * sin(t) * sin(t) * sin(t)
            val hy = 13 * cos(t) - 5 * cos(2 * t) - 2 * cos(3 * t) - cos(4 * t)
            val at = start + i * 5_000L
            add(lat0 + hy * 6.0 / WalkTrack.METRES_PER_DEGREE,
                lon0 + hx * 6.0 / (WalkTrack.METRES_PER_DEGREE * cos(Math.toRadians(lat0))), 5f, at, at)
        }
    }

    private const val SIGNAL_MS = 10_000L
    private const val MAX_SAVED = 10
}

/**
 * Draws where you walk. Drawing starts by itself when the page is open and a fix arrives, goes on
 * while the screen sleeps ([WalkService]), and pauses when the page is left. Two buttons: reset (start a fresh drawing) and a camera (keep it).
 */
@Composable
fun DrawScreen(active: Boolean) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(hasPermission(context)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted = hasPermission(context) }
    var t by remember { mutableFloatStateOf(0f) }
    // a look back at a walk already under way goes straight to the drawing
    var introAge by remember { mutableFloatStateOf(if (WalkService.walking) DrawIntro.DURATION else 0f) }
    var resuming by remember { mutableStateOf(WalkService.walking) }
    val showingIntro by remember { derivedStateOf { introAge < DrawIntro.DURATION } }
    val dial = remember { ClockDial() }
    val intro = remember { DrawIntro(dial) }
    val scene = remember { DrawScene(dial) }
    val shutter = remember { Shutter() }
    DisposableEffect(Unit) { onDispose { shutter.release() } }
    val resumed = rememberResumed()
    val on = locationOn(context)

    // back from the permission dialog or the settings
    LaunchedEffect(resumed) { if (resumed) granted = hasPermission(context) }
    DisposableEffect(active, resumed, granted, on) {
        val listening = active && resumed && granted && on
        if (listening) WalkService.show(context)
        onDispose { if (listening) WalkService.leave() }
    }
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        introAge = if (resuming) DrawIntro.DURATION else 0f
        resuming = false
        val entered = withFrameNanos { it }
        var last = entered
        while (true) withFrameNanos { now ->
            val dt = (now - last) / 1e9f
            if (introAge < DrawIntro.DURATION) introAge = (now - entered) / 1e9f
            scene.step(dt)
            t += dt
            last = now
        }
    }

    Canvas(
        Modifier
            .fillMaxSize()
            .then(if (active && showingIntro) Modifier.semantics {
                contentDescription = DrawIntro.TITLE
                heading()
            } else Modifier)
            .pointerInput(active, showingIntro, granted, on) {
                if (!active || showingIntro) return@pointerInput
                detectTapGestures { pos ->
                    val ready = granted && on
                    when (scene.hit(pos.x, pos.y, size.width.toFloat(), ready)) {
                        DrawScene.ASK -> {
                            scene.press(DrawScene.ASK)
                            when {
                                !granted -> if (scene.asked) openAppSettings(context) else { scene.asked = true; ask.launch(PRECISE_LOCATION) }
                                else -> context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        }
                        DrawScene.RESET -> { scene.press(DrawScene.RESET); DrawWorld.clear(); scene.kick(0.1f) }
                        DrawScene.SAVE -> { scene.press(DrawScene.SAVE); shutter.click(); if (DrawWorld.save(context)) scene.saved() }
                    }
                }
            }
    ) {
        val introAlpha = ((DrawIntro.DURATION - introAge) / DrawIntro.FADE).coerceIn(0f, 1f)
        drawIntoCanvas {
            val canvas = it.nativeCanvas
            val diameter = size.minDimension
            if (introAlpha < 1f) {
                @Suppress("UNUSED_EXPRESSION") DrawWorld.version
                with(scene) { draw(canvas, diameter, t, granted && on) }
            }
            if (introAlpha > 0f) intro.draw(canvas, diameter, introAge, introAlpha)
        }
    }
}

private class DrawIntro(private val dial: ClockDial) {
    private val outline = PathMeasure()
    private val trail = Path()
    private val tip = FloatArray(2)
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ClockPalette.INK }
    private var diameter = 0f

    fun draw(canvas: Canvas, size: Float, age: Float, alpha: Float) {
        if (size <= 0f) return
        if (diameter != size) {
            diameter = size
            val bunny = Path().apply {
                moveTo(size * .53f, size * .515f)
                cubicTo(size * .425f, size * .529f, size * .348f, size * .496f, size * .345f, size * .431f)
                cubicTo(size * .34f, size * .389f, size * .366f, size * .363f, size * .399f, size * .351f)
                cubicTo(size * .370f, size * .307f, size * .357f, size * .219f, size * .388f, size * .202f)
                cubicTo(size * .419f, size * .187f, size * .450f, size * .259f, size * .455f, size * .337f)
                cubicTo(size * .483f, size * .331f, size * .514f, size * .331f, size * .542f, size * .337f)
                cubicTo(size * .553f, size * .258f, size * .594f, size * .191f, size * .625f, size * .213f)
                cubicTo(size * .650f, size * .231f, size * .635f, size * .307f, size * .603f, size * .354f)
                cubicTo(size * .679f, size * .393f, size * .680f, size * .496f, size * .573f, size * .513f)
            }
            outline.setPath(bunny, false)
        }

        val layer = canvas.saveCount
        if (alpha < 1f) canvas.saveLayerAlpha(0f, 0f, size, size, (alpha * 255).toInt())
        dial.drawDial(canvas, size, analog = 0f, night = 0f)
        val progress = (age / TRACE_SECONDS).coerceIn(.015f, 1f)
        val distance = outline.length * progress
        trail.reset()
        outline.getSegment(0f, distance, trail, true)
        outline.getPosTan(distance, tip, null)
        dial.drawTrail(canvas, size, trail, size * .022f)
        dial.drawBead(canvas, size, tip[0], tip[1], size * .019f)

        val faceAlpha = ((progress - .78f) / .22f).coerceIn(0f, 1f)
        ink.alpha = (255 * faceAlpha).toInt()
        canvas.drawCircle(size * .449f, size * .423f, size * .012f, ink)
        canvas.drawCircle(size * .551f, size * .423f, size * .012f, ink)
        canvas.drawOval(size * .489f, size * .445f, size * .511f, size * .459f, ink)

        MusicType.draw(canvas, TITLE, size * .5f, size * .646f, size * .12f, MusicType.Tone.INK, 1f)
        canvas.restoreToCount(layer)
    }

    companion object {
        const val TITLE = "Walk and Draw"
        const val DURATION = 2.6f
        const val FADE = .24f
        private const val TRACE_SECONDS = 1.05f
    }
}

/** The drawing page's pixels: the line fitted to the dial, the bead, distance and buttons. */
internal class DrawScene(private val dial: ClockDial) {
    private val path = Path()
    private val squash = Bouncy(420f, 0.28f)
    private val pop = Bouncy(260f, 0.32f)
    private val jiggle = Bouncy(300f, 0.16f)    // the drawing wobbles happily when saved
    private val joy = Bouncy(240f, 0.22f)       // ...and swells a little
    private var pressed = -1
    private var lastMetres = -1
    private val camera = WalkCamera()
    private var searching = 0f
    var asked = false

    fun step(dt: Float) {
        val m = DrawWorld.metres.toInt()
        if (m != lastMetres) { if (lastMetres >= 0) pop.kick(0.04f); lastMetres = m }
        if (DrawWorld.points.isEmpty()) camera.reset()
        camera.step(dt, WalkCamera.fit(DrawWorld.points, DrawWorld.here))
        searching = if (DrawWorld.located()) 0f else searching + dt
        squash.step(dt); pop.step(dt); jiggle.step(dt); joy.step(dt)
    }

    fun press(id: Int) { pressed = id; squash.kick(1f) }
    fun kick(amount: Float) = pop.kick(amount)
    fun saved() { jiggle.kick(7f); joy.kick(0.14f); pop.kick(0.08f) }

    fun hit(x: Float, y: Float, size: Float, ready: Boolean): Int {
        val r = size / 2f
        fun on(cx: Float) = hypot(x - cx, y - (r + r * BTN_Y)) <= r * BTN_R * 1.35f
        if (!ready) return if (on(r)) ASK else -1
        if (on(r - r * BTN_X)) return RESET
        if (on(r + r * BTN_X)) return SAVE
        return -1
    }

    fun DrawScope.draw(canvas: Canvas, size: Float, t: Float, ready: Boolean) {
        val r = size / 2f
        val c = size / 2f
        dial.drawDial(canvas, size, analog = 0f, night = 0f)
        val pts = DrawWorld.points
        if (ready && pts.isEmpty() && searching > 0f) { finding(canvas, size, t); return }

        // the distance, in fat numerals: metres, then kilometres
        val m = DrawWorld.metres
        val (num, unit) = if (m < 1000f) m.toInt().toString() to "m" else String.format(Locale.US, "%.2f", m / 1000f) to "km"
        val h = r * ClockDial.DIGIT_H * DIST_S
        val wNum = Glyphs.width(num, ClockDial.DIGIT_GAP, tabular = true) * h / 10f
        val wUnit = Glyphs.width(unit, ClockDial.DIGIT_GAP) * h / 10f
        val gap = r * 0.1f
        val x0 = c - (wNum + gap + wUnit) / 2f
        val cy = c - r * DIST_Y
        canvas.save(); canvas.scale(1f + pop.x, 1f - pop.x * 0.6f, c, cy)
        dial.drawPuffyText(canvas, size, num, x0 + wNum / 2f, cy, DIST_S, 1f)
        dial.drawPuffyText(canvas, size, unit, x0 + wNum + gap + wUnit / 2f, cy, DIST_S, 1f, orange = true, tabular = false)
        canvas.restore()

        // the line, kept whole between the distance and the buttons as it grows
        val acx = c; val acy = c + r * AREA_Y
        canvas.save()
        canvas.rotate(jiggle.x, acx, acy)
        canvas.scale(1f + joy.x, 1f + joy.x, acx, acy)
        val here = DrawWorld.here
        if (here != null && camera.metresPerRadius > 0f) {
            val k = r / camera.metresPerRadius
            fun sx(p: FloatArray) = acx + (p[0] - camera.x) * k
            fun sy(p: FloatArray) = acy - (p[1] - camera.y) * k
            path.reset()
            var ax = sx(pts[0]); var ay = sy(pts[0])
            path.moveTo(ax, ay)
            // a quadratic through midpoints keeps the line soft at the corners; on a long walk
            // steps too small to see are skipped
            for (i in 1 until pts.size) {
                val bx = sx(pts[i]); val by = sy(pts[i])
                if (hypot(bx - ax, by - ay) < r * MIN_SEGMENT) continue
                path.quadTo(ax, ay, (ax + bx) / 2f, (ay + by) / 2f)
                ax = bx; ay = by
            }
            path.quadTo(ax, ay, sx(here), sy(here))
            dial.drawTrail(canvas, size, path, r * WalkCamera.lineWidth(camera.metresPerRadius))
            dial.drawBead(canvas, size, sx(here), sy(here), r * BEAD_R * (1f + 0.08f * sin(t * 4f)))
        } else if (ready) {
            dial.drawBead(canvas, size, acx, acy, r * BEAD_R * (1f + 0.15f * sin(t * 3f)))
        }
        canvas.restore()
        // the signal went away in the middle of a walk
        if (ready && searching > 0f) chase(canvas, size, t)

        if (!ready) {
            // no permission or location off: one friendly button that asks (or opens settings)
            button(canvas, size, ASK, c, c + r * BTN_Y, r * BTN_R, true, ClockDial.ICON_PLAY)
            return
        }
        button(canvas, size, RESET, c - r * BTN_X, c + r * BTN_Y, r * BTN_R, false, ClockDial.ICON_RESET)
        button(canvas, size, SAVE, c + r * BTN_X, c + r * BTN_Y, r * BTN_R, true, NO_ICON) { cameraIcon(it) }
    }

    /** No position yet: rings spread from the bead like a call going out, until a satellite answers. */
    private fun finding(canvas: Canvas, size: Float, t: Float) {
        val r = size / 2f
        val cy = r - r * 0.14f
        for (i in 0 until 3) {
            val p = (t * 0.45f + i / 3f) % 1f
            ripple.strokeWidth = r * 0.035f * (1f - 0.5f * p)
            ripple.alpha = (200 * (1f - p) * (p * 6f).coerceAtMost(1f)).toInt()
            canvas.drawCircle(r, cy, r * (0.12f + 0.3f * p), ripple)
        }
        dial.drawBead(canvas, size, r, cy, r * 0.12f * (1f + 0.08f * sin(t * 4f)))
        MusicType.draw(canvas, if (searching < OUTSIDE_S) "Finding your GPS" else "Try going outside", r, r + r * 0.46f, size * 0.085f, MusicType.Tone.INK, 1f)
        chase(canvas, size, t)
    }

    /** An arc chasing round the edge. */
    private fun chase(canvas: Canvas, size: Float, t: Float) {
        canvas.save(); canvas.rotate(t * 140f, size / 2f, size / 2f)
        dial.drawRing(canvas, size, 0.18f, 1f, 0f)
        canvas.restore()
    }

    /** The outfit page's camera on the save button; it sinks with the button when pressed. */
    private fun DrawScope.cameraIcon(press: Float) {
        val r = size.minDimension / 2f
        val s = r * BTN_R * 2f * 0.56f
        val sink = press * r * BTN_R * 0.06f
        translate(r + r * BTN_X - s / 2f, r + r * BTN_Y - s / 2f + sink) { icon("camera", Color(Accent.onBase), s) }
    }

    private val ripple = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = ClockPalette.ORANGE }

    private fun button(canvas: Canvas, size: Float, id: Int, cx: Float, cy: Float, radius: Float, primary: Boolean, icon: Int,
        face: (press: Float) -> Unit = {}) {
        val q = if (pressed == id) squash.x * 0.16f else 0f
        canvas.save()
        canvas.scale(1f + q, 1f - q, cx, cy + radius)
        val press = if (pressed == id) squash.x.coerceIn(0f, 1f) else 0f
        dial.drawButton(canvas, size, cx, cy, radius, primary, icon, 1f, press)
        face(press)
        canvas.restore()
    }

    companion object {
        const val ASK = 1
        const val RESET = 2
        const val SAVE = 3
        private const val DIST_S = 0.5f
        private const val DIST_Y = 0.58f
        internal const val AREA_Y = -0.01f
        private const val MIN_SEGMENT = 0.012f
        /** Searching this long usually means a roof overhead. */
        private const val OUTSIDE_S = 20f
        internal const val BEAD_R = 0.06f
        /** The button's face is drawn by the page, not by the dial. */
        private const val NO_ICON = -1
        internal const val BTN_Y = 0.69f
        internal const val BTN_R = 0.13f
        internal const val BTN_X = 0.2f
    }
}
