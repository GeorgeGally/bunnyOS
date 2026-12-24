package com.bunnyos.compass

import com.bunnyos.Accent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CompassPaletteTest {
    /**
     * WCAG 2 asks 3:1 for graphics that must be seen: the south half on the plate; white markings
     * are used down to 2.5:1, as on the greens, and dark ones read far above it. The candy north
     * keeps at least 2.2:1 on the mid-tone plates, where no bright colour reaches 3:1, and sits beside a south that does.
     */
    @Test fun everySystemColourGivesAReadableCompassWithACandyNorth() {
        for (base in Accent.choices) {
            val p = CompassPalette.of(base)
            val name = Accent.nameOf(base)
            assertEquals(name, base, p.plate)
            val white = p.ink == 0xFFFFFFFF.toInt()
            // white wherever white reads (the oracle: WCAG contrast of white on the colour), dark elsewhere
            assertEquals("$name markings", Accent.contrast(0xFFFFFFFF.toInt(), base) >= CompassPalette.WHITE_ON, white)
            assertTrue("$name ink on plate ${Accent.contrast(p.ink, p.plate)}", Accent.contrast(p.ink, p.plate) >= CompassPalette.WHITE_ON)
            assertTrue("$name south on plate ${Accent.contrast(p.south, p.plate)}", Accent.contrast(p.south, p.plate) >= 3.0)
            assertTrue("$name north on plate ${Accent.contrast(p.north, p.plate)}", Accent.contrast(p.north, p.plate) >= 2.2)
            assertTrue("$name north is candy", p.north in CompassPalette.candy)
            // a candy is never muddy: saturated, and neither near-black nor near-white
            val (_, s, l) = Accent.toHsl(p.north)
            assertTrue("$name north saturation $s", s >= .7f)
            assertTrue("$name north lightness $l", l in .3f..0.9f)
            println("%-8s ink #%06X plate #%06X north #%06X %.1f south #%06X %.1f".format(name, p.ink and 0xFFFFFF, base and 0xFFFFFF, p.north and 0xFFFFFF,
                Accent.contrast(p.north, p.plate), p.south and 0xFFFFFF, Accent.contrast(p.south, p.plate)))
        }
    }
}
