package com.bunnyos.parent

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import com.bunnyos.Accent
import com.bunnyos.ootd.fontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The parent's way into the watch's own settings: two quick presses of the side button, then the PIN. This is the one
 * door out of bunnyOS, asked for by a parent; nothing a child is shown leads here. bunnyOS stays the home screen, so
 * leaving the settings comes back to it.
 */
class ParentPadActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        val pin = ParentPin(this)
        if (!pin.isSet) { finish(); return }
        setContent { ParentPad(pin, ::openWatchSettings, ::finish) }
    }

    /** Left for another screen or the dark: half a PIN is not kept. */
    override fun onStop() {
        super.onStop()
        finish()
    }

    /** False when this watch has its settings switched off (tools/lockdown.sh). */
    private fun openWatchSettings(): Boolean = try {
        startActivity(Intent().setComponent(SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        finish()
        true
    } catch (e: ActivityNotFoundException) {
        Log.w("bunnyOS.parent", "the watch's settings are switched off")
        false
    }

    companion object {
        private val SETTINGS = ComponentName("com.google.android.apps.wearable.settings", "com.google.android.clockwork.settings.MainSettingsActivity")

        /** Opens the pad, if there is a PIN to ask for. */
        fun open(context: Context) {
            if (!ParentPin(context).isSet) return
            context.startActivity(Intent(context, ParentPadActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

private val paper = Color(0xFFF2ECE1)
private val button = Color(0xFFFFFCF5)
private val ink = Color(0xFF1E1B19)
private const val IDLE_MS = 20_000L

@Composable
private fun ParentPad(pin: ParentPin, onRight: () -> Boolean, onLeave: () -> Unit) {
    val scope = rememberCoroutineScope()
    val font = fontFamily(androidx.compose.ui.platform.LocalContext.current)
    val shake = remember { Animatable(0f) }
    var typed by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var lockedFor by remember { mutableLongStateOf(pin.lockedFor) }
    var settingsOff by remember { mutableStateOf(false) }
    var touches by remember { mutableIntStateOf(0) }
    LaunchedEffect(touches) { delay(IDLE_MS); onLeave() }
    LaunchedEffect(lockedFor > 0) { while (lockedFor > 0) { delay(250); lockedFor = pin.lockedFor } }

    fun check() {
        if (checking || typed.isEmpty()) return
        checking = true
        scope.launch {
            val answer = withContext(Dispatchers.Default) { pin.check(typed) }
            if (answer == ParentPin.Answer.RIGHT) {
                if (!onRight()) settingsOff = true
            } else {
                for (x in listOf(-1f, 1f, -0.7f, 0.5f, 0f)) shake.animateTo(x, androidx.compose.animation.core.tween(60))
                lockedFor = pin.lockedFor
            }
            typed = ""
            checking = false
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(paper), contentAlignment = Alignment.Center) {
        // sized from the screen (a Pixel Watch 2 is 192 dp across), so the corner keys stay inside the round edge
        val unit = minOf(maxWidth, maxHeight) / 192f
        val density = LocalDensity.current
        fun style(size: Float, color: Color) = with(density) { TextStyle(color = color, fontSize = (unit * size).toSp(), lineHeight = (unit * size * 1.25f).toSp(), fontFamily = font, textAlign = TextAlign.Center) }
        val message = if (settingsOff) "Settings are switched off\non this watch" else if (lockedFor > 0) "Try again in\n${(lockedFor + 999) / 1000} seconds" else null
        if (message != null) { BasicText(message, style = style(17f, ink)); return@BoxWithConstraints }

        Canvas(Modifier.fillMaxSize().graphicsLayer { translationX = shake.value * unit.toPx() * 9f }) {
            val step = unit.toPx() * 10f
            for (i in typed.indices) drawCircle(ink, unit.toPx() * 3f, Offset(center.x + (i - (typed.length - 1) / 2f) * step, unit.toPx() * 17f))
        }
        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", DELETE, "0", ENTER)
        keys.forEachIndexed { i, key ->
            Key(key, unit, style(19f, ink), Modifier.offset(unit * ((i % 3 - 1) * 43f), unit * (i / 3 * 38.5f - 50f))) {
                touches++
                if (checking) return@Key
                when (key) {
                    DELETE -> typed = typed.dropLast(1)
                    ENTER -> check()
                    else -> if (typed.length < ParentPin.LONGEST) typed += key
                }
            }
        }
    }
}

private const val DELETE = "Delete"
private const val ENTER = "Enter"

@Composable
private fun Key(key: String, unit: Dp, style: TextStyle, modifier: Modifier, onClick: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    val down by touch.collectIsPressedAsState()
    val fill = if (key == ENTER) Color(Accent.base) else if (key == DELETE) Color.Transparent else button
    Box(
        modifier.size(unit * 35f).graphicsLayer { val s = if (down) 0.9f else 1f; scaleX = s; scaleY = s }
            .clip(CircleShape).background(fill)
            .semantics { contentDescription = key }
            .clickable(touch, null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (key != DELETE && key != ENTER) { BasicText(key, style = style); return@Box }
        Canvas(Modifier.size(unit * 14f)) {
            val w = unit.toPx() * 2.6f
            val lines = if (key == ENTER) listOf(0.08f to 0.55f, 0.38f to 0.84f, 0.95f to 0.2f) else listOf(0.5f to 0.1f, 0.1f to 0.5f, 0.5f to 0.9f)
            val color = if (key == ENTER) Color(Accent.onBase) else ink
            lines.zipWithNext { a, b -> drawLine(color, Offset(a.first * size.width, a.second * size.height), Offset(b.first * size.width, b.second * size.height), w, StrokeCap.Round) }
            if (key == DELETE) drawLine(color, Offset(0.1f * size.width, size.height / 2f), Offset(0.95f * size.width, size.height / 2f), w, StrokeCap.Round)
        }
    }
}
