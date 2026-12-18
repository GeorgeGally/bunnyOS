package com.bunnyos.find

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import com.bunnyos.talk.TalkApi
import com.bunnyos.talk.TalkStore

/**
 * The ring screen: bright, slowly pulsing (no strobe), over the lock screen at full brightness, so the watch is easy to spot
 * in a dark room. A tap anywhere means "found it". While it is showing, the app is in the foreground, so this is where the
 * watch looks up where it is (last known fix at once, a fresh one for up to 30 s) and sends that to the family server.
 */
class FindRingActivity : ComponentActivity() {
    private val main = Handler(Looper.getMainLooper())
    private var manager: LocationManager? = null
    private var last: FindFix? = null
    private val listener = LocationListener { send(it) }
    private val stopLocation = Runnable { manager?.removeUpdates(listener) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes = window.attributes.apply { screenBrightness = 1f }
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        val font = runCatching {
            FontFamily(androidx.compose.ui.text.font.Typeface(Typeface.Builder(assets, "fonts/Fredoka.ttf").setFontVariationSettings("'wght' 600, 'wdth' 100").build()))
        }.getOrDefault(FontFamily.Default)
        setContent {
            val command = FindRingService.ringing
            LaunchedEffect(command) { if (command == null) finish() }
            if (command != null) FindRingScreen(command.byLabel, font) { FindRingService.found(this) }
        }
    }

    override fun onResume() {
        super.onResume()
        locate()
    }

    override fun onPause() {
        super.onPause()
        main.removeCallbacks(stopLocation)
        manager?.removeUpdates(listener)
    }

    @SuppressLint("MissingPermission")
    private fun locate() {
        val granted = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val m = getSystemService(LocationManager::class.java)
        if (!granted || m == null || !m.isLocationEnabled) { report(null, off = true); return }
        manager = m
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && m.hasProvider(LocationManager.FUSED_PROVIDER)) add(LocationManager.FUSED_PROVIDER)
            if (m.isProviderEnabled(LocationManager.GPS_PROVIDER)) add(LocationManager.GPS_PROVIDER)
            if (m.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) add(LocationManager.NETWORK_PROVIDER)
        }
        if (providers.isEmpty()) { report(null, off = true); return }
        providers.mapNotNull { runCatching { m.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }?.let(::send)
        for (p in providers) runCatching { m.requestLocationUpdates(p, 2000L, 0f, listener, Looper.getMainLooper()) }
        main.removeCallbacks(stopLocation)
        main.postDelayed(stopLocation, 30_000)
    }

    private fun send(l: Location) {
        val fix = l.toFindFix()
        if (!FindLogic.better(fix, last)) return
        last = fix
        if (fix.accuracy <= 20f) { main.removeCallbacks(stopLocation); manager?.removeUpdates(listener) }
        report(fix, off = false)
    }

    private fun report(fix: FindFix?, off: Boolean) {
        val id = FindRingService.ringing?.id ?: return
        val app = applicationContext
        Thread {
            val token = TalkStore(app).identity()?.token ?: return@Thread
            val (b, c) = FindBattery.read(app)
            runCatching { TalkApi.request("find/$id/report", token, "POST", FindLogic.report("location", b, c, fix, off).toByteArray()) }
                .onFailure { Log.i("BunnyFind", "location report failed: ${it.javaClass.simpleName}") }
                .onSuccess { Log.i("BunnyFind", if (fix != null) "location sent (±${fix.accuracy.toInt()} m)" else "location off") }
        }.start()
    }
}

private val warm = Color(0xFFFF8A3D)
private val bright = Color(0xFFFFF3E0)
private val ink = Color(0xFF2A1708)

@androidx.compose.runtime.Composable
private fun FindRingScreen(by: String, font: FontFamily, onFound: () -> Unit) {
    val pulse = rememberInfiniteTransition(label = "find")
    // One gentle pulse a second: bright enough to spot, never a strobe.
    val k by pulse.animateFloat(0f, 1f, infiniteRepeatable(tween(500, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "glow")
    val press = remember { MutableInteractionSource() }
    BoxWithConstraints(
        Modifier.fillMaxSize().background(lerp(warm, bright, k))
            .clickable(press, null, role = Role.Button, onClickLabel = "Found it", onClick = onFound),
        contentAlignment = Alignment.Center,
    ) {
        // Sized from the screen (a Pixel Watch 2 is 192 dp across), not from the system font size, so the words always stay
        // inside the round edge: two short lines, the wider one nearer the middle.
        val unit = minOf(maxWidth, maxHeight) / 192f
        val text = with(LocalDensity.current) { (unit * 16f).toSp() }
        val line = with(LocalDensity.current) { (unit * 19f).toSp() }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            BasicText("$by is\nlooking for me!", style = TextStyle(color = ink, fontSize = text, fontFamily = font, textAlign = TextAlign.Center, lineHeight = line))
            Spacer(Modifier.height(unit * 12f))
            Box(
                Modifier.size(unit * 84f).scale(1f + 0.06f * k).clip(CircleShape).background(ink)
                    .clickable(press, null, role = Role.Button, onClick = onFound),
                contentAlignment = Alignment.Center,
            ) {
                BasicText("Found it", style = TextStyle(color = bright, fontSize = text, fontFamily = font, textAlign = TextAlign.Center))
            }
        }
    }
}
