package com.bunnyos.zoo

import com.bunnyos.game.GamesWorld
import com.bunnyos.pages.PageRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZooInGamesTest {
    @After fun close() {
        ZooWorld.leave()
        GamesWorld.show(GamesWorld.POCKET_MEMORY)
    }

    @Test fun theZooIsAGameAndNotASection() {
        val ids = PageRegistry.pages.map { it.id }
        assertFalse("zoo" in ids)
        assertEquals(
            listOf("clock", "friend", "weather", "compass", "music", "games", "calculator", "little-notes", "steps", "heart"),
            ids - "bunnytalk",
        )
    }

    @Test fun onceOpenTheCrownWalksAlongTheAnimalsAndASwipeMovesOn() {
        GamesWorld.show(GamesWorld.ZOO)
        assertFalse(GamesWorld.locked())
        ZooWorld.begin()
        assertTrue(GamesWorld.locked())
        val before = ZooWorld.request.seq
        GamesWorld.scroll(1, fromSwipe = false)
        assertEquals(GamesWorld.ZOO, GamesWorld.page)
        assertEquals(before + 1, ZooWorld.request.seq)
        GamesWorld.scroll(1, fromSwipe = true)
        assertEquals(GamesWorld.NOUGHTS, GamesWorld.page)
        assertFalse(GamesWorld.locked())
    }
}
