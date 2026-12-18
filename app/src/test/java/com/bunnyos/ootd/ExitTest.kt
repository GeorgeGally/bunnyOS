package com.bunnyos.ootd

import com.bunnyos.game.GamesWorld
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExitTest {
    private val outfit = Outfit("Pim", "bob", 0, 0, "smile", emptyMap())

    @Test fun everyScreenLeadsBackToTheStageAndTheStageLeadsOut() {
        val look = Screen.Look(outfit, 0)
        assertEquals(Screen.Closet, look.behind())
        for (s in listOf(Screen.Colours, Screen.Name, Screen.Closet)) assertEquals(Screen.Stage, s.behind())
        assertEquals(null, Screen.Stage.behind())
    }

    @Test fun leavingGivesTheSwipesBackToTheGamesStack() {
        GamesWorld.show(GamesWorld.OOTD)
        OotdWorld.start()
        assertTrue(GamesWorld.playing())
        OotdWorld.leave()
        assertFalse(GamesWorld.playing())
        GamesWorld.scroll(1, fromSwipe = true)
        assertEquals(GamesWorld.ORBIT, GamesWorld.page)
    }
}
