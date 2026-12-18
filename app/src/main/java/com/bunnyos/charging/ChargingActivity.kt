package com.bunnyos.charging

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.os.BatteryManager
import android.os.Bundle
import android.text.format.DateFormat
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import java.util.Locale
import kotlin.math.roundToInt

/** Dim night clock shown on the charger in place of Google's charging screen. */
class ChargingActivity : ComponentActivity() {
    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            ChargingTrigger.onUnplugged()
            finishAndRemoveTask()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes = window.attributes.also { it.screenBrightness = ChargingPolicy.NIGHT_BRIGHTNESS }
        ChargingTrigger.current = this
        setContent {
            ChargingScreen(
                setTorch = { on ->
                    window.attributes = window.attributes.also {
                        it.screenBrightness = if (on) ChargingPolicy.TORCH_BRIGHTNESS else ChargingPolicy.NIGHT_BRIGHTNESS
                    }
                },
                onExit = {
                    ChargingTrigger.dismissedThisCharge = true
                    // Leave for bunnyOS itself, not for Google's screen waiting underneath.
                    startActivity(Intent(this, com.bunnyos.MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION))
                    finishAndRemoveTask()
                },
            )
        }
    }

    override fun onStart() {
        super.onStart()
        ChargingTrigger.showing = true
        val filter = IntentFilter(Intent.ACTION_POWER_DISCONNECTED)
        registerReceiver(unplugged, filter, Context.RECEIVER_EXPORTED)
        // Unplugged while we were stopped: nothing left to show.
        if (!ChargingTrigger.isPlugged(this)) finishAndRemoveTask()
    }

    override fun onStop() {
        ChargingTrigger.showing = false
        unregisterReceiver(unplugged)
        super.onStop()
    }

    override fun onDestroy() {
        if (ChargingTrigger.current === this) ChargingTrigger.current = null
        super.onDestroy()
    }
}

private const val INK = 0xffffffff.toInt()

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChargingScreen(setTorch: (Boolean) -> Unit, onExit: () -> Unit) {
    val context = LocalContext.current
    var torch by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(ChargingPolicy.REDRAW_MILLIS - now % ChargingPolicy.REDRAW_MILLIS)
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
            .background(if (torch) Color.White else Color.Black)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() }, indication = null,
                onClick = { torch = !torch; setTorch(torch) },
                onLongClick = onExit,
            )
            .semantics { contentDescription = if (torch) "Light on. Tap to turn off. Long press to leave" else "Tap for light. Long press to leave" },
    ) {
        if (!torch) NightClock(now, is24, accent, battery, alarmAt)
    }
}

private class Battery(val percent: Int, val charging: Boolean)

private fun readBattery(context: Context): Battery {
    val sticky = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val level = sticky?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = sticky?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
    val plugged = (sticky?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
    return Battery(if (level < 0) 0 else (level * 100f / scale).roundToInt(), plugged)
}

/** Material You accent when the system provides one, a warm lamp colour otherwise. */
private fun systemAccent(context: Context): Int =
    if (android.os.Build.VERSION.SDK_INT >= 31) context.getColor(android.R.color.system_accent1_200) else 0xffffd79a.toInt()

@Composable
private fun NightClock(now: Long, is24: Boolean, accent: Int, battery: Battery, alarmAt: Long) {
    val local = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault())
    val time = LocalDateTime.ofInstant(Instant.ofEpochMilli(now), ZoneId.systemDefault())
    val bright = Color(ChargingPolicy.dim(accent, .62f))
    val soft = Color(ChargingPolicy.dim(accent, .36f))
    val alarm = ChargingPolicy.alarmText(alarmAt, Instant.ofEpochMilli(now), ZoneId.systemDefault(), is24)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = maxWidth
        val (dx, dy) = ChargingPolicy.drift(now / 1000.0)
        val range = w * .045f
        Box(Modifier.fillMaxSize().offset(range * dx, range * dy)) {
            Box(Modifier.align(Alignment.TopCenter).offset(y = w * .075f)) { SleepingFriend(w * .31f) }
            Box(Modifier.align(Alignment.Center).offset(y = w * .02f)) {
                androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.Bottom) {
                        BasicText(
                            "${ChargingPolicy.hourText(time.hour, is24)}:${ChargingPolicy.minuteText(time.minute)}",
                            style = TextStyle(color = bright, fontSize = (w.value * .245f).sp, fontWeight = FontWeight.Light,
                                letterSpacing = 0.sp, textAlign = TextAlign.Center),
                        )
                        ChargingPolicy.meridiem(time.hour, is24)?.let {
                            BasicText(it, Modifier.offset(x = 4.dp, y = (-8).dp),
                                style = TextStyle(color = soft, fontSize = (w.value * .075f).sp, fontWeight = FontWeight.Medium))
                        }
                    }
                    BasicText(
                        ChargingPolicy.dateText(local.toLocalDate(), Locale.getDefault()),
                        style = TextStyle(color = soft, fontSize = (w.value * .068f).sp, fontWeight = FontWeight.Normal),
                    )
                }
            }
            androidx.compose.foundation.layout.Row(
                Modifier.align(Alignment.BottomCenter).offset(y = -(w * .105f)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Bolt(w * .05f, soft, battery.charging)
                BasicText("${battery.percent}%", Modifier.offset(x = 3.dp),
                    style = TextStyle(color = soft, fontSize = (w.value * .068f).sp, fontWeight = FontWeight.Medium))
                if (alarm != null) {
                    Box(Modifier.size(w * .05f))
                    Bell(w * .05f, soft)
                    BasicText(alarm, Modifier.offset(x = 3.dp),
                        style = TextStyle(color = soft, fontSize = (w.value * .068f).sp, fontWeight = FontWeight.Medium))
                }
            }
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
private fun SleepingFriend(size: androidx.compose.ui.unit.Dp) {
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
    LaunchedEffect(Unit) {
        while (true) {
            breathing = ChargingPolicy.breath(System.currentTimeMillis() / 1000.0)
            delay(ChargingPolicy.BREATH_FRAME_MILLIS)
        }
    }
    // Friend only ever shown at about a third of full brightness.
    val night = remember { ColorFilter.colorMatrix(ColorMatrix().apply { setToScale(.34f, .32f, .3f, 1f) }) }
    Canvas(Modifier.size(size)) {
        val image = art.value?.asImageBitmap() ?: return@Canvas
        withTransform({ scale(breathing, breathing, Offset(this.size.width / 2f, this.size.height)) }) {
            drawImage(image, dstSize = IntSize(this.size.width.roundToInt(), this.size.height.roundToInt()), colorFilter = night)
        }
    }
}
