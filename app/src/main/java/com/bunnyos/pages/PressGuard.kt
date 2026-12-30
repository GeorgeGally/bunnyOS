package com.bunnyos.pages

import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.TargetedFlingBehavior
import androidx.compose.ui.platform.ViewConfiguration
import com.bunnyos.friends.HoldGesture
import kotlin.math.abs

/**
 * Keeps a finger that is doing something on a page from turning it into a section change. A finger pressing a watch
 * rolls a little, and on a moving wrist the skin slides under it: the pager took that after one touch slop and turned
 * the page on any flick. A section change now needs a deliberate swipe: past three touch slops, mostly sideways, and
 * either let go after a quarter of the page or dragged past half of it.
 */
internal object PressGuard {
    /** How far a page must have been dragged, as a part of its width, before a flick turns it. */
    const val FLICK_FROM = .25f

    /** How much wider than tall a swipe must be to change the section. */
    const val ACROSS = 1.5f

    /** The slop of section swipes: the same wobble the hold to talk forgives, on every page. */
    fun slop(base: Float) = base * HoldGesture.SLOP_FACTOR

    /**
     * The speed a drag is let go with: none, so the page goes back, when it has hardly moved ([dragged], in pages) or
     * the finger went more up or down than across ([dx], [dy], the gesture's whole travel).
     */
    fun velocity(velocity: Float, dragged: Float, dx: Float, dy: Float) =
        if (abs(dragged) < FLICK_FROM || abs(dx) < ACROSS * abs(dy)) 0f else velocity
}

/** Where the finger now on the screen has gone since it came down, seen before any page or control takes it. */
internal object SwipeTrack {
    var dx = 0f; private set
    var dy = 0f; private set
    fun start() { dx = 0f; dy = 0f }
    fun moved(x: Float, y: Float) { dx = x; dy = y }
}

/** [base], with the slop of [PressGuard]. */
internal class PressViewConfiguration(private val base: ViewConfiguration) : ViewConfiguration by base {
    override val touchSlop get() = PressGuard.slop(base.touchSlop)
}

/** [base], but a flick that hardly moved the page, or went more up and down than across, does not turn it. */
internal class PressFling(
    private val base: TargetedFlingBehavior,
    private val dragged: () -> Float,
    private val travel: () -> Pair<Float, Float> = { SwipeTrack.dx to SwipeTrack.dy },
) : TargetedFlingBehavior {
    override suspend fun ScrollScope.performFling(initialVelocity: Float, onRemainingDistanceUpdated: (Float) -> Unit): Float {
        val (dx, dy) = travel()
        return with(base) { performFling(PressGuard.velocity(initialVelocity, dragged(), dx, dy), onRemainingDistanceUpdated) }
    }
}
