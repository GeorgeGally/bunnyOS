package com.bunnyos

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandyTest {
    private fun hex(rgb: Int) = (0xFF000000.toInt() or rgb)

    @Test fun `browns, olives and greys are muddy, and sweet-shop colours are not`() {
        // CSS's saddle brown, sienna, olive and grey; the old Cocoa choice; an orange and a yellow darkened to brown and olive
        for ((name, c) in listOf("saddle brown" to 0x8B4513, "sienna" to 0xA0522D, "olive" to 0x808000, "grey" to 0x808080,
            "cocoa" to 0xBE896E, "dark orange" to 0x8A3A10, "dark yellow" to 0x7A6A1E, "khaki drab" to 0x9A8F5C)) {
            assertTrue(name, Candy.muddy(hex(c)))
        }
        for ((name, c) in listOf("lemon" to 0xFFE23D, "lime" to 0xB6F23A, "aqua" to 0x7CF0E6, "bubblegum" to 0xFF7EC4,
            "lavender" to 0xA98BFF, "sky" to 0x6FD3F5, "tangerine" to 0xFF8A3D)) {
            assertFalse(name, Candy.muddy(hex(c)))
        }
    }

    @Test fun `navy, royal blue and grape are too heavy for a Friend, and pastel brights are light enough`() {
        for ((name, c) in listOf("navy" to 0x1F2A6B, "royal blue" to 0x2563FF, "grape" to 0x7A3CFF, "hot pink" to 0xC2185B)) {
            assertFalse(name, Candy.light(hex(c)))
        }
        for ((name, c) in listOf("lemon" to 0xFFE23D, "aqua" to 0x7CF0E6, "lavender" to 0xA98BFF, "bubblegum" to 0xFF7EC4)) {
            assertTrue(name, Candy.light(hex(c)))
        }
    }

    @Test fun `every Friend colour is light, soft-bright and never muddy, for every choice and any other colour`() {
        val others = (0 until 360 step 10).flatMap { h -> listOf(.3f, .5f, .7f).map { l -> Accent.fromHsl(h.toFloat(), .8f, l) } }
        for (c in Accent.choices.toList() + others) {
            val candy = Candy.behind(c)
            val name = "%06x -> %06x".format(c and 0xFFFFFF, candy and 0xFFFFFF)
            assertTrue(name, Candy.light(candy))
            assertFalse(name, Candy.muddy(candy))
        }
    }

    @Test fun `no system colour, nor any of its tints, comes out muddy`() {
        for (c in Accent.choices.toList()) {
            val t = Accent.tints(c)
            for ((name, tint) in listOf("base" to t.base, "lit" to t.lit, "shade" to t.shade, "pressed" to t.pressed, "soft" to t.soft, "glint" to t.glint)) {
                assertFalse("%06x %s %06x".format(c and 0xFFFFFF, name, tint and 0xFFFFFF), Candy.muddy(tint))
            }
        }
    }

    // the captain on the Lilac watch: "maybe yellow isn't the best accent colour". Mint was picked over pink and aqua.
    @Test fun `on Lilac the Friend wears mint, not yellow`() {
        val (hue, _, _) = Accent.toHsl(Candy.behind(0xFFC3A3FA.toInt()))
        assertTrue("hue $hue", hue in 140f..170f)
    }
}
