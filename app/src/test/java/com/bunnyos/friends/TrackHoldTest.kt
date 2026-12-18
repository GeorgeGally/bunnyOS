package com.bunnyos.friends

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine

/** The gesture loop on a busy main thread. An exception here closes the app and drops the child on the watch face. */
class TrackHoldTest {
    private val log = mutableListOf<String>()

    /** A finger that lifts at [upAt], in a scope that refuses a spent wait as Compose does once a timeout has passed. */
    private class Finger(val upAt: Long) : AwaitPointerEventScope {
        var now = 0L
        /** The main thread is busy this long while the first wait runs, so its timeout is seen before the queued lift. */
        var stall = 0L
        override val size = IntSize(384, 384)
        override val extendedTouchPadding = Size.Zero
        override val currentEvent get() = event(true)
        override val viewConfiguration: ViewConfiguration get() = error("unused")
        override val density = 1f
        override val fontScale = 1f

        override suspend fun awaitPointerEvent(pass: PointerEventPass): PointerEvent {
            now = maxOf(now, upAt)
            return event(false, upAt)
        }

        override suspend fun <T> withTimeoutOrNull(timeMillis: Long, block: suspend AwaitPointerEventScope.() -> T): T? {
            check(timeMillis > 0) { "Already resumed, but proposed with update: Timed out waiting for $timeMillis ms" }
            if (stall > 0) { now += stall; stall = 0; return null }
            if (now + timeMillis < upAt) { now += timeMillis; return null }
            return block()
        }

        override suspend fun <T> withTimeout(timeMillis: Long, block: suspend AwaitPointerEventScope.() -> T): T = block()

        fun change(pressed: Boolean, at: Long = now) = PointerInputChange(
            PointerId(1), at, Offset(190f, 190f), pressed, 0L, Offset(190f, 190f), true, false,
        )

        private fun event(pressed: Boolean, at: Long = now) = PointerEvent(listOf(change(pressed, at)))
    }

    private fun track(finger: Finger, onDown: () -> Unit = {}, onHold: () -> Unit = {}) {
        val gesture: suspend AwaitPointerEventScope.() -> Unit = {
            trackHold(
                finger.change(true), 24f, { finger.now },
                onDown = { log += "down"; onDown() },
                onHold = { log += "hold"; onHold() },
                onTap = { log += "tap" },
                onEnd = { held, cancelled -> log += "end held=$held cancelled=$cancelled" },
            )
        }
        var result: Result<Unit>? = null
        gesture.startCoroutine(finger, Continuation(EmptyCoroutineContext) { result = it })
        checkNotNull(result) { "the gesture never ended" }.getOrThrow()
    }

    @Test fun aHoldStartsOnceAndEndsOnRelease() {
        track(Finger(upAt = 1_500))
        assertEquals(listOf("down", "hold", "end held=true cancelled=false"), log)
    }

    /** The captain's report: preparing the microphone outlasted the hold time, and the next wait, 0 ms, crashed the app. */
    @Test fun aHoldAlreadyDueWhenTheMainThreadComesBackNeverCrashes() {
        val finger = Finger(upAt = 1_500)
        track(finger, onDown = { finger.now += 320 })
        assertEquals(listOf("down", "hold", "end held=true cancelled=false"), log)
    }

    @Test fun aSlowMicrophoneOpeningDuringTheHoldIsHarmless() {
        val finger = Finger(upAt = 1_500)
        track(finger, onHold = { finger.now += 400 })
        assertEquals(listOf("down", "hold", "end held=true cancelled=false"), log)
    }

    @Test fun aTapOnABusyMainThreadIsStillATap() {
        val tap = listOf("down", "end held=false cancelled=false", "tap")
        val slowDown = Finger(upAt = 120)
        track(slowDown, onDown = { slowDown.now += 400 })
        assertEquals(tap, log)
        log.clear()
        track(Finger(upAt = 120).apply { stall = 400 })
        assertEquals(tap, log)
    }

    @Test fun aTapNeverHolds() {
        track(Finger(upAt = 120))
        assertEquals(listOf("down", "end held=false cancelled=false", "tap"), log)
    }
}
