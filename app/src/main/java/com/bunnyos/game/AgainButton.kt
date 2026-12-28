package com.bunnyos.game

/**
 * The size and place of every game's play-again button, in dial widths, so they all match: half the dial wide and
 * tall enough for a child's finger, high enough off the round edge to sit whole on the screen, with room above it.
 */
internal object AgainButton {
    const val WIDTH = .5f
    const val HEIGHT = .15f
    const val CENTER_Y = .735f
    /** The words on it, as a share of the dial. */
    const val TEXT = .066f
}
