package com.bunnyos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccentTest {
    private fun luma(c: Int) = (c shr 16 and 255) * 0.299 + (c shr 8 and 255) * 0.587 + (c and 255) * 0.114

    @Test fun defaultKeepsTheOriginalOrange() {
        val t = Accent.tints(Accent.DEFAULT)
        assertEquals(0xFFFF5A1F.toInt(), t.base)
        assertEquals(0xFFFF8A52.toInt(), t.lit)
        assertEquals(0xFFD23F0B.toInt(), t.shade)
    }

    @Test fun everyChoiceDerivesOrderedTints() {
        for (color in Accent.choices) {
            val t = Accent.tints(color)
            assertTrue(luma(t.lit) > luma(t.base))
            assertTrue(luma(t.shade) < luma(t.base))
            assertTrue(luma(t.pressed) < luma(t.shade))
            assertTrue(luma(t.soft) > luma(t.base))
        }
    }

    @Test fun fewerChoicesAndRemovedColoursSnapToTheNearest() {
        assertEquals(12, Accent.choices.size)
        assertEquals(Accent.choices.size, Accent.choices.toSet().size)
        assertEquals(Accent.choices.toList(), Accent.choices.map { Accent.snap(it) })
        assertEquals(Accent.snap(0xFF7CDEC3.toInt()), Accent.SORBET)
        assertEquals(0xFFFFD36C.toInt(), Accent.snap(0xFFF2A81D.toInt()))
        assertEquals(Accent.DEFAULT, Accent.snap(0xFFD6343A.toInt()))
        assertTrue(Accent.snap(0xFF14A6A6.toInt()) in Accent.choices)
        assertTrue(Accent.snap(0xFFEE4C8B.toInt()) in Accent.choices)
        assertEquals(Accent.DEFAULT, Accent.snap(0xFF000000.toInt()))
    }

    @Test fun savedCoralAndSlateBecomeTheirTwins() {
        val sky = 0xFF85CEFF.toInt()
        assertEquals(Accent.DEFAULT, Accent.snap(0xFFFF5946.toInt()))
        assertEquals(sky, Accent.snap(0xFF749BBB.toInt()))
        assertEquals(Accent.DEFAULT, Accent.fromFriendColour("BUNNY", "CORAL"))
        assertEquals(sky, Accent.fromFriendColour("BUNNY", "SLATE"))
        assertEquals(Accent.DEFAULT, Accent.fromFriendColour("SPROUT", null))
        assertEquals(sky, Accent.fromFriendColour("WOLF", null))
    }

    @Test fun everyFriendDefaultColourStaysAvailable() {
        for (animal in listOf("BUNNY", "HOPPER", "CAT", "BEAR", "WOLF", "CUB", "CALICO", "PEAR", "FOX", "SPROUT"))
            assertTrue(animal, Accent.fromFriendColour(animal, null) in Accent.choices.toList())
    }
}
