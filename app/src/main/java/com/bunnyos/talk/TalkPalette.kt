package com.bunnyos.talk

import androidx.compose.ui.graphics.Color
import com.bunnyos.Accent
import com.bunnyos.faces.FaceContrast

/**
 * The walkie's colours, all from the system colour: the background is the colour itself, solid; the grille and
 * words are white on a dark colour and near-black on a light one; and the buttons are a bright candy colour picked
 * to stand out on it. Every value is opaque ARGB.
 */
internal class TalkPalette private constructor(
    val plate: Int,
    val ink: Int,
    val candy: Int,
    val candyLit: Int,
    val candyShade: Int,
    val onCandy: Int,
    /** The system colour on a cream card: the hue, only as dark as it needs to be to show there. */
    val mark: Int,
) {
    val white get() = ink == WHITE

    companion object {
        private const val DARK_INK = 0xFF1E1B19.toInt()
        private const val WHITE = 0xFFFFFFFF.toInt()
        private const val CARD = 0xFFFFFBF4.toInt()
        /** White markings from this contrast up: the mid-tone greens and blues take white too. */
        const val WHITE_ON = 2.5

        /** Sweet-shop colours a button may be: never a brown, an olive or a grey. */
        internal val candies = intArrayOf(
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

        /** The candy for each system colour, as the compass picks its north; any other colour takes the candy that stands out most. */
        internal fun candyFor(base: Int): Int = when (base) {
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
            else -> candies.maxBy { FaceContrast.contrast(it, base) }
        }

        fun of(base: Int): TalkPalette {
            val ink = if (FaceContrast.contrast(WHITE, base) >= WHITE_ON) WHITE else DARK_INK
            val candy = candyFor(base)
            return TalkPalette(
                plate = base, ink = ink, candy = candy,
                candyLit = FaceContrast.mix(candy, WHITE, 25), candyShade = FaceContrast.mix(candy, 0xFF000000.toInt(), 18),
                onCandy = if (FaceContrast.contrast(WHITE, candy) >= 3.0) WHITE else DARK_INK,
                mark = (0..100).map { FaceContrast.mix(base, 0xFF000000.toInt(), it) }.first { FaceContrast.contrast(it, CARD) >= 3.0 },
            )
        }

        private var cache = of(Accent.DEFAULT)
        /** The palette of the system colour now; reading it repaints the reader when the colour changes. */
        val now: TalkPalette get() {
            val b = Accent.base
            return cache.takeIf { it.plate == b } ?: of(b).also { cache = it }
        }
    }
}

internal val talkPlate get() = Color(TalkPalette.now.plate)
internal val talkInk get() = Color(TalkPalette.now.ink)
internal val talkCandy get() = Color(TalkPalette.now.candy)
internal val talkCandyLit get() = Color(TalkPalette.now.candyLit)
internal val talkCandyShade get() = Color(TalkPalette.now.candyShade)
internal val talkOnCandy get() = Color(TalkPalette.now.onCandy)
internal val talkMark get() = Color(TalkPalette.now.mark)
