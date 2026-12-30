package com.bunnyos.talk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InboxSwipeTest {
    private val thr = 80f
    @Test fun aShortFastUpwardDragOpens() {
        assertTrue(InboxSwipe.opens(5f, -90f, 200, thr))
        assertTrue(InboxSwipe.opens(40f, -80f, 700, thr))
    }
    @Test fun holdingStillOrDraggingShortDoesNotOpen() {
        assertFalse(InboxSwipe.opens(0f, 0f, 3000, thr))
        assertFalse(InboxSwipe.opens(0f, -79f, 200, thr))
    }
    @Test fun aSlowDragIsAHoldNotASwipe() {
        assertFalse(InboxSwipe.opens(0f, -120f, 701, thr))
    }
    @Test fun downwardOrSidewaysDoesNotOpen() {
        assertFalse(InboxSwipe.opens(0f, 120f, 200, thr))
        assertFalse(InboxSwipe.opens(120f, -90f, 200, thr))
    }
    @Test fun downwardDragLeaves() {
        assertTrue(InboxSwipe.closes(10f, 90f, thr))
        assertFalse(InboxSwipe.closes(10f, -90f, thr))
        assertFalse(InboxSwipe.closes(90f, 90f, thr))
        assertFalse(InboxSwipe.closes(0f, 79f, thr))
    }
    @Test fun aRollingFingerStillTalksAndAMovingOneDoesNot() {
        assertTrue(TalkTap.talks(0f, 0f, 48f))
        assertTrue(TalkTap.talks(20f, -40f, 48f))
        assertFalse(TalkTap.talks(0f, -60f, 48f))
        assertFalse(TalkTap.talks(-60f, 0f, 48f))
    }
    @Test fun agoIsTheSmallestNumeral() {
        val now = 10_000_000_000L; val m = 60_000L
        assertEquals("now", agoLabel(now, now - 20_000))
        assertEquals("5m", agoLabel(now, now - 5 * m))
        assertEquals("3h", agoLabel(now, now - 185 * m))
        assertEquals("2d", agoLabel(now, now - 49 * 60 * m))
        assertEquals("", agoLabel(now, 0))
    }
}
