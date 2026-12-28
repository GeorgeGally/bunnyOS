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
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.waitForUpOrCancellation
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Velocity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.bunnyos.settings.SettingsNav
import com.bunnyos.settings.SettingsStep
import com.bunnyos.settings.WatchSystem
import com.bunnyos.face.ClockDial
import kotlinx.coroutines.delay
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Where am I: a cartoon Earth to turn with a finger, with a pin where the watch is. A tap dives in
 * to the pin and shows the coordinates; another comes back out. A place the Friend was asked about
 * ([PlaceNav]) is shown first, with or without location; a tap or back returns from it. Location comes from the watch
 * itself (GPS, or the fused provider when present), is read only while this page is on screen, and
 * is never sent, stored or shared by it. (A parent can have the watch's place sent: com.bunnyos.track.)
 */
@Composable
fun LocationScreen(active: Boolean) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(hasPermission(context)) }
    var enabled by remember { mutableStateOf(locationOn(context)) }
    var fix by remember { mutableStateOf<Location?>(null) }
    val view = LocalView.current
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

    val fontScale = LocalDensity.current.fontScale
    val calm = remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val scene = remember { LocationScene() }
    val globe = remember { GlobeArt(context) }
    val motion = remember(active) { GlobeMotion() }
    val ready = granted && enabled
    val place = PlaceNav.wanted
    // a place needs no location to be shown
    val globeUp = ready || place != null

    // seconds on screen; it only runs while the page is seen, at about 30 frames a second unless
    // the globe is being handled
    var t by remember { mutableStateOf(0f) }
    var step by remember { mutableStateOf(0f) }
    var handled by remember { mutableStateOf(false) }
    LaunchedEffect(active, resumed) {
        if (!active || !resumed) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            if (!handled && motion.settled) delay(IDLE_GAP_MS)
            withFrameNanos {
                step = ((it - last) / 1e9f).coerceAtMost(0.05f)
                last = it
                motion.step(step, calm)
                t += step
            }
        }
    }
    // an old remembered position only counts if nothing better turns up in a few seconds
    val waited = t > STALE_WAIT_S
    LaunchedEffect(motion, fix, waited) {
        val f = fix ?: return@LaunchedEffect
        val age = (SystemClock.elapsedRealtimeNanos() - f.elapsedRealtimeNanos) / 1e9
        if (motion.placed || age < FRESH_S || waited) motion.place(f.latitude, f.longitude)
    }

    LaunchedEffect(motion, active, resumed, place) { if (active && resumed && place != null && motion.shown != place) motion.show(place) }
    // gone to another page: the next visit is to the child's own place again
    DisposableEffect(active) { onDispose { if (active) PlaceNav.wanted = null } }
    fun leavePlace() {
        if (motion.showing) motion.tap()
        PlaceNav.wanted = null
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }
    BackHandler(active && place != null) { leavePlace() }

    fun tapped(at: Offset, size: Float) {
        if (place != null) { leavePlace(); return }
        if (ready) {
            if (motion.tap()) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            return
        }
        if (!scene.buttonHit(at.x, at.y, size)) return
        if (granted) { if (WatchSystem.setLocation(context, true)) enabled = true else SettingsNav.open(SettingsStep.SETUP) }
        else if (scene.asked) openAppSettings(context)
        else { scene.asked = true; ask.launch(PRECISE_LOCATION) }
    }

    Canvas(
        Modifier
            .fillMaxSize()
            .semantics {
                contentDescription = place?.name ?: fix?.takeIf { ready }?.let { "You are at ${GlobeWords.latitude(it.latitude)}, ${GlobeWords.longitude(it.longitude)}" }
                    ?: if (ready) "Finding you" else "Turn on location"
            }
            .pointerInput(ready, motion, place) {
                val size = minOf(size.width, size.height).toFloat()
                val radius = globe.radius(size)
                val speed = VelocityTracker()
                awaitEachGesture {
                    val down = awaitFirstDown()
                    // a drag that starts on the globe turns it; one from the space around it, or
                    // anywhere once zoomed in, is left for moving between pages
                    val onGlobe = globeUp && motion.turnable && (down.position - Offset(size / 2f, size / 2f)).getDistance() <= radius
                    if (!onGlobe) {
                        waitForUpOrCancellation()?.let { tapped(it.position, size) }
                        return@awaitEachGesture
                    }
                    var over = Offset.Zero
                    val start = awaitTouchSlopOrCancellation(down.id) { change, past -> change.consume(); over = past }
                    if (start == null) {
                        // lifted without moving; anything else took the touch away
                        val up = currentEvent.changes.firstOrNull { it.id == down.id }
                        if (up == null || !up.changedToUp()) return@awaitEachGesture
                        val moved = up.position - down.position
                        if (moved.getDistance() <= viewConfiguration.touchSlop) tapped(up.position, size)
                        else {
                            // a flick so quick that only its two ends were seen
                            val s = ((up.uptimeMillis - down.uptimeMillis) / 1000f).coerceAtLeast(0.03f)
                            motion.grab()
                            motion.drag(moved.x / radius, moved.y / radius)
                            motion.release(moved.x / radius / s, moved.y / radius / s)
                        }
                        return@awaitEachGesture
                    }
                    speed.resetTracking()
                    speed.addPointerInputChange(start)
                    handled = true
                    motion.grab()
                    motion.drag(over.x / radius, over.y / radius)
                    try {
                        val ended = drag(start.id) {
                            val d = it.positionChange()
                            motion.drag(d.x / radius, d.y / radius)
                            speed.addPointerInputChange(it)
                            it.consume()
                        }
                        val v = if (ended) speed.calculateVelocity() else Velocity.Zero
                        motion.release(v.x / radius, v.y / radius)
                    } finally {
                        motion.release(0f, 0f)
                        handled = false
                    }
                }
            }
    ) {
        val now = t
        drawIntoCanvas {
            if (globeUp) globe.draw(it.nativeCanvas, size.minDimension, motion, now, step, System.currentTimeMillis(), fontScale, asked = place != null)
            else scene.draw(it.nativeCanvas, size.minDimension, now)
        }
    }
}

/** A remembered position older than this is not trusted straight away... */
private const val FRESH_S = 10.0
/** ...unless nothing fresher has come after this long. */
private const val STALE_WAIT_S = 6f
/** Skips every other frame while the globe only drifts. */
private const val IDLE_GAP_MS = 20L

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

/** The page before location is allowed or switched on: the clock's dial with one big button. */
class LocationScene {
    private val dial = ClockDial()
    /** True once the system permission dialog has been shown; a second tap opens app settings. */
    var asked = false

    fun buttonHit(x: Float, y: Float, size: Float): Boolean {
        val r = size / 2f
        return hypot(x - r, y - (r + r * BUTTON_Y)) <= r * BUTTON_R * 1.4f
    }

    fun draw(canvas: Canvas, size: Float, t: Float) {
        val r = size / 2f
        // the system colour itself, with the button in the Friend's candy
        dial.ground = com.bunnyos.Accent.base
        dial.drawDial(canvas, size, analog = 0f, night = 0f)
        // soft pills where the numbers would be, and the button breathing below them
        dial.drawSlot(canvas, size, r, r - r * LINE_GAP, r * 0.62f, r * 0.07f, 0.35f)
        dial.drawSlot(canvas, size, r, r + r * LINE_GAP, r * 0.62f, r * 0.07f, 0.35f)
        val breathe = 0.5f + 0.5f * sin(t * 2.2f)
        dial.drawButton(canvas, size, r, r + r * BUTTON_Y, r * BUTTON_R * (1f + 0.04f * breathe), true, ClockDial.ICON_PLAY, 1f)
    }

    private companion object {
        const val LINE_GAP = 0.2f
        const val BUTTON_Y = 0.52f
        const val BUTTON_R = 0.15f
    }
}
