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
 * never cancels; once held, only a drag past [dragPx] does. A press still there after [armMs] is announced once as
 * [Event.ARM] (never when negative), so listening can be made ready. A contact shorter than [BOUNCE_MS] may be the panel
 * bouncing: it counts as a tap only when the finger does not come back within [REJOIN_MS].
 */
internal class HoldGesture(
    private val holdMs: Long = HOLD_MS,
    private val slopPx: Float,
    private val dragPx: Float = slopPx * 2f,
    private val armMs: Long = -1L,
) {
    enum class Event { NONE, ARM, TAP, HOLD, RELEASED, CANCELLED }
    enum class Phase { IDLE, PRESSED, LIFTED, HOLDING, DONE }

    var phase = Phase.IDLE
        private set
    private var downAt = 0L
    private var liftedAt = 0L
    private var armed = false

    /** The finger is down, or may be back in a moment. */
    val active get() = phase == Phase.PRESSED || phase == Phase.LIFTED || phase == Phase.HOLDING

    /** Milliseconds until [tick] has something to say, or -1 when nothing is waiting for time to pass. */
    fun remaining(now: Long) = when (phase) {
        Phase.PRESSED -> ((if (armMs in 0 until holdMs && !armed) armMs else holdMs) - (now - downAt)).coerceAtLeast(0L)
        Phase.LIFTED -> (REJOIN_MS - (now - liftedAt)).coerceAtLeast(0L)
        else -> -1L
    }

    /** A finger lands. After a bounce it is still the same press, timed from its first contact. */
    fun down(now: Long) {
        if (phase != Phase.LIFTED) { downAt = now; armed = false }
        phase = Phase.PRESSED
    }

    /** Time passing with the finger still. */
    fun tick(now: Long): Event {
        if (phase == Phase.LIFTED && now - liftedAt >= REJOIN_MS) { phase = Phase.DONE; return Event.TAP }
        if (phase != Phase.PRESSED) return Event.NONE
        if (now - downAt >= holdMs) { phase = Phase.HOLDING; return Event.HOLD }
        if (armMs >= 0 && !armed && now - downAt >= armMs) { armed = true; return Event.ARM }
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
        /** Still down this long: no longer a quick tap or a swipe, so likely a hold. */
        const val ARM_MS = 100L
        /** No finger taps this briefly on purpose, and a bouncing panel reports the finger again this soon. */
        const val BOUNCE_MS = 30L
        const val REJOIN_MS = 60L
        /** Wobble tolerated before the hold is recognised, and then (twice over) while holding, in touch slops. */
        const val SLOP_FACTOR = 3f
    }
}

/** Drives [HoldGesture] from real pointer events. Never consumes before the hold, so swipes still reach the pager. */
internal suspend fun PointerInputScope.detectHold(
    onDown: () -> Unit,
    /** The press has lasted long enough to be a likely hold. [onEnd] follows if it was not. */
    onArm: () -> Unit,
    onHold: () -> Unit,
    onTap: () -> Unit,
    /** The hold ended: [cancelled] is true when a clear drag or another handler took the finger. */
    onEnd: (held: Boolean, cancelled: Boolean) -> Unit,
) {
    val slop = viewConfiguration.touchSlop * HoldGesture.SLOP_FACTOR
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val gesture = HoldGesture(slopPx = slop, armMs = HoldGesture.ARM_MS)
        var finger = down.id
        fun now() = System.nanoTime() / 1_000_000L
        gesture.down(now())
        android.util.Log.d("FriendHold", "touch-down delivered ${android.os.SystemClock.uptimeMillis() - down.uptimeMillis}ms after the screen event")
        onDown()
        var held = false
        fun handle(e: HoldGesture.Event) {
            when (e) {
                HoldGesture.Event.ARM -> onArm()
                HoldGesture.Event.HOLD -> { held = true; onHold() }
                HoldGesture.Event.TAP -> { onEnd(false, false); onTap() }
                HoldGesture.Event.RELEASED -> { if (!held) { held = true; onHold() }; onEnd(true, false) }
                HoldGesture.Event.CANCELLED -> onEnd(held, true)
                HoldGesture.Event.NONE -> Unit
            }
        }
        while (gesture.active) {
            val wait = gesture.remaining(now())
            val event = if (wait >= 0L) withTimeoutOrNull(wait) { awaitPointerEvent() } else awaitPointerEvent()
            if (event == null) { handle(gesture.tick(now())); continue }
            if (gesture.phase == HoldGesture.Phase.LIFTED) {
                val back = event.changes.firstOrNull { it.pressed } ?: continue
                finger = back.id
                gesture.down(now())
                continue
            }
            val change = event.changes.firstOrNull { it.id == finger }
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
