package com.bunnyos.friends

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class FriendTouchTest {
    private val brain = FriendBrain(Random(7))
    private var talks = 0
    private val touch = FriendTouch(play = { brain.tap() }, talk = { talks++ })

    @Test fun aTapPlaysAVariedReactionAndNeverOpensTheEditorOrTalks() {
        FriendHome.leave()
        val played = List(4) {
            touch.tap()
            brain.reaction.also { repeat(180) { brain.update(1f / 60f) } }
        }
        assertTrue(played.all { it != null })
        assertTrue(played.zipWithNext().all { (a, b) -> a != b })
        assertEquals(false, FriendHome.editing)
        assertEquals(0, talks)
    }

    @Test fun onlyAHoldTalks() {
        touch.hold()
        assertEquals(1, talks)
        assertNull(brain.reaction)
    }

    @Test fun upOpensTheEditorAndScrollingUpOrTappingItsFriendReturnsHome() {
        FriendHome.leave()
        FriendHome.swipe(1)
        assertEquals(true, FriendHome.editing)
        FriendHome.picker = Picker.HAT
        // on down to the first setting, and back up
        FriendHome.swipe(1)
        FriendHome.swipe(-1)
        assertEquals(true, FriendHome.editing)
        FriendHome.swipe(-1)
        assertEquals(false, FriendHome.editing)
        assertEquals(Picker.HAT, FriendHome.picker)
        FriendHome.swipe(1)
        assertEquals(Picker.HAT, FriendHome.picker)
        FriendHome.close()
        assertEquals(false, FriendHome.editing)
        FriendHome.leave()
        assertEquals(null, FriendHome.picker)
    }
}
