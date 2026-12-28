package com.bunnyos.alarms

import com.bunnyos.Accent
import com.bunnyos.Ground
import com.bunnyos.faces.FaceContrast
import androidx.compose.ui.graphics.toArgb
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test

class CardInkTest {
    @After fun reset() = Accent.paint(Accent.DEFAULT)

    private fun eachColour(check: (String) -> Unit) {
        for (c in Accent.choices) { Accent.paint(c); check(Accent.nameOf(c)) }
    }

    // the captain's report: Bluetooth cards were white with white words on Blue. Words on a card must read on the card
    // itself (WCAG 4.5:1 for body text) on every system colour, whatever the ground's own ink is
    @Test fun wordsOnACardReadOnEverySystemColour() = eachColour { name ->
        for (part in intArrayOf(CARD_LIT, CARD, CARD_SHADE)) {
            val ratio = FaceContrast.contrast(cardInk.toArgbInt(), part)
            assertTrue("$name: card words ${"%.2f".format(ratio)}:1", ratio >= 4.5)
        }
    }

    @Test fun onBlueTheGroundWritesWhiteButTheCardDoesNot() {
        Accent.paint(Accent.choices.first { Accent.nameOf(it) == "Blue" })
        assertTrue(FaceContrast.contrast(Ground.ink, CARD) < 1.5)
        assertTrue(FaceContrast.contrast(cardInk.toArgbInt(), CARD) >= 4.5)
    }

    @Test fun wordsOnACandyButtonRead() = eachColour { name ->
        val ratio = FaceContrast.contrast(onCandy.toArgbInt(), Ground.candy)
        assertTrue("$name: candy button words ${"%.2f".format(ratio)}:1", ratio >= 3.0)
    }

    @Test fun litDigitsStandOutOnACardAndOnTheGround() = eachColour { name ->
        for (under in intArrayOf(CARD, Ground.colour)) {
            val ratio = FaceContrast.contrast(digitColour(under), under)
            assertTrue("$name: digits ${"%.2f".format(ratio)}:1", ratio >= DIGIT_CONTRAST)
        }
    }

    private fun androidx.compose.ui.graphics.Color.toArgbInt(): Int = toArgb()

    // the captain's report: the hours and minutes not picked were brown on the purple ground. They come from the ground's
    // own hue on every system colour, are never muddy (brown, olive, grey), and can still be told from the ground
    @Test fun valuesNotPickedInAWheelAreNeverMuddyAndStillShow() = eachColour { name ->
        val under = Ground.colour
        val rest = restColour(under)
        assertTrue("$name: resting digits are muddy", !com.bunnyos.Candy.muddy(rest) || FaceContrast.isDark(under))
        val ratio = FaceContrast.contrast(rest, under)
        assertTrue("$name: resting digits ${"%.2f".format(ratio)}:1", ratio >= 1.5)
        val hueGap = kotlin.math.abs(Accent.toHsl(rest).first - Accent.toHsl(under).first).let { minOf(it, 360f - it) }
        assertTrue("$name: resting digits left the ground's hue by $hueGap", FaceContrast.isDark(under) || hueGap < 8f)
    }

    @Test fun theOldBrownIsGone() = eachColour { name ->
        assertTrue(name, restColour(Ground.colour) != 0xFF967169.toInt() && restColour(Ground.colour) != 0xFF67433F.toInt())
    }
}
