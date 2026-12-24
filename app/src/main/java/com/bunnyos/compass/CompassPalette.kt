package com.bunnyos.compass

import com.bunnyos.Accent

/**
 * The compass's colours, all from the system colour: the plate is the colour itself, solid; the markings are white on a
 * dark colour and near-black on a light one; and the north half of the needle is a bright candy colour picked to go with it. The south half
 * is the ink, or near-black beside a pale north. Every value is opaque ARGB.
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
) {
    companion object {
        private const val DARK_INK = 0xFF1E1B19.toInt()
        private const val DARK_INK_LIT = 0xFF4A443E.toInt()
        private const val WHITE = 0xFFFFFFFF.toInt()
        /** White markings from this contrast up: the mid-tone greens and blues take white too. */
        const val WHITE_ON = 2.5

        /** Sweet-shop colours a north may be: never a brown, an olive or a grey. */
        internal val candy = intArrayOf(
            0xFF2563FF.toInt(), // royal blue
            0xFF1747D6.toInt(), // cobalt
            0xFF7A3CFF.toInt(), // grape
            0xFFD6249F.toInt(), // magenta
            0xFFB3126F.toInt(), // raspberry
            0xFFFF2E93.toInt(), // hot pink
            0xFFB6F23A.toInt(), // lime
            0xFFFFE23D.toInt(), // lemon
            0xFFFFF27A.toInt(), // pale lemon
            0xFFB5FFF5.toInt(), // pale aqua
        )

        /** The north for each system colour, chosen by eye; any other colour takes the candy that stands out most on it. */
        private fun northFor(base: Int): Int = when (base) {
            0xFFFFDBAD.toInt() -> 0xFF2563FF.toInt() // Vanilla: royal blue
            0xFFFFB388.toInt() -> 0xFF7A3CFF.toInt() // Peach: grape
            0xFFBE896E.toInt() -> 0xFFB5FFF5.toInt() // Cocoa: pale aqua
            Accent.DEFAULT -> 0xFFB5FFF5.toInt() // Orange: pale aqua
            0xFFFFD36C.toInt() -> 0xFF7A3CFF.toInt() // Honey: grape
            0xFF2FAE5B.toInt() -> 0xFFFFF27A.toInt() // Green: pale lemon
            Accent.SORBET -> 0xFFD6249F.toInt() // Sorbet: magenta
            0xFF85CEFF.toInt() -> 0xFFB3126F.toInt() // Sky: raspberry
            0xFF2E7DE6.toInt() -> 0xFFFFE23D.toInt() // Blue: lemon
            0xFFC3A3FA.toInt() -> 0xFFB3126F.toInt() // Lilac: raspberry
            0xFF8E5BE8.toInt() -> 0xFFB6F23A.toInt() // Violet: lime
            Accent.ROSE -> 0xFF1747D6.toInt() // Rose: cobalt
            else -> candy.maxBy { Accent.contrast(it, base) }
        }

        fun of(base: Int): CompassPalette {
            // white markings on any colour dark enough to carry them
            val ink = if (Accent.contrast(WHITE, base) >= WHITE_ON) WHITE else DARK_INK
            val (h, s, _) = Accent.toHsl(base)
            val north = northFor(base)
            val (nh, ns, nl) = Accent.toHsl(north)
            val pale = nl > .55f
            val white = ink == WHITE
            val softInk = Accent.fromHsl(h, s * .5f, .86f)
            return CompassPalette(
                plate = base,
                ink = ink, inkLit = if (white) softInk else DARK_INK_LIT,
                north = north, northLit = Accent.fromHsl(nh, ns, nl + .1f), northShade = Accent.fromHsl(nh, ns, nl - .1f),
                south = if (pale || !white) DARK_INK else ink,
                southLit = if (pale || !white) DARK_INK_LIT else softInk,
            )
        }
    }
}
