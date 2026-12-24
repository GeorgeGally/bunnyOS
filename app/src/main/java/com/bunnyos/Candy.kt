package com.bunnyos

/**
 * Bright sweet-shop colours to set against the system colour: the Friend wears one in front of a screen of the system
 * colour. Never a brown, an olive or a grey. Every value is opaque ARGB.
 */
object Candy {
    /** The candy behind [accent], chosen by eye for each choice; any other colour takes a bright turn of the wheel. */
    fun behind(accent: Int): Int = when (accent) {
        0xFFFFDBAD.toInt() -> 0xFF7A3CFF.toInt() // Vanilla: grape
        0xFFFFB388.toInt() -> 0xFF2563FF.toInt() // Peach: royal blue
        0xFFBE896E.toInt() -> 0xFF3DDC97.toInt() // Cocoa: mint
        Accent.DEFAULT -> 0xFF7CF0E6.toInt() // Orange: aqua
        0xFFFFD36C.toInt() -> 0xFF7A3CFF.toInt() // Honey: grape
        0xFF2FAE5B.toInt() -> 0xFFFF5CB8.toInt() // Green: bubblegum pink
        Accent.SORBET -> 0xFFFF2E93.toInt() // Sorbet: hot pink
        0xFF85CEFF.toInt() -> 0xFFFF2E93.toInt() // Sky: hot pink
        0xFF2E7DE6.toInt() -> 0xFFFFE23D.toInt() // Blue: lemon
        0xFFC3A3FA.toInt() -> 0xFFFFF27A.toInt() // Lilac: pale lemon
        0xFF8E5BE8.toInt() -> 0xFFB6F23A.toInt() // Violet: lime
        Accent.ROSE -> 0xFF2563FF.toInt() // Rose: royal blue
        else -> Accent.toHsl(accent).let { (h, _, _) -> Accent.fromHsl(h + 180f, .9f, .6f) }
    }

    /** Words and thin marks on [candy]: white or near-black, whichever stands out more. */
    fun ink(candy: Int): Int = if (com.bunnyos.faces.FaceContrast.contrast(WHITE, candy) >= com.bunnyos.faces.FaceContrast.contrast(INK, candy)) WHITE else INK

    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val INK = 0xFF1E1B19.toInt()
}
