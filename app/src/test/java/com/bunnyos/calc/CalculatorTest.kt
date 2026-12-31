package com.bunnyos.calc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import androidx.compose.ui.graphics.toArgb
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class CalculatorTest {
    /** Presses keys as [CalcWorld.debugStage] does: digits, + - x / = and c. */
    private fun type(keys: String): Calculator = keys.fold(Calculator()) { sum, k ->
        when (k) {
            in '0'..'9' -> sum.digit(k - '0')
            '+' -> sum.sign(Op.ADD)
            '-' -> sum.sign(Op.SUBTRACT)
            'x' -> sum.sign(Op.MULTIPLY)
            '/' -> sum.sign(Op.DIVIDE)
            '=' -> sum.equal()
            else -> Calculator()
        }
    }

    private fun reads(keys: String) = type(keys).lines()

    @Test fun theFourSumsComeOutInWholeNumbers() {
        assertEquals(listOf("46"), reads("12+34="))
        assertEquals(listOf("\u22122"), reads("3-5="))
        assertEquals(listOf("42"), reads("6x7="))
        assertEquals(listOf("4"), reads("12/3="))
        assertEquals(listOf("3 r 1"), reads("7/2="))
    }

    @Test fun theDisplayFollowsTheTyping() {
        assertEquals(listOf("0"), reads(""))
        assertEquals(listOf("5"), reads("05"))
        assertEquals("no more than four digits", listOf("1234"), reads("12345"))
        assertEquals("the sign stays on show while the second number waits", listOf("12+"), reads("12+"))
        assertEquals(Op.SUBTRACT, type("12+-").op)
        assertEquals(listOf("0"), reads("12+3c"))
        assertEquals("equals with nothing to work out changes nothing", type("12+"), type("12+="))
        assertEquals(type("12"), type("12="))
    }

    // the captain: typing 7x7 should show the x until enter
    @Test fun theWholeSumIsOnShowUntilEquals() {
        assertEquals(listOf("7"), reads("7"))
        assertEquals(listOf("7\u00D7"), reads("7x"))
        assertEquals(listOf("7\u00D77"), reads("7x7"))
        assertEquals(listOf("49"), reads("7x7="))
        assertEquals(listOf("12+34"), reads("12+34"))
        assertEquals(listOf("9\u22123"), reads("9-3"))
        assertEquals(listOf("8\u00F72"), reads("8/2"))
        assertEquals("a changed sign shows the new one", listOf("12\u2212"), reads("12+-"))
        assertEquals("a second sign shows the first answer and the new sign", listOf("9\u00D7"), reads("4+5x"))
        assertEquals(listOf("9999\u00D79999"), reads("9999x9999"))
        assertEquals("a long answer carried on keeps the next number on its own line", listOf("99980001\u00D7", "9999"), reads("9999x9999=x9999"))
    }

    @Test fun anAnswerStartsTheNextSum() {
        assertEquals("a digit after an answer starts again", listOf("7"), reads("1+1=7"))
        assertEquals("a sign after an answer carries it on", listOf("5"), reads("1+1=+3="))
        assertEquals("a second sign works out the first sum", listOf("9"), reads("1+2x3="))
        assertNull(type("1+1=7").held)
    }

    @Test fun dividingByZeroIsAFriendlyOops() {
        val oops = type("8/0=")
        assertEquals(Answer.DivideByZero, oops.answer)
        assertEquals(listOf("Oops!"), oops.lines())
        assertEquals("a sign leaves the oops on show", oops, oops.sign(Op.ADD))
        assertEquals(Answer.DivideByZero, type("8/0+").answer)
        assertEquals(listOf("3"), oops.digit(3).lines())
        assertEquals(listOf("0"), reads("0/5="))
    }

    @Test fun longAnswersKeepEveryLineShortEnoughToRead() {
        assertEquals(listOf("99980001"), reads("9999x9999="))
        assertEquals(listOf("\u22129998"), reads("1-9999="))
        assertEquals(listOf("4999 r 1"), reads("9999/2="))
        assertEquals("a long remainder takes a line of its own", listOf("14282", "r 6001"), reads("9999x9999=/7000="))
        assertEquals(Answer.TooBig, type("9999x9999=x2=").answer)
        assertEquals(listOf("Too big!"), reads("9999x9999=x2="))
        val long = listOf("9999x9999=", "0-9999=x9999=", "9999x9999=/7=", "9999x9999=/7000=", "8/0=", "9999x9999=x9=")
        for (keys in long) for (line in reads(keys)) assertTrue("$keys reads $line", line.length <= Calculator.LINE)
    }

    @Test fun everyKeyIsThereOnceInsideTheRoundScreenAndClearOfTheOthers() {
        val spots = CalcKeys.spots
        assertEquals("789/456x123-0c=+", spots.map { it.key.typed }.joinToString(""))
        for (a in spots) {
            // the farthest point of a rounded key: its corner's middle, then the corner's own radius
            val reach = hypot(abs(a.x - .5f) + a.halfWidth - CalcKeys.ROUND, abs(a.y - .5f) + a.halfHeight - CalcKeys.ROUND) + CalcKeys.ROUND
            assertTrue("${a.key.label} is cut off", reach <= .5f)
            for (b in spots) if (a !== b) {
                val apart = abs(a.x - b.x) >= a.halfWidth + b.halfWidth + .01f || abs(a.y - b.y) >= a.halfHeight + b.halfHeight + .01f
                assertTrue("${a.key.label} touches ${b.key.label}", apart)
            }
        }
        // the top row leaves room above it, under the screen
        assertTrue(CalcKeys.TOP_ROW - CalcKeys.HALF_HEIGHT - CalcScreen.BOTTOM >= .04f)
        val corner = hypot(.5f - CalcScreen.LEFT - CalcScreen.ROUND, .5f - CalcScreen.TOP - CalcScreen.ROUND) + CalcScreen.ROUND
        assertTrue("the screen is cut off", corner <= .5f)
    }

    @Test fun theSplashKeysAreAllUpBeforeItsFaceCheers() {
        for (i in 0 until CalcHeroBeat.KEYS) {
            assertEquals(0f, CalcHeroBeat.popped(i, 0f), 0f)
            assertEquals(1f, CalcHeroBeat.popped(i, CalcHeroBeat.CHEER), .06f)
        }
        assertTrue(CalcHeroBeat.CHEER < com.bunnyos.alarms.SPLASH_ACT - .4f)
        // the splash makes way the moment its act, played at its pace, is over
        assertEquals(com.bunnyos.alarms.SPLASH_ACT / com.bunnyos.alarms.SPLASH_PACE * 1000f, com.bunnyos.alarms.SPLASH_MS.toFloat(), 1f)
    }

    @Test fun theColoursFollowTheSystemColourAndTheKeysStayCream() {
        val colours = com.bunnyos.Accent.choices.map { CalcPalette.of(it) } + CalcPalette.of(null)
        assertEquals("every system colour its own body", colours.size, colours.map { it.body }.toSet().size)
        for ((accent, c) in com.bunnyos.Accent.choices.zip(colours)) {
            assertEquals("the body is the system colour itself", androidx.compose.ui.graphics.Color(accent), c.body)
            assertTrue("digits read on the cream keys", CalcPalette.contrast(c.ink, CalcPalette.cream) >= 2f)
            assertTrue("signs read on their keys", CalcPalette.contrast(c.onSign, c.sign) >= 1.7f)
            // the sign keys are the Friend's candy, a colour well round the wheel from the body's
            val turn = kotlin.math.abs(com.bunnyos.Accent.toHsl(c.sign.toArgb()).first - com.bunnyos.Accent.toHsl(accent).first).let { minOf(it, 360f - it) }
            assertTrue("sign keys stand apart from the body: $turn", turn >= 60f)
        }
        assertEquals(CalcPalette.of(CalcPalette.PINK).body, CalcPalette.of(null).body)
    }
}
