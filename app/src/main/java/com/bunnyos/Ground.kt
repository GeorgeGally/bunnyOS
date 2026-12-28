package com.bunnyos

import androidx.compose.ui.graphics.Color

/**
 * What every screen stands on: the system colour chosen in the Friend's settings, solid, edge to edge. Its [ink] is
 * for writing and thin marks (white on a dark colour, near-black on a light one), and its [candy] for figures, the
 * Friend and anything that should pop. The pager lays [colour] under every page, so a new screen gets it by default;
 * a screen that paints its own background should paint this one.
 */
object Ground {
    val colour: Int get() = Accent.base
    /** White on a dark colour, near-black on a light one: the same rule as the clock's own writing, so Blue reads white everywhere. */
    val ink: Int get() = if (dark) 0xFFFFFFFF.toInt() else 0xFF1E1B19.toInt()
    val candy: Int get() = Candy.behind(colour)
    /** True on a dark system colour, where writing is white. */
    val dark: Boolean get() = com.bunnyos.faces.FaceContrast.isDark(colour)

    val color: Color get() = Color(colour)
    val inkColor: Color get() = Color(ink)
    val candyColor: Color get() = Color(candy)
}
