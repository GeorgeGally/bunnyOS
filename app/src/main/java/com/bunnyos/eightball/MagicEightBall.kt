package com.bunnyos.eightball

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import com.bunnyos.location.rememberResumed
import kotlin.random.Random
import kotlinx.coroutines.delay

private val answers = listOf(
    "It is\ncertain", "It is so", "Yes,\nindeed", "Definitely", "Count\non it",
    "Looks\ngood", "Likely", "Signs say\nyes", "Yes", "Sure thing",
    "Ask again\nlater", "Too soon\nto tell", "Try again", "Unclear", "Wait a bit",
    "Doubtful", "Looks\nunlikely", "My reply\nis no", "No", "Don't count\non it",
)

@Composable
internal fun MagicEightBall(active: Boolean) {
    val awake = rememberResumed() && active
    val context = LocalContext.current
    val scene = remember(context) { EightBallScene(context.assets) }
    val intro = remember { Animatable(1f) }
    val opening = intro.value > 0f
    LaunchedEffect(awake) {
        intro.snapTo(1f)
        if (awake) {
            delay(3_000)
            intro.animateTo(0f, tween(400, easing = FastOutSlowInEasing))
        }
    }
    val turn = remember { Animatable(0f) }
    var answer by rememberSaveable { mutableIntStateOf(-1) }
    var pending by remember { mutableIntStateOf(-1) }
    val view = LocalView.current
    val ask = {
        if (awake && !opening && pending < 0) {
            pending = if (answer < 0) answers.indices.random() else
                (answer + Random.nextInt(1, answers.size)) % answers.size
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }
    LaunchedEffect(pending, awake) {
        if (pending >= 0) {
            if (awake) turn.animateTo(1f, tween(850, easing = FastOutSlowInEasing))
            answer = pending
            pending = -1
            turn.snapTo(0f)
        }
    }
    if (awake && !opening) ListenForShake(ask)
    val description = if (opening) {
        "Ask a yes/no question. Shake or tap for an answer."
    } else {
        answers.getOrNull(answer)?.replace('\n', ' ') ?: "Shake or tap to ask"
    }
    Canvas(
        Modifier.fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null, enabled = awake && !opening, role = Role.Button,
                onClickLabel = "Ask the Magic 8-Ball", onClick = ask,
            )
            .semantics {
                contentDescription = "Magic 8-Ball"
                stateDescription = description
                liveRegion = LiveRegionMode.Polite
            }
    ) {
        drawIntoCanvas {
            scene.draw(it.nativeCanvas, size.width, size.height,
                if (opening) null else answers.getOrNull(answer),
                if (opening) null else answers.getOrNull(pending),
                if (opening) 0f else turn.value, intro.value)
        }
    }
}

@Composable
private fun ListenForShake(onShake: () -> Unit) {
    val context = LocalContext.current
    val ask by rememberUpdatedState(onShake)
    DisposableEffect(context) {
        val manager = context.getSystemService(SensorManager::class.java)
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val shake = ShakeGesture()
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val (x, y, z) = event.values
                if (shake.sample(event.timestamp, x, y, z)) ask()
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        if (sensor != null) manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        onDispose { manager?.unregisterListener(listener) }
    }
}
