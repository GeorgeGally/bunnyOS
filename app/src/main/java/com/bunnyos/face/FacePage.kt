package com.bunnyos.face

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import java.time.LocalTime

/**
 * Process-wide creature, so it keeps its mood while moving between apps.
 * `hourOverride` lets adb stage a time of day for screenshots (see MainActivity).
 */
object FaceWorld {
    val brain = FaceBrain()
    val tilt = TiltEyes()
    val renderer = FaceRenderer()
    var hourOverride: Float? = null

    fun hourNow(): Float = hourOverride ?: LocalTime.now().let { it.hour + it.minute / 60f }
}

/**
 * A frame clock for a page: ticks the creature while the page is active and returns the frame time.
 * While [still] holds the time stays put, so nothing is drawn again.
 */
@Composable
internal fun rememberFrames(active: Boolean, still: () -> Boolean = { false }, onFrame: (dt: Float) -> Unit): Long {
    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                val dt = if (last == 0L) 0.016f else ((now - last) / 1e9f).coerceAtMost(0.05f)
                last = now
                val resting = still()
                onFrame(dt)
                if (!resting || !still()) frame = now
            }
        }
    }
    return frame
}
