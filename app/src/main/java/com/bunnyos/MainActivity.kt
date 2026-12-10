package com.bunnyos

import android.os.Bundle
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.rotary.onRotaryScrollEvent

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setImmersive()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = Unit
        })
        setContent { BunnyWorld() }
    }

    override fun onResume() {
        super.onResume()
        setImmersive()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        setImmersive()
    }

    private fun setImmersive() {
        window.decorView.systemUiVisibility = (
            android.view.View.SYSTEM_UI_FLAG_FULLSCREEN or
                android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            )
    }
}

@androidx.compose.runtime.Composable
private fun BunnyWorld() {
    var mood by remember { mutableIntStateOf(0) }
    var turn by remember { mutableIntStateOf(0) }
    var showDiagnostics by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val context = LocalContext.current
    val battery = context.getSystemService(android.os.BatteryManager::class.java)
        .getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
    val freeMemory = Runtime.getRuntime().freeMemory() / (1024 * 1024)

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(focusRequester)
            .focusable()
            .onRotaryScrollEvent {
                turn = (turn + if (it.verticalScrollPixels > 0) 1 else -1).coerceIn(-3, 3)
                true
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { mood = (mood + 1) % 3 },
                    onLongPress = { if (BuildConfig.DEBUG) showDiagnostics = !showDiagnostics }
                )
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val unit = size.minDimension
            drawRect(Color(0xFF101C30))
            drawCircle(Color(0xFF1B3150), radius = unit * 0.42f, center = Offset(cx, cy))
            drawCircle(Color(0xFF233C5A), radius = unit * 0.34f, center = Offset(cx, cy + unit * 0.035f))

            val earTilt = turn * unit * 0.008f
            val leftEar = Path().apply {
                moveTo(cx - unit * 0.16f, cy - unit * 0.13f)
                quadraticTo(cx - unit * 0.28f - earTilt, cy - unit * 0.43f, cx - unit * 0.08f, cy - unit * 0.25f)
                close()
            }
            val rightEar = Path().apply {
                moveTo(cx + unit * 0.02f, cy - unit * 0.25f)
                quadraticTo(cx + unit * 0.23f + earTilt, cy - unit * 0.48f, cx + unit * 0.15f, cy - unit * 0.12f)
                close()
            }
            drawPath(leftEar, Color(0xFFE9DCCB))
            drawPath(rightEar, Color(0xFFE9DCCB))
            drawPath(leftEar, Color(0xFF9F8E84), style = Stroke(width = unit * 0.012f))
            drawPath(rightEar, Color(0xFF9F8E84), style = Stroke(width = unit * 0.012f))
            drawOval(Color(0xFFF5EBDD), topLeft = Offset(cx - unit * 0.22f, cy - unit * 0.26f), size = Size(unit * 0.44f, unit * 0.49f))
            if (mood == 2) {
                drawLine(Color(0xFF263449), Offset(cx - unit * 0.095f, cy - unit * 0.045f), Offset(cx - unit * 0.055f, cy - unit * 0.045f), unit * 0.009f)
                drawLine(Color(0xFF263449), Offset(cx + unit * 0.055f, cy - unit * 0.045f), Offset(cx + unit * 0.095f, cy - unit * 0.045f), unit * 0.009f)
            } else {
                drawCircle(Color(0xFF263449), unit * 0.018f, Offset(cx - unit * 0.075f, cy - unit * 0.045f))
                drawCircle(Color(0xFF263449), unit * 0.018f, Offset(cx + unit * 0.075f, cy - unit * 0.045f))
            }
            drawCircle(Color(0xFFE79591), unit * 0.026f, Offset(cx, cy + unit * 0.015f))
            if (mood == 1) {
                drawArc(Color(0xFF765E5A), 20f, 140f, false, Offset(cx - unit * 0.045f, cy + unit * 0.015f), Size(unit * 0.09f, unit * 0.07f), style = Stroke(unit * 0.009f))
            } else {
                drawLine(Color(0xFF765E5A), Offset(cx - unit * 0.035f, cy + unit * 0.065f), Offset(cx + unit * 0.035f, cy + unit * 0.065f), unit * 0.008f)
            }
            drawCircle(Color(0xFFFFD88A), unit * 0.014f, Offset(cx - unit * 0.28f, cy + unit * 0.25f))
            drawCircle(Color(0xFFFFD88A), unit * 0.01f, Offset(cx + unit * 0.29f, cy + unit * 0.17f))
            if (BuildConfig.DEBUG && showDiagnostics) {
                drawRect(Color(0xCC08111F), Offset(unit * 0.12f, unit * 0.12f), Size(unit * 0.76f, unit * 0.15f))
                drawCircle(Color(0xFF75D6C2), unit * 0.018f, Offset(unit * 0.17f, unit * 0.19f))
                drawLine(Color.White, Offset(unit * 0.23f, unit * 0.19f), Offset(unit * 0.69f, unit * 0.19f), unit * 0.008f)
            }
        }
        if (BuildConfig.DEBUG && showDiagnostics) {
            BasicText(
                text = "HOME · MOOD $mood · CROWN $turn\nRAM ${freeMemory} MB · BATTERY $battery%\nMIC OFF · AUDIO OFF · AI OFF · ERR 0",
                modifier = Modifier.fillMaxWidth(0.7f).align(Alignment.TopCenter).padding(top = 24.dp),
                style = TextStyle(color = Color.White, fontSize = 10.sp, textAlign = TextAlign.Center)
            )
        }
    }
}
