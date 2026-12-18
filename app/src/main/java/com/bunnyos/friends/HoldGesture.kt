package com.bunnyos.friends

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.positionChange
import kotlin.math.hypot

/**
 * One finger on the Friend, as a small state machine with no Android in it: a short press is a tap,
 * a press held for [holdMs] is a hold (talk), and a clear drag is neither. Wobble inside [slopPx]
 * never cancels; once held, only a drag past [dragPx] does. A contact shorter than [BOUNCE_MS]
 * may be the panel bouncing: it counts as a tap only when the finger does not come back within [REJOIN_MS].
 */
internal class HoldGesture(
    private val holdMs: Long = HOLD_MS,
    private val slopPx: Float,
    private val dragPx: Float = slopPx * 2f,
) {
    enum class Event { NONE, TAP, HOLD, RELEASED, CANCELLED }
    enum class Phase { IDLE, PRESSED, LIFTED, HOLDING, DONE }

    var phase = Phase.IDLE
        private set
    private var downAt = 0L
    private var liftedAt = 0L

    /** The finger is down, or may be back in a moment. */
    val active get() = phase == Phase.PRESSED || phase == Phase.LIFTED || phase == Phase.HOLDING

    /** Milliseconds until [tick] has something to say, or -1 when nothing is waiting for time to pass. */
    fun remaining(now: Long) = when (phase) {
        Phase.PRESSED -> (holdMs - (now - downAt)).coerceAtLeast(0L)
        Phase.LIFTED -> (REJOIN_MS - (now - liftedAt)).coerceAtLeast(0L)
        else -> -1L
    }

    /** How long ago [tick] should have been called; large when the main thread was busy. */
    fun late(now: Long) = when (phase) {
        Phase.PRESSED -> now - downAt - holdMs
        Phase.LIFTED -> now - liftedAt - REJOIN_MS
        else -> 0L
    }

    /** A finger lands. After a bounce it is still the same press, timed from its first contact. */
    fun down(now: Long) {
        if (phase != Phase.LIFTED) downAt = now
        phase = Phase.PRESSED
    }

    /** Time passing with the finger still. */
    fun tick(now: Long): Event {
        if (phase == Phase.LIFTED && now - liftedAt >= REJOIN_MS) { phase = Phase.DONE; return Event.TAP }
        if (phase != Phase.PRESSED) return Event.NONE
        if (now - downAt >= holdMs) { phase = Phase.HOLDING; return Event.HOLD }
        return Event.NONE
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
        if (was == Phase.PRESSED && now - downAt < BOUNCE_MS) { phase = Phase.LIFTED; liftedAt = now; return Event.NONE }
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
        return if (was == Phase.PRESSED || was == Phase.LIFTED || was == Phase.HOLDING) Event.CANCELLED else Event.NONE
    }

    companion object {
        /** Recognised quickly: a child who means to talk should not wait. */
        const val HOLD_MS = 250L
        /** No finger taps this briefly on purpose, and a bouncing panel reports the finger again this soon. */
        const val BOUNCE_MS = 30L
        const val REJOIN_MS = 60L
        /** Due longer ago than this, the main thread was busy and a lift may be queued: look for it this long first. */
        const val LATE_MS = 24L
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
    holdMs: Long = HoldGesture.HOLD_MS,
) {
    val slop = viewConfiguration.touchSlop * HoldGesture.SLOP_FACTOR
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        android.util.Log.d("FriendHold", "touch-down delivered ${android.os.SystemClock.uptimeMillis() - down.uptimeMillis}ms after the screen event")
        trackHold(down, slop, android.os.SystemClock::uptimeMillis, onDown, onHold, onTap, onEnd, holdMs)
    }
}

/**
 * Follows the finger that landed as [down] until it is a tap, a finished hold or neither. Touches are timed by when they
 * happened, on the same clock as [now], so a tap that reaches a busy main thread late is still a tap.
 */
internal suspend fun AwaitPointerEventScope.trackHold(
    down: PointerInputChange,
    slop: Float,
    now: () -> Long,
    onDown: () -> Unit,
    onHold: () -> Unit,
    onTap: () -> Unit,
    onEnd: (held: Boolean, cancelled: Boolean) -> Unit,
    holdMs: Long = HoldGesture.HOLD_MS,
) {
    val gesture = HoldGesture(holdMs, slopPx = slop)
    var finger = down.id
    gesture.down(down.uptimeMillis)
    onDown()
    var held = false
    var lookedForLift = false
    fun handle(e: HoldGesture.Event) {
        when (e) {
            HoldGesture.Event.HOLD -> { held = true; onHold() }
            HoldGesture.Event.TAP -> { onEnd(false, false); onTap() }
            HoldGesture.Event.RELEASED -> { if (!held) { held = true; onHold() }; onEnd(true, false) }
            HoldGesture.Event.CANCELLED -> onEnd(held, true)
            HoldGesture.Event.NONE -> Unit
        }
    }
    while (gesture.active) {
        val at = now()
        var wait = gesture.remaining(at)
        // Compose must never be asked to wait 0 ms here: after an earlier timeout it resumes the same waiter twice, which
        // throws and takes the whole app down.
        if (wait == 0L) {
            if (lookedForLift || gesture.late(at) <= HoldGesture.LATE_MS) { handle(gesture.tick(at)); continue }
            lookedForLift = true
            wait = HoldGesture.LATE_MS
        }
        val event = (if (wait > 0L) withTimeoutOrNull(wait) { awaitPointerEvent() } else awaitPointerEvent()) ?: continue
        if (gesture.phase == HoldGesture.Phase.LIFTED) {
            val back = event.changes.firstOrNull { it.pressed } ?: continue
            finger = back.id
            gesture.down(back.uptimeMillis)
            continue
        }
        val change = event.changes.firstOrNull { it.id == finger }
        if (change == null) { handle(gesture.cancel()); break }
        when {
            change.changedToUpIgnoreConsumed() || !change.pressed -> handle(gesture.up(change.uptimeMillis))
            change.isConsumed && !held -> handle(gesture.cancel())
            else -> {
                val moved = change.position - down.position
                handle(gesture.move(change.uptimeMillis, hypot(moved.x, moved.y)))
                // a held finger is the Friend's: keep the pager from taking it when it drifts
                if (held && change.positionChange() != androidx.compose.ui.geometry.Offset.Zero) change.consume()
            }
        }
    }
}
