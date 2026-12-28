package com.bunnyos.pages

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The captain: "if i try set the alarm it goes to weather when i press ok". The next alarm step slid in from the right
 * and took the crown's focus while still partly beyond the page, so the pager was asked to show it and slid to Weather.
 */
class KeepInPageTest {
    private val page = IntSize(454, 454)

    @Test fun aStepStillSlidingInFromTheRightIsShownWithinItsOwnPage() {
        // a quarter of the way in from the right: the right half lies past the page, where the next app is
        val asked = Rect(113f, 0f, 567f, 454f)
        assertEquals(Rect(113f, 0f, 454f, 454f), keptInPage(asked, page))
    }

    @Test fun somethingAlreadyOnThePageIsLeftAlone() {
        val asked = Rect(40f, 300f, 414f, 420f)
        assertEquals(asked, keptInPage(asked, page))
    }

    @Test fun nothingCanReachThePageToTheLeftEither() {
        assertEquals(Rect(0f, 0f, 100f, 454f), keptInPage(Rect(-340f, -20f, 100f, 500f), page))
    }
}
