package com.bunnyos.friends

import org.junit.Assert.assertEquals
import org.junit.Test

class FriendTouchTest {
    private val swipes = mutableListOf<Int>()
    private var talks = 0
    private val touch = FriendTouch(swipe = { swipes += it }, talk = { talks++ })

    @Test fun aTapIsASwipeUpAndNeverTalks() {
        touch.tap(); touch.tap()
        assertEquals(listOf(FriendTouch.UP, FriendTouch.UP), swipes)
        assertEquals(1, FriendTouch.UP)
        assertEquals(0, talks)
    }

    @Test fun onlyAHoldTalks() {
        touch.hold()
        assertEquals(1, talks)
        assertEquals(emptyList<Int>(), swipes)
    }
}
