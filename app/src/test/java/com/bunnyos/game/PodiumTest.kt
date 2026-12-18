package com.bunnyos.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class PodiumTest {
    @Test fun fourSignsMakeOnePodiumInsideTheRoundScreen() {
        val blocks = Podium.blocks
        assertEquals(setOf('+', '\u2212', '\u00D7', '\u00F7'), blocks.map { it.sign }.toSet())
        assertEquals("every block its own colour", 4, blocks.map { it.dark }.toSet().size)
        assertEquals("every block its own step", 4, blocks.map { it.height }.toSet().size)
        blocks.zipWithNext { a, b -> assertEquals("blocks stand side by side", a.right, b.left, 0f) }
        for (b in blocks) for (x in listOf(b.left, b.right)) for (y in listOf(Podium.BASE, Podium.BASE - b.height)) {
            assertTrue("${b.sign} is cut off at $x, $y", hypot(Podium.lean(x, y) - .5f, y - .5f) <= .5f)
        }
    }

    @Test fun theBlocksPopUpOneByOneWithTheFriendsLast() {
        val order = Podium.blocks.sortedBy { it.order }
        assertEquals(Podium.top, order.last())
        order.zipWithNext { a, b -> assertTrue(Podium.rise(a, .3f + a.order * .17f) > Podium.rise(b, .3f + a.order * .17f)) }
        for (b in order) {
            assertEquals(0f, Podium.rise(b, 0f), 1e-4f)
            assertEquals(1f, Podium.rise(b, Podium.BUILT), 1e-4f)
        }
    }
}
