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
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.graphics.drawscope.translate
import com.bunnyos.face.Expression
import com.bunnyos.face.FaceBrain
import com.bunnyos.face.FaceRenderer
import com.bunnyos.pages.AppIntro

private val answers = listOf(
    "It is\ncertain", "It is so", "Yes,\nindeed", "Definitely", "Count\non it",
    "Looks\ngood", "Likely", "Signs say\nyes", "Yes", "Sure thing",
    "Ask again\nlater", "Too soon\nto tell", "Try again", "Unclear", "Wait a bit",
    "Doubtful", "Looks\nunlikely", "My reply\nis no", "No", "Don't count\non it",
)

@Composable
internal fun MagicEightBall(active: Boolean) {
    val awake = rememberResumed() && active
    val scene = remember { EightBallScene() }
    var opening by remember(active) { mutableStateOf(true) }
    val turn = remember { Animatable(0f) }
    var answer by rememberSaveable { mutableIntStateOf(-1) }
    var pending by remember { mutableIntStateOf(-1) }
    val view = LocalView.current
    val ask = {
        if (awake && pending < 0) {
            opening = false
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
    if (awake) ListenForShake(ask)
    Box(Modifier.fillMaxSize()) {
        Canvas(
            Modifier.fillMaxSize()
                .then(if (opening) Modifier else Modifier
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null, enabled = awake, role = Role.Button,
                        onClickLabel = "Ask the Magic 8-Ball", onClick = ask,
                    )
                    .semantics {
                        contentDescription = "Magic 8-Ball"
                        stateDescription = answers.getOrNull(answer)?.replace('\n', ' ') ?: "Shake or tap to ask"
                        liveRegion = LiveRegionMode.Polite
                    })
        ) {
            drawIntoCanvas {
                scene.draw(it.nativeCanvas, size.width, size.height,
                    answers.getOrNull(answer), answers.getOrNull(pending), turn.value)
            }
        }
        AppIntro(
            "Magic 8-Ball", shown = opening, active = awake,
            holdMillis = 3_000L, instruction = "Shake or tap",
            onStart = { opening = false }, onTap = ask,
        ) {
            val face = remember { FaceRenderer() }
            val eyes = remember {
                FaceBrain(seed = 8L).apply {
                    hour = 12f
                    snap(Expression.WINK)
                }
            }
            Canvas(Modifier.fillMaxSize()) {
                val dial = size.minDimension * 3.15f
                translate((size.width - dial) / 2f, (size.height - dial) / 2f) {
                    drawIntoCanvas {
                        face.draw(it.nativeCanvas, dial, eyes, scale = 0.6f, eyesAt = -1f, clear = false)
                    }
                }
            }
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
