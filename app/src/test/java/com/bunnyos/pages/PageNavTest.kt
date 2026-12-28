package com.bunnyos.pages

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageNavTest {
    /** A voice "open Games" moves the pager once; a pager built again (screen on, new start) is not sent back there. */
    @Test fun voiceOpenNavigatesOnceAndAStartIsHome() {
        PageNav.open("games")
        val games = PageNav.request
        assertEquals("games", PageRegistry.pages[games.app].id)
        assertTrue(PageNav.take(games))
        assertFalse(PageNav.take(PageNav.request))

        PageNav.open("games") // asked for, but the app was left before it was shown
        val stale = PageNav.request
        PageNav.start()
        assertEquals(PageRegistry.HOME, PageNav.request.app)
        // home is the watch face, and the Friend is the next page along
        assertEquals("clock", PageRegistry.pages[PageNav.request.app].id)
        assertEquals("friend", PageRegistry.pages[PageRegistry.HOME + 1].id)
        assertTrue(PageNav.take(PageNav.request))
        assertFalse(PageNav.take(stale))
    }

    /** The screen slept during a Walk and Draw walk: the next look shows the drawing, not home. */
    @Test fun aWalkUnderWayComesBackToItsDrawing() {
        PageNav.start(walking = true)
        assertEquals("compass", PageRegistry.pages[PageNav.request.app].id)
        assertTrue(PageNav.request.jump)
    }
}
