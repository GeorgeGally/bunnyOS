package com.bunnyos.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Looper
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.bunnyos.face.ClockDial
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.sin

/**
 * Where am I: latitude and longitude in the clock's fat numerals on the cream plate, below the
 * compass. Location comes from the watch itself (GPS, or the fused provider when present), is
 * read only while this page is on screen, and is never sent, stored or shared.
 */
@Composable
fun LocationScreen(active: Boolean) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(hasPermission(context)) }
    var enabled by remember { mutableStateOf(locationOn(context)) }
    var fix by remember { mutableStateOf<Location?>(null) }
    var t by remember { mutableStateOf(0f) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted = hasPermission(context) }

    // re-check when the watch comes back from the permission dialog or location settings
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) { granted = hasPermission(context); enabled = locationOn(context) }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    val resumed = rememberResumed()
    DisposableEffect(active, resumed, granted, enabled) {
        val manager = context.getSystemService(LocationManager::class.java)
        val listener = LocationListener { fix = it }
        val listening = active && resumed && granted && enabled && manager != null
        if (listening) startUpdates(manager, listener)
        onDispose { if (listening) manager.removeUpdates(listener) }
    }

    LaunchedEffect(active) {
        val start = withFrameNanos { it }
        while (active) withFrameNanos { t = (it - start) / 1e9f }
    }

    // the opening globe: runs once each time the page comes on screen, only while it can be useful
    var splashT by remember { mutableStateOf(0f) }
    var splashDone by remember { mutableStateOf(false) }
    var fixAt by remember { mutableStateOf(-1f) }
    var anchor by remember { mutableStateOf(0.0 to 0.0) }
    val splashOn = active && granted && enabled && !splashDone
    LaunchedEffect(active) { if (!active) { splashT = 0f; fixAt = -1f; splashDone = false } }
    LaunchedEffect(splashOn, resumed) {
        if (!splashOn || !resumed) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) withFrameNanos { splashT += ((it - last) / 1e9f).coerceAtMost(0.05f); last = it }
    }
    // aim at a fresh fix; an old remembered one is only used if nothing better turns up in a few seconds
    val waited = splashT > GlobeTimeline.STALE_WAIT
    LaunchedEffect(fix, waited) {
        val f = fix ?: return@LaunchedEffect
        val ageS = (SystemClock.elapsedRealtimeNanos() - f.elapsedRealtimeNanos) / 1e9
        if (fixAt < 0f && (ageS < GlobeTimeline.FRESH_S || waited)) { anchor = f.latitude to f.longitude; fixAt = splashT }
    }
    LaunchedEffect(splashT) { if (splashOn && GlobeTimeline.finished(splashT, fixAt)) splashDone = true }

    val scene = remember { LocationScene() }
    val globe = remember { GlobeSplash(context) }
    Canvas(
        Modifier
            .fillMaxSize()
            .pointerInput(granted, enabled, splashOn) {
                detectTapGestures { pos ->
                    if (splashOn) { splashDone = true; return@detectTapGestures }
                    if (!scene.buttonHit(pos.x, pos.y, size.width.toFloat())) return@detectTapGestures
                    when {
                        !granted -> if (scene.asked) openAppSettings(context) else { scene.asked = true; ask.launch(PRECISE_LOCATION) }
                        !enabled -> context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
            }
    ) {
        val state = when {
            !granted -> LocationScene.State.NEEDS_PERMISSION
            !enabled -> LocationScene.State.LOCATION_OFF
            fix == null -> LocationScene.State.SEARCHING
            else -> LocationScene.State.FOUND
        }
        drawIntoCanvas {
            val overlay = if (splashOn) globe.opacity(splashT, fixAt) else 0f
            if (overlay < 1f) scene.draw(it.nativeCanvas, size.minDimension, state, fix, t)
            if (overlay > 0f) globe.draw(it.nativeCanvas, size.minDimension, splashT, fixAt, anchor.first, anchor.second)
        }
    }
}

/** True while the app is in front; location stops the moment it is not. */
@Composable
internal fun rememberResumed(): Boolean =
    LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.RESUMED)

/** Android ignores a request for precise location unless approximate is asked for with it. */
internal val PRECISE_LOCATION =
    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

internal fun hasPermission(context: Context) =
    context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

internal fun locationOn(context: Context): Boolean =
    context.getSystemService(LocationManager::class.java)?.isLocationEnabled == true

@SuppressLint("MissingPermission")
internal fun startUpdates(manager: LocationManager, listener: LocationListener) {
    val providers = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && manager.hasProvider(LocationManager.FUSED_PROVIDER)) add(LocationManager.FUSED_PROVIDER)
        if (manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) add(LocationManager.GPS_PROVIDER)
    }
    for (p in providers) {
        runCatching { manager.getLastKnownLocation(p) }.getOrNull()?.let { listener.onLocationChanged(it) }
        manager.requestLocationUpdates(p, 1000L, 0f, listener, Looper.getMainLooper())
    }
}

internal fun openAppSettings(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
}

/** Draws the coordinates page with the clock's dial, numerals, rings and buttons. */
class LocationScene {
    enum class State { NEEDS_PERMISSION, LOCATION_OFF, SEARCHING, FOUND }

    private val dial = ClockDial()
    /** True once the system permission dialog has been shown; a second tap opens app settings. */
    var asked = false

    fun buttonHit(x: Float, y: Float, size: Float): Boolean {
        val r = size / 2f
        return hypot(x - r, y - (r + r * BUTTON_Y)) <= r * BUTTON_R * 1.4f
    }

    fun draw(canvas: Canvas, size: Float, state: State, fix: Location?, t: Float) {
        val r = size / 2f
        val c = size / 2f
        dial.drawDial(canvas, size, analog = 0f, night = 0f)
        when (state) {
            State.NEEDS_PERMISSION, State.LOCATION_OFF -> {
                // one big friendly orange button; tapping it asks (or opens location settings)
                placeholders(canvas, size, 0.35f)
                val breathe = 0.5f + 0.5f * sin(t * 2.2f)
                dial.drawButton(canvas, size, c, c + r * BUTTON_Y, r * BUTTON_R * (1f + 0.04f * breathe), true, ClockDial.ICON_PLAY, 1f)
            }
            State.SEARCHING -> {
                // looking: soft pills where the numbers will land, and an orange arc chasing round the edge
                placeholders(canvas, size, 0.45f + 0.25f * sin(t * 3f))
                canvas.save()
                canvas.rotate(t * 140f, c, c)
                dial.drawRing(canvas, size, 0.18f, 1f, 0f, track = true)
                canvas.restore()
                accuracy(canvas, size, 1f + 0.15f * sin(t * 3f), 0.55f)
            }
            State.FOUND -> {
                val f = fix ?: return
                line(canvas, size, String.format(Locale.US, "%.4f", abs(f.latitude)), if (f.latitude >= 0) "N" else "S", c - r * LINE_GAP)
                line(canvas, size, String.format(Locale.US, "%.4f", abs(f.longitude)), if (f.longitude >= 0) "E" else "W", c + r * LINE_GAP)
                // a little ring that tightens as the fix gets better (about 5 m to 200 m)
                val acc = if (f.hasAccuracy()) f.accuracy else 200f
                val k = ((ln(acc.coerceIn(5f, 200f)) - ln(5f)) / (ln(200f) - ln(5f)))
                accuracy(canvas, size, k, 1f)
            }
        }
    }

    /** One coordinate: tabular digits in charcoal and the hemisphere letter in orange. */
    private fun line(canvas: Canvas, size: Float, number: String, letter: String, cy: Float) {
        val r = size / 2f
        val h = r * ClockDial.DIGIT_H * TEXT_S
        val wNum = com.bunnyos.face.Glyphs.width(number, ClockDial.DIGIT_GAP, tabular = true) * h / 10f
        val wLet = com.bunnyos.face.Glyphs.width(letter, ClockDial.DIGIT_GAP) * h / 10f
        val gap = r * 0.12f
        val x0 = r - (wNum + gap + wLet) / 2f
        dial.drawPuffyText(canvas, size, number, x0 + wNum / 2f, cy, TEXT_S, 1f)
        dial.drawPuffyText(canvas, size, letter, x0 + wNum + gap + wLet / 2f, cy, TEXT_S, 1f, orange = true, tabular = false)
    }

    private fun placeholders(canvas: Canvas, size: Float, alpha: Float) {
        val r = size / 2f
        dial.drawSlot(canvas, size, r, r - r * LINE_GAP, r * 0.62f, r * 0.07f, alpha)
        dial.drawSlot(canvas, size, r, r + r * LINE_GAP, r * 0.62f, r * 0.07f, alpha)
    }

    private fun accuracy(canvas: Canvas, size: Float, spread: Float, alpha: Float) {
        val r = size / 2f
        dial.drawTarget(canvas, size, r, r + r * ACC_Y, r * (0.05f + 0.07f * spread), alpha)
    }

    companion object {
        private const val TEXT_S = 0.54f
        private const val LINE_GAP = 0.2f
        private const val ACC_Y = 0.6f
        private const val BUTTON_Y = 0.52f
        private const val BUTTON_R = 0.15f
    }
}
