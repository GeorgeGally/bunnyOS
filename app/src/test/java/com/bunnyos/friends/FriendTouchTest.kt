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

    @Test fun upOpensTheEditorAndScrollingUpOrTappingItsFriendReturnsHome() {
        FriendHome.leave()
        FriendHome.swipe(FriendTouch.UP)
        assertEquals(true, FriendHome.editing)
        FriendHome.picker = Picker.HAT
        FriendHome.swipe(FriendTouch.UP)
        assertEquals(true, FriendHome.editing)
        FriendHome.swipe(-1)
        assertEquals(false, FriendHome.editing)
        assertEquals(Picker.HAT, FriendHome.picker)
        FriendHome.swipe(FriendTouch.UP)
        assertEquals(Picker.HAT, FriendHome.picker)
        FriendHome.close()
        assertEquals(false, FriendHome.editing)
        FriendHome.leave()
        assertEquals(null, FriendHome.picker)
    }
}
