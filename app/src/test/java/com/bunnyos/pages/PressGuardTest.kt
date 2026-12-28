package com.bunnyos.pages

import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.TargetedFlingBehavior
import androidx.compose.ui.platform.ViewConfiguration
import com.bunnyos.friends.HoldGesture
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The captain: "moving the watch on wrist while trying to do something on a screen flips it to the next screen".
 * A section change needs a deliberate swipe; a finger that rolls or slides on a moving wrist leaves the page where it is.
 */
class PressGuardTest {
    private val base = object : ViewConfiguration {
        override val longPressTimeoutMillis = 400L
        override val doubleTapTimeoutMillis = 300L
        override val doubleTapMinTimeMillis = 40L
        override val touchSlop = 16f
    }

    @Test fun everyPageForgivesAsMuchWobbleAsTheHold() {
        val slop = PressViewConfiguration(base).touchSlop
        assertEquals(48f, slop)
        val hold = HoldGesture(slopPx = base.touchSlop * HoldGesture.SLOP_FACTOR)
        hold.down(0)
        // as far as the hold lets the finger roll, the pager has not taken it yet
        assertEquals(HoldGesture.Event.NONE, hold.move(100, slop))
        assertEquals(HoldGesture.Event.CANCELLED, hold.move(110, slop + 1f))
    }

    /** What the pager is let go with after a drag of [dragged] pages, the finger having gone [dx] across and [dy] down. */
    private fun flung(velocity: Float, dragged: Float, dx: Float, dy: Float): Float {
        var got = Float.NaN
        val inner = object : TargetedFlingBehavior {
            override suspend fun ScrollScope.performFling(initialVelocity: Float, onRemainingDistanceUpdated: (Float) -> Unit): Float {
                got = initialVelocity
                return 0f
            }
        }
        val scope = object : ScrollScope { override fun scrollBy(pixels: Float) = pixels }
        runBlocking { with(PressFling(inner, { dragged }, { dx to dy })) { scope.performFling(velocity) {} } }
        return got
    }

    @Test fun aQuickSlideOfTheFingerOnAMovingWristDoesNotTurnThePage() {
        assertEquals(0f, flung(3000f, .05f, 20f, 4f))
        assertEquals(0f, flung(-3000f, -.2f, -76f, -10f))
    }

    @Test fun aSwipeMoreUpOrDownThanAcrossDoesNotTurnThePage() {
        assertEquals(0f, flung(2500f, .3f, 110f, 90f))
        assertEquals(0f, flung(-2500f, -.3f, -110f, 160f))
    }

    @Test fun aClearSidewaysSwipeStillTurnsThePage() {
        assertEquals(3000f, flung(3000f, .3f, 120f, 20f))
        assertEquals(-3000f, flung(-3000f, -.4f, -150f, 60f))
    }

    @Test fun aPickerInUseHoldsThePage() {
        val friend = PageRegistry.pages.first { it.id == "friend" }
        assertFalse(friend.holds())
        com.bunnyos.friends.FriendHome.openColours()
        try { assertTrue(friend.holds()) } finally { com.bunnyos.friends.FriendHome.leave() }
        assertFalse(friend.holds())
        assertFalse(PageRegistry.pages.first { it.id == "calculator" }.holds())
    }
}
