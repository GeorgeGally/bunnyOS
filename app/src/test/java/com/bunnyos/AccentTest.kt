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
}
