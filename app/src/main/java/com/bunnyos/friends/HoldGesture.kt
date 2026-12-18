package com.bunnyos.friends

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.positionChange
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.hypot

/**
 * One finger on the Friend, as a small state machine with no Android in it: a short press is a tap,
 * a press held for [holdMs] is a hold (talk), and a clear drag is neither. Wobble inside [slopPx]
 * never cancels; once held, only a drag past [dragPx] does.
 */
internal class HoldGesture(
    private val holdMs: Long = HOLD_MS,
    private val slopPx: Float,
    private val dragPx: Float = slopPx * 2f,
) {
    enum class Event { NONE, TAP, HOLD, RELEASED, CANCELLED }
    enum class Phase { IDLE, PRESSED, HOLDING, DONE }

    var phase = Phase.IDLE
        private set
    private var downAt = 0L

    /** Milliseconds until the hold is recognised, or -1 when nothing is waiting for it. */
    fun remaining(now: Long) = if (phase == Phase.PRESSED) (holdMs - (now - downAt)).coerceAtLeast(0L) else -1L

    fun down(now: Long) { phase = Phase.PRESSED; downAt = now }

    /** Time passing with the finger still. */
    fun tick(now: Long): Event {
        if (phase != Phase.PRESSED || now - downAt < holdMs) return Event.NONE
        phase = Phase.HOLDING
        return Event.HOLD
    }

    /** The finger is [distance] pixels from where it came down. */
    fun move(now: Long, distance: Float): Event {
        if (phase == Phase.PRESSED) {
            if (distance > slopPx) { phase = Phase.DONE; return Event.CANCELLED }
            return tick(now)
        }
        if (phase == Phase.HOLDING && distance > dragPx) { phase = Phase.DONE; return Event.CANCELLED }
        return Event.NONE
    }

    fun up(now: Long): Event {
        val was = phase
        if (was == Phase.PRESSED && now - downAt >= holdMs) return up(now, held = true)
        return up(now, held = was == Phase.HOLDING)
    }

    private fun up(now: Long, held: Boolean): Event {
        val was = phase
        phase = Phase.DONE
        return when {
            was == Phase.IDLE || was == Phase.DONE -> Event.NONE
            held -> Event.RELEASED
            else -> Event.TAP
        }
    }

    /** Another handler (a page swipe) took the finger. */
    fun cancel(): Event {
        val was = phase
        phase = Phase.DONE
        return if (was == Phase.PRESSED || was == Phase.HOLDING) Event.CANCELLED else Event.NONE
    }

    companion object {
        /** Recognised quickly: a child who means to talk should not wait. */
        const val HOLD_MS = 250L
        /** Wobble tolerated before the hold is recognised, and then (twice over) while holding, in touch slops. */
        const val SLOP_FACTOR = 3f
    }
}

/** Drives [HoldGesture] from real pointer events. Never consumes before the hold, so swipes still reach the pager. */
internal suspend fun PointerInputScope.detectHold(
    onDown: () -> Unit,
    onHold: () -> Unit,
    onTap: () -> Unit,
    /** The hold ended: [cancelled] is true when a clear drag or another handler took the finger. */
    onEnd: (held: Boolean, cancelled: Boolean) -> Unit,
) {
    val slop = viewConfiguration.touchSlop * HoldGesture.SLOP_FACTOR
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val gesture = HoldGesture(slopPx = slop)
        fun now() = System.nanoTime() / 1_000_000L
        gesture.down(now())
        android.util.Log.d("FriendHold", "touch-down delivered ${android.os.SystemClock.uptimeMillis() - down.uptimeMillis}ms after the screen event")
        onDown()
        var held = false
        fun handle(e: HoldGesture.Event) {
            when (e) {
                HoldGesture.Event.HOLD -> { held = true; onHold() }
                HoldGesture.Event.TAP -> { onEnd(false, false); onTap() }
                HoldGesture.Event.RELEASED -> { if (!held) { held = true; onHold() }; onEnd(true, false) }
                HoldGesture.Event.CANCELLED -> onEnd(held, true)
                HoldGesture.Event.NONE -> Unit
            }
        }
        while (gesture.phase == HoldGesture.Phase.PRESSED || gesture.phase == HoldGesture.Phase.HOLDING) {
            val wait = gesture.remaining(now())
            val event = if (wait >= 0L) withTimeoutOrNull(wait) { awaitPointerEvent() } else awaitPointerEvent()
            if (event == null) { handle(gesture.tick(now())); continue }
            val change = event.changes.firstOrNull { it.id == down.id }
            if (change == null) { handle(gesture.cancel()); break }
            when {
                change.changedToUpIgnoreConsumed() || !change.pressed -> handle(gesture.up(now()))
                change.isConsumed && !held -> handle(gesture.cancel())
                else -> {
                    val at = change.position - down.position
                    handle(gesture.move(now(), hypot(at.x, at.y)))
                    // a held finger is the Friend's: keep the pager from taking it when it drifts
                    if (held && change.positionChange() != androidx.compose.ui.geometry.Offset.Zero) change.consume()
                }
            }
        }
    }
}
