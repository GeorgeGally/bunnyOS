package com.bunnyos

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class GroundTest {
    @After fun reset() = Accent.paint(Accent.DEFAULT)

    private fun inkOn(name: String): Int {
        Accent.paint(Accent.choices.first { Accent.nameOf(it) == name })
        return Ground.ink
    }

    // the captain's call: on the Blue system colour the writing is just white, as the stopwatch numbers are
    @Test fun writingOnBlueAndVioletIsWhite() {
        assertEquals(0xFFFFFFFF.toInt(), inkOn("Blue"))
        assertEquals(0xFFFFFFFF.toInt(), inkOn("Violet"))
    }

    @Test fun writingOnPaleColoursIsNearBlack() {
        for (name in listOf("Vanilla", "Peach", "Honey", "Sky", "Lilac")) assertEquals(name, 0xFF1E1B19.toInt(), inkOn(name))
    }
}
