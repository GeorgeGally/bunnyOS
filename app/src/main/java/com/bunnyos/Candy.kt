package com.bunnyos

/**
 * Light, soft-bright sweet-shop colours to set against the system colour: the Friend wears one in front of a screen of
 * the system colour. Never dark or heavy (no navy, no deep purple), and never a brown, an olive or a grey: see [light]
 * and [muddy]. Every value is opaque ARGB.
 */
object Candy {
    /** The candy behind [accent], chosen by eye for each choice; any other colour takes a light turn of the wheel. */
    fun behind(accent: Int): Int = when (accent) {
        0xFFFFDBAD.toInt() -> 0xFFA98BFF.toInt() // Vanilla: lavender
        0xFFFFB388.toInt() -> 0xFF6FD3F5.toInt() // Peach: sky blue
        Accent.CHERRY -> 0xFF6FE8B4.toInt() // Cherry: mint
        Accent.DEFAULT -> 0xFF7CF0E6.toInt() // Orange: aqua
        0xFFFFD36C.toInt() -> 0xFFA98BFF.toInt() // Honey: lavender
        0xFF2FAE5B.toInt() -> 0xFFFF7EC4.toInt() // Green: bubblegum pink
        Accent.SORBET -> 0xFFFF74B4.toInt() // Sorbet: candy pink
        0xFF85CEFF.toInt() -> 0xFFFF7AB0.toInt() // Sky: candy pink
        0xFF2E7DE6.toInt() -> 0xFFFFE23D.toInt() // Blue: lemon
        0xFFC3A3FA.toInt() -> 0xFF6FE8B4.toInt() // Lilac: mint (pale lemon looked washed out on it; pink melts into it)
        0xFF8E5BE8.toInt() -> 0xFFB6F23A.toInt() // Violet: lime
        Accent.ROSE -> 0xFF5FE0C8.toInt() // Rose: mint aqua
        else -> Accent.toHsl(accent).let { (h, _, _) -> Accent.fromHsl(h + 180f, .9f, .78f) }
    }

    /** Light enough to be a Friend: WCAG luminance at least .3 and HSL lightness at least .58, so never navy or deep. */
    fun light(colour: Int): Boolean =
        com.bunnyos.faces.FaceContrast.luminance(colour) >= .3 && Accent.toHsl(colour).let { (_, _, l) -> l >= .58f }

    /**
     * A brown, an olive or a grey: an orange-to-yellow-green hue that is dull, dim, or both a little, or any hue with
     * hardly any colour. Darkening an orange or a yellow is how one usually comes about; a deep but vivid orange is not one.
     */
    fun muddy(colour: Int): Boolean {
        val (h, s, l) = Accent.toHsl(colour)
        val warm = h in 15f..90f
        return s < .25f || (warm && (s < .5f || l < .35f || (l < .5f && s < .7f)))
    }

    /** Words and thin marks on [candy]: white or near-black, whichever stands out more. */
    fun ink(candy: Int): Int = if (com.bunnyos.faces.FaceContrast.contrast(WHITE, candy) >= com.bunnyos.faces.FaceContrast.contrast(INK, candy)) WHITE else INK

    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val INK = 0xFF1E1B19.toInt()
}
