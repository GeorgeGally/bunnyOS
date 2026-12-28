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
        // the old Red is Cherry now
        assertEquals(Accent.CHERRY, Accent.snap(0xFFD6343A.toInt()))
        assertTrue(Accent.snap(0xFF14A6A6.toInt()) in Accent.choices)
        assertTrue(Accent.snap(0xFFEE4C8B.toInt()) in Accent.choices)
        assertEquals(Accent.DEFAULT, Accent.snap(0xFF000000.toInt()))
    }

    @Test fun noTwoChoicesLookAlike() {
        val all = Accent.choices
        for (i in all.indices) for (j in 0 until i)
            assertTrue("${Accent.nameOf(all[i])} and ${Accent.nameOf(all[j])}", Accent.distance(all[i], all[j]) >= 20.0)
        assertTrue("Coral was too near Orange", Accent.distance(Accent.DEFAULT, 0xFFFF5946.toInt()) < 20.0)
    }

    @Test fun thereIsOneLightBlue() {
        fun lightBlue(c: Int) = Accent.toHsl(c).let { (h, _, l) -> h in 195f..250f && l > .55f }
        assertEquals(listOf("Sky"), Accent.choices.filter(::lightBlue).map(Accent::nameOf))
        assertTrue("Slate was a second one", lightBlue(0xFF749BBB.toInt()))
    }

    /** Red, orange, yellow, green, teal, blue, purple, pink, then the neutrals. */
    private fun family(c: Int): Int {
        val (h, s, _) = Accent.toHsl(c)
        if (s < .12f) return 8
        return listOf(10f, 40f, 70f, 155f, 195f, 250f, 290f, 345f).indexOfFirst { h < it }.coerceAtLeast(0)
    }

    @Test fun choicesRunThroughTheRainbowLightToDark() {
        val sorted = Accent.choices.sortedWith(compareBy({ family(it) }, { -Accent.toHsl(it).third }))
        assertEquals(sorted.map(Accent::nameOf), Accent.choices.map(Accent::nameOf))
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
