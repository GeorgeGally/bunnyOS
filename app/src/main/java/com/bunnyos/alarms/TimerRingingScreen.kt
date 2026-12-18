package com.bunnyos.alarms

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.bunnyos.friends.FriendFigure

/** The finished timer: the Friend hopping under "Time is up!" over one big Stop. A tap on Stop or a swipe anywhere ends it. */
@Composable
internal fun TimerRingingScreen(onStop: () -> Unit) {
    val stop by rememberUpdatedState(onStop)
    val hop by rememberInfiniteTransition(label = "time-up").animateFloat(0f, 1f,
        infiniteRepeatable(tween(340, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "hop")
    BackHandler { stop() }
    BoxWithConstraints(Modifier.fillMaxSize().pointerInput(Unit) {
        var moved = Offset.Zero
        detectDragGestures(onDragStart = { moved = Offset.Zero }) { change, by ->
            change.consume()
            val before = moved.getDistance()
            moved += by
            val enough = 40.dp.toPx()
            if (before < enough && moved.getDistance() >= enough) stop()
        }
    }) {
        // sized from the round screen, so nothing reaches its edge on any watch
        val unit = maxHeight / 100f
        AlarmPlate(Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize().padding(top = unit * 11), horizontalAlignment = Alignment.CenterHorizontally) {
            AlarmText("Time is up!", 22, alarmInk, Modifier.width(unit * 66))
            FriendFigure(Modifier.size(unit * 39).graphicsLayer { translationY = -hop * size.height * .07f })
            Spacer(Modifier.height(unit * 6))
            MouldedPress("Stop", onStop, Modifier.size(unit * 50, unit * 22)) {
                MouldedSurface(true, Modifier.fillMaxSize())
                AlarmText("Stop", 22, Color(com.bunnyos.Accent.onBase))
            }
        }
    }
}
