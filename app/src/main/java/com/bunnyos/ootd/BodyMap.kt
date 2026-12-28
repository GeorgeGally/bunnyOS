package com.bunnyos.ootd

import kotlin.math.cos
import kotlin.math.sin

/**
 * Where on her a tap lands, in the figure's canvas pixels (480 x 640, facing front): which kind of thing she wears
 * there. A tap on her hat chooses hats, on her eyes glasses, on her cheeks or mouth her face, beside her face her
 * earrings, elsewhere on her head her hair, then her top, skirt or trousers, socks, shoes, and the bag in her hand.
 * The places hold whether or not she wears anything there, so a hat can be chosen when she has none.
 */
internal object BodyMap {
    /** The kind (a category id) at ([x], [y]), or null off her. [dress]: she wears a dress, which runs down over her hips. */
    fun kindAt(x: Float, y: Float, dress: Boolean = false): String? = when {
        x < 50f || x > 430f || y < 0f || y > 640f -> null
        y < 62f -> if (x in 90f..390f) "head" else null
        y < 250f -> when {
            y in 125f..176f && x in 140f..340f -> "glasses"
            y in 176f..232f && x in 160f..320f -> "face"
            y in 176f..245f && (x < 160f || x > 320f) && x in 80f..400f -> "ears"
            else -> "hair"
        }
        x < 178f && y in 420f..555f -> "bag"
        y < (if (dress) 475f else 395f) -> if (x in 100f..380f) "tops" else null
        y < 490f -> if (x in 130f..350f) "bottoms" else null
        y < 556f -> if (x in 170f..310f) "socks" else null
        else -> if (x in 150f..330f) "shoes" else null
    }

    /** How she answers a tap on [kind]: a hop for her head, a giggle for her face, a twirl for her clothes. */
    fun reaction(kind: String?): Reaction = when (kind) {
        "head", "hair", "glasses", "ears" -> Reaction.HOP
        "face" -> Reaction.GIGGLE
        else -> Reaction.TWIRL
    }

    /** The kinds that are worn on her head: choosing one zooms in on it. */
    val headKinds = setOf("hair", "face", "glasses", "head", "ears")
}

internal enum class Reaction { HOP, GIGGLE, TWIRL }

/**
 * The slim arc under her feet that shows the pieces of the kind being chosen, as borderless pictures on the system
 * colour. Up to [SHOWN] at a time, [STEP_DEG] apart on a ring [RING] dial widths from the middle; with more, the arc
 * shows the ones around what she wears, so a tap on the last one moves along.
 */
internal object Strip {
    const val RING = .41f
    const val STEP_DEG = 30f
    const val SHOWN = 3
    /** The drawn size of a piece, in dial widths; the one she wears is drawn [WORN_SCALE] bigger. */
    const val ART = .156f
    const val WORN_SCALE = 1.15f
    /** How far a piece answers a tap, in dial widths from its middle: half the gap to the next. */
    val HIT = (RING * sin(Math.toRadians(STEP_DEG / 2.0)).toFloat())

    /** Where the [k] pieces stand, in dial widths from the middle (y down), left to right. */
    fun spots(k: Int): List<Pair<Float, Float>> = List(k) { i ->
        val deg = 180f + ((k - 1) / 2f - i) * STEP_DEG
        val a = Math.toRadians(deg.toDouble())
        (RING * sin(a)).toFloat() to (-RING * cos(a)).toFloat()
    }

    /** Which of [n] pieces show when piece [at] is worn: [SHOWN] in a row with it in the middle where it can be. */
    fun window(at: Int, n: Int): IntRange {
        if (n <= SHOWN) return 0 until n
        val first = (at - 1).coerceIn(0, n - SHOWN)
        return first until first + SHOWN
    }
}
