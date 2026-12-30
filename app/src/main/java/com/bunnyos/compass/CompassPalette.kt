package com.bunnyos.compass

import com.bunnyos.Accent

/**
 * The compass's colours, all from the system colour: the plate is the colour itself, solid; the markings are white on a
 * dark colour and near-black on a light one; and the north half of the needle is the same accent every other screen uses,
 * the Friend's candy (Candy.behind), edged in dark ink where it is too pale to stand alone. The south half is the ink, or
 * near-black beside a pale north. Every value is opaque ARGB.
 */
internal class CompassPalette(
    val plate: Int,
    val ink: Int,
    val inkLit: Int,
    val north: Int,
    val northLit: Int,
    val northShade: Int,
    val south: Int,
    val southLit: Int,
    /** A thin dark edge round the north half, when the north alone does not stand out on the plate; else null. */
    val northEdge: Int?,
) {
    companion object {
        private const val DARK_INK = 0xFF1E1B19.toInt()
        private const val DARK_INK_LIT = 0xFF4A443E.toInt()
        private const val WHITE = 0xFFFFFFFF.toInt()
        /** White markings from this contrast up: the mid-tone greens and blues take white too. */
        const val WHITE_ON = 2.5

        /** Below this the north half gets a thin dark edge, so a pale accent on a pale plate still shows its shape. */
        const val NORTH_ALONE = 2.2

        fun of(base: Int): CompassPalette {
            // white markings on any colour dark enough to carry them
            val ink = if (Accent.contrast(WHITE, base) >= WHITE_ON) WHITE else DARK_INK
            val (h, s, _) = Accent.toHsl(base)
            val north = com.bunnyos.Candy.behind(base)
            val tints = Accent.tints(north)
            val (_, _, nl) = Accent.toHsl(north)
            val pale = nl > .55f
            val white = ink == WHITE
            val softInk = Accent.fromHsl(h, s * .5f, .86f)
            return CompassPalette(
                plate = base,
                ink = ink, inkLit = if (white) softInk else DARK_INK_LIT,
                north = north, northLit = tints.lit, northShade = tints.shade,
                south = if (pale || !white) DARK_INK else ink,
                southLit = if (pale || !white) DARK_INK_LIT else softInk,
                northEdge = if (Accent.contrast(north, base) >= NORTH_ALONE) null else DARK_INK,
            )
        }
    }
}
