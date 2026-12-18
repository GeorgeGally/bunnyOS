package com.bunnyos.faces

import com.bunnyos.face.ClockPalette
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * How a watch face keeps its marks readable on, or in, any system colour: the arithmetic of tools/face_contrast.py, which
 * colours the faces, for the parts the app draws itself. FaceContrastTest holds the two together.
 */
internal object FaceContrast {
    /** WCAG contrast of text. */
    const val MIN = 4.5
    /** Relative luminance below which ink on the colour gives way to white. */
    private const val DARK = 0.25
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val BLACK = 0xFF000000.toInt()
    /** The lightest part of the Friend's sign. */
    private const val SIGN_PANEL = 0xFF3A2B42.toInt()

    /** WCAG relative luminance, 0 for black to 1 for white. */
    fun luminance(colour: Int): Double {
        fun lin(shift: Int): Double {
            val v = (colour shr shift and 0xFF) / 255.0
            return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * lin(16) + 0.7152 * lin(8) + 0.0722 * lin(0)
    }

    fun contrast(a: Int, b: Int): Double {
        val x = luminance(a); val y = luminance(b)
        return (max(x, y) + 0.05) / (min(x, y) + 0.05)
    }

    fun isDark(colour: Int) = luminance(colour) < DARK

    /** [colour] with [percent] of [other] in it. */
    fun mix(colour: Int, other: Int, percent: Int): Int {
        fun channel(shift: Int) = ((colour shr shift and 0xFF) * (100 - percent) + (other shr shift and 0xFF) * percent + 50) / 100 shl shift
        return BLACK or channel(16) or channel(8) or channel(0)
    }

    /** [colour], only as much darker as it takes to stand off the light [against]. */
    fun darkened(colour: Int, against: Int) = until(colour, BLACK, against)

    /** [colour], only as much lighter as it takes to stand off the dark [against]. */
    fun lightened(colour: Int, against: Int) = until(colour, WHITE, against)

    private fun until(colour: Int, towards: Int, against: Int): Int =
        (0..100).firstOrNull { contrast(mix(colour, towards, it), against) >= MIN }?.let { mix(colour, towards, it) } ?: towards

    /** Almost white, with a breath of [colour]. */
    fun tint(colour: Int) = mix(colour, WHITE, 88)

    /** [colour] for a mark on the cream dial. */
    fun onDial(colour: Int) = darkened(colour, ClockPalette.DIAL_SHADE)

    /** What the time on the Friend's sign lies on, and the time itself. */
    fun signPanel(colour: Int) = if (isDark(colour)) darkened(mix(colour, BLACK, 20), tint(colour)) else SIGN_PANEL
    fun signInk(colour: Int) = if (isDark(colour)) tint(colour) else lightened(colour, SIGN_PANEL)
}
