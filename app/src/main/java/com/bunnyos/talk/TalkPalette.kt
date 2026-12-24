package com.bunnyos.talk

import androidx.compose.ui.graphics.Color
import com.bunnyos.Accent
import com.bunnyos.faces.FaceContrast

/**
 * The walkie's colours, all from the system colour: the background is the colour itself, solid; the grille and
 * words are white on a dark colour and near-black on a light one; and the buttons are the [com.bunnyos.Candy] colour that
 * goes with it, as the Friend wears. Every value is opaque ARGB.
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

        fun of(base: Int): TalkPalette {
            val ink = if (FaceContrast.contrast(WHITE, base) >= WHITE_ON) WHITE else DARK_INK
            val candy = com.bunnyos.Candy.behind(base)
            return TalkPalette(
                plate = base, ink = ink, candy = candy,
                candyLit = FaceContrast.mix(candy, WHITE, 25), candyShade = FaceContrast.mix(candy, 0xFF000000.toInt(), 18),
                onCandy = com.bunnyos.Candy.ink(candy),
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
