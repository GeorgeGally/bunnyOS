package com.bunnyos.compass

import com.bunnyos.Accent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CompassPaletteTest {
    /**
     * WCAG 2 asks 3:1 for graphics that must be seen: the south half on the plate; white markings
     * are used down to 2.5:1, as on the greens, and dark ones read far above it. The candy north
     * is the Friend's candy, as on every other screen: alone where it shows at 2.2:1, else edged in dark ink that reads at 3:1.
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
            // the captain's call: north is the same accent every other screen uses, the Friend's candy
            assertEquals("$name north is the Friend's candy", com.bunnyos.Candy.behind(base), p.north)
            assertTrue("$name north is muddy", !com.bunnyos.Candy.muddy(p.north))
            // it shows on the plate by itself (2.2:1), or wears a dark edge that does (3:1, WCAG for graphics)
            val alone = Accent.contrast(p.north, p.plate)
            val edge = p.northEdge
            if (alone >= CompassPalette.NORTH_ALONE) assertEquals("$name needs no edge", null, edge)
            else assertTrue("$name north ${"%.2f".format(alone)}:1 has no readable edge", edge != null && Accent.contrast(edge, p.plate) >= 3.0)
            println("%-8s ink #%06X plate #%06X north #%06X %.1f edge %s south #%06X %.1f".format(name, p.ink and 0xFFFFFF, base and 0xFFFFFF, p.north and 0xFFFFFF,
                Accent.contrast(p.north, p.plate), edge != null, p.south and 0xFFFFFF, Accent.contrast(p.south, p.plate)))
        }
    }
}
