package com.bunnyos.charging

import android.app.AlarmManager
import android.content.Context
import android.content.IntentFilter
import android.graphics.Bitmap
import android.os.BatteryManager
import android.text.format.DateFormat
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import com.bunnyos.friends.FriendModel
import com.bunnyos.friends.Wardrobe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.roundToInt

/** Night sky shown on the charger, hosted by [ChargingOverlay]. A tap lights it up; it never shows anything else. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ChargingScreen(awake: Boolean, glow: ChargingPolicy.Glow, onTap: () -> Unit, onExit: () -> Unit) {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // With the watch screen off this window can still be visible on the always-on display.
    LaunchedEffect(awake) {
        val period = if (awake) ChargingPolicy.REDRAW_MILLIS else ChargingPolicy.DOZE_REDRAW_MILLIS
        while (true) {
            now = System.currentTimeMillis()
            delay(period - now % period)
        }
    }
    val is24 = DateFormat.is24HourFormat(context)
    val accent = remember { systemAccent(context) }
    val battery = remember(now / 20_000) { readBattery(context) }
    val alarmAt = remember(now / 60_000) {
        context.getSystemService(AlarmManager::class.java).nextAlarmClock?.triggerTime ?: 0L
    }

    Box(
        Modifier.fillMaxSize()
            .background(Color.Black)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() }, indication = null,
                onClick = onTap,
                onLongClick = onExit,
            )
            .semantics { contentDescription = "Tap to light up. Long press to leave" },
    ) {
        NightScene(awake, glow, now, is24, accent, battery, alarmAt)
    }
}

private class Battery(val percent: Int, val charging: Boolean)

private fun readBattery(context: Context): Battery {
    val sticky = context.registerReceiver(null, IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
    val level = sticky?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = sticky?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
    val plugged = (sticky?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
    return Battery(if (level < 0) 0 else (level * 100f / scale).roundToInt(), plugged)
}

/** Material You accent when the system provides one, a warm lamp colour otherwise. */
private fun systemAccent(context: Context): Int =
    if (android.os.Build.VERSION.SDK_INT >= 31) context.getColor(android.R.color.system_accent1_200) else 0xffffd79a.toInt()

/**
 * A night sky over the sleeping Friend. The moon is the battery: it waxes from a sliver to full as the
 * watch charges, and one star comes out for every ten percent. Everything moves only when [now] does.
 */
@Composable
private fun NightScene(awake: Boolean, glow: ChargingPolicy.Glow, now: Long, is24: Boolean, accent: Int, battery: Battery, alarmAt: Long) {
    val time = LocalDateTime.ofInstant(Instant.ofEpochMilli(now), ZoneId.systemDefault())
    val bright = Color(ChargingPolicy.dim(accent, glow.time))
    val soft = Color(ChargingPolicy.dim(accent, glow.detail))
    val alarm = ChargingPolicy.alarmText(alarmAt, Instant.ofEpochMilli(now), ZoneId.systemDefault(), is24)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = maxWidth
        val (dx, dy) = ChargingPolicy.drift(now / 1000.0)
        val range = w * .045f
        Box(Modifier.fillMaxSize().offset(range * dx, range * dy)) {
            Sky(glow, accent, battery.percent, if (awake) now / 1000.0 else null)
            Box(Modifier.align(Alignment.TopCenter).offset(y = w * .362f)) {
                androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                        Bolt(w * .058f, bright, battery.charging)
                        BasicText("${battery.percent}%", Modifier.offset(x = 3.dp),
                            style = TextStyle(color = bright, fontSize = (w.value * .082f).sp, fontWeight = FontWeight.Medium))
                    }
                    androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                        BasicText(
                            "${ChargingPolicy.hourText(time.hour, is24)}:${ChargingPolicy.minuteText(time.minute)}" +
                                (ChargingPolicy.meridiem(time.hour, is24)?.let { " $it" } ?: ""),
                            style = TextStyle(color = soft, fontSize = (w.value * .062f).sp, fontWeight = FontWeight.Medium),
                        )
                        if (alarm != null) {
                            Box(Modifier.size(w * .045f))
                            Bell(w * .046f, soft)
                            BasicText(alarm, Modifier.offset(x = 3.dp),
                                style = TextStyle(color = soft, fontSize = (w.value * .062f).sp, fontWeight = FontWeight.Medium))
                        }
                    }
                }
            }
            Box(Modifier.align(Alignment.TopCenter).offset(y = w * .548f)) { SleepingFriend(w * .32f, awake, glow) }
            Bed(glow, accent, if (awake) ChargingPolicy.snores(now / 1000) else 0)
        }
    }
}

/** Moon, stars and the pillow, all behind the Friend. [seconds] is null while nothing should twinkle. */
@Composable
private fun Sky(glow: ChargingPolicy.Glow, accent: Int, percent: Int, seconds: Double?) {
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width
        val lit = ChargingPolicy.starsLit(percent)
        ChargingPolicy.STARS.forEachIndexed { i, star ->
            val at = Offset(w * star.x, w * star.y)
            if (i >= lit) return@forEachIndexed drawCircle(Color(ChargingPolicy.dim(accent, glow.detail * .55f)), w * .006f, at)
            val shine = if (seconds == null) .85f else ChargingPolicy.twinkle(i, seconds)
            val r = w * star.size
            val p = Path().apply {
                moveTo(at.x, at.y - r)
                quadraticBezierTo(at.x, at.y, at.x + r, at.y)
                quadraticBezierTo(at.x, at.y, at.x, at.y + r)
                quadraticBezierTo(at.x, at.y, at.x - r, at.y)
                quadraticBezierTo(at.x, at.y, at.x, at.y - r)
                close()
            }
            drawPath(p, Color(ChargingPolicy.dim(accent, glow.time * shine)))
            drawCircle(Color(ChargingPolicy.dim(accent, glow.time * shine)), r * .3f, at)
        }

        val c = Offset(w * .5f, w * .215f)
        val r = w * .125f
        drawCircle(Brush.radialGradient(listOf(Color(accent).copy(alpha = .16f * glow.time), Color.Transparent), c, r * 1.75f), r * 1.75f, c)
        drawCircle(Color(ChargingPolicy.dim(accent, glow.detail * .34f)), r, c)
        rotate(-24f, c) {
            // Right half of the disc, closed by the terminator: an ellipse that crosses the middle at half charge.
            val k = 1f - 2f * ChargingPolicy.moonLit(percent)
            val moon = Path().apply {
                moveTo(c.x, c.y - r)
                arcTo(Rect(c.x - r, c.y - r, c.x + r, c.y + r), -90f, 180f, false)
                val half = kotlin.math.abs(k) * r
                if (half < 1f) lineTo(c.x, c.y - r)
                else arcTo(Rect(c.x - half, c.y - r, c.x + half, c.y + r), 90f, if (k > 0) -180f else 180f, false)
                close()
            }
            drawPath(moon, Color(ChargingPolicy.dim(accent, glow.time)))
            clipPath(moon) {
                val crater = Color(ChargingPolicy.dim(accent, glow.time * .8f))
                drawCircle(crater, r * .2f, Offset(c.x + r * .38f, c.y - r * .34f))
                drawCircle(crater, r * .13f, Offset(c.x + r * .58f, c.y + r * .3f))
                drawCircle(crater, r * .16f, Offset(c.x - r * .3f, c.y + r * .36f))
                drawCircle(crater, r * .1f, Offset(c.x - r * .42f, c.y - r * .4f))
            }
        }

        drawOval(Color(ChargingPolicy.dim(accent, glow.detail * .8f)), Offset(w * .27f, w * .7f), Size(w * .46f, w * .2f))
    }
}

/** The blanket pulled up to the Friend's chin, and the snore drifting off it. */
@Composable
private fun Bed(glow: ChargingPolicy.Glow, accent: Int, snores: Int) {
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width
        // Wider than the dial so the slow drift never shows an edge.
        drawOval(Color(ChargingPolicy.dim(accent, glow.detail * .95f)), Offset(-w * .14f, w * .825f), Size(w * 1.28f, w * .7f))
        drawOval(Color(ChargingPolicy.dim(accent, glow.detail * .5f)), Offset(-w * .16f, w * .865f), Size(w * 1.32f, w * .7f))
        val ink = Color(ChargingPolicy.dim(accent, glow.detail))
        for (i in 0 until snores) {
            val s = w * (.03f + .011f * i)
            val x = w * (.7f + .045f * i)
            val y = w * (.69f - .05f * i)
            val z = Path().apply { moveTo(x, y); lineTo(x + s, y); lineTo(x, y + s); lineTo(x + s, y + s) }
            drawPath(z, ink, style = Stroke(s * .2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
private fun Bolt(size: androidx.compose.ui.unit.Dp, color: Color, on: Boolean) {
    Canvas(Modifier.size(size * .72f, size)) {
        val w = this.size.width
        val h = this.size.height
        val p = Path().apply {
            moveTo(w * .62f, 0f); lineTo(w * .08f, h * .58f); lineTo(w * .46f, h * .58f)
            lineTo(w * .36f, h); lineTo(w * .92f, h * .38f); lineTo(w * .54f, h * .38f); close()
        }
        if (on) drawPath(p, color) else drawPath(p, color, style = Stroke(w * .1f, join = StrokeJoin.Round))
    }
}

@Composable
private fun Bell(size: androidx.compose.ui.unit.Dp, color: Color) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val p = Path().apply {
            moveTo(w * .14f, h * .78f)
            cubicTo(w * .3f, h * .66f, w * .26f, h * .5f, w * .26f, h * .42f)
            cubicTo(w * .26f, h * .2f, w * .38f, h * .12f, w * .5f, h * .12f)
            cubicTo(w * .62f, h * .12f, w * .74f, h * .2f, w * .74f, h * .42f)
            cubicTo(w * .74f, h * .5f, w * .7f, h * .66f, w * .86f, h * .78f)
            close()
        }
        drawPath(p, color)
        drawCircle(color, w * .09f, Offset(w * .5f, h * .9f))
    }
}

@Composable
private fun SleepingFriend(size: androidx.compose.ui.unit.Dp, awake: Boolean, glow: ChargingPolicy.Glow) {
    val context = LocalContext.current
    val px = with(LocalDensity.current) { size.roundToPx() }
    val art = remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(px) {
        art.value = withContext(Dispatchers.Default) {
            val prefs = context.getSharedPreferences("bunnyos_friends", Context.MODE_PRIVATE)
            val look = Wardrobe.load { prefs.getString(it, null) }.look
            val side = px * 2
            Bitmap.createBitmap(FriendModel(look, sleeping = true).sleepingHead().thumbnail(side), side, side, Bitmap.Config.ARGB_8888)
        }
    }
    var breathing by remember { mutableStateOf(1f) }
    LaunchedEffect(awake) {
        while (awake) {
            breathing = ChargingPolicy.breath(System.currentTimeMillis() / 1000.0)
            delay(ChargingPolicy.BREATH_FRAME_MILLIS)
        }
    }
    // Until the clock is lit, the Friend is shown at about a third of full brightness.
    val night = remember { ColorFilter.colorMatrix(ColorMatrix().apply { setToScale(.34f, .32f, .3f, 1f) }) }
    // Breathing moves the finished layer, so the picture itself is drawn once.
    Canvas(Modifier.size(size).graphicsLayer {
        scaleX = breathing
        scaleY = breathing
        transformOrigin = TransformOrigin(.5f, 1f)
        compositingStrategy = CompositingStrategy.Offscreen
    }) {
        val image = art.value?.asImageBitmap() ?: return@Canvas
        drawImage(image, dstSize = IntSize(this.size.width.roundToInt(), this.size.height.roundToInt()), colorFilter = if (glow == ChargingPolicy.Glow.NIGHT) night else null)
    }
}
