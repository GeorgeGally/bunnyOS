package com.bunnyos

import com.bunnyos.steps.SensorSteps
import java.time.LocalDate
import org.junit.Test
import org.junit.Assert.assertEquals

class SensorStepsTest {
    private val monday = LocalDate.of(2026, 12, 14)

    @Test fun countsFromFirstReadingOfTheDay() {
        val s = SensorSteps.first(1000f, monday).read(1250f, monday).read(1300f, monday)
        assertEquals(300L, s.total)
    }

    @Test fun rebootRestartsSensorAtZero() {
        val s = SensorSteps.first(5000f, monday).read(5100f, monday).read(40f, monday)
        assertEquals(140L, s.total)
    }

    @Test fun newDayStartsFromFirstReadingAfterMidnight() {
        val s = SensorSteps.first(1000f, monday).read(1500f, monday).read(1600f, monday.plusDays(1)).read(1650f, monday.plusDays(1))
        assertEquals(50L, s.total)
        assertEquals(monday.plusDays(1), s.day)
    }
}

class AccentTextTest {
    @Test fun everySwatchGetsTheReadableText() {
        val white = 0xFFFFFFFF.toInt()
        val ink = 0xFF1E1B19.toInt()
        assertEquals(white, com.bunnyos.Accent.onColor(0xFF2E7DE6.toInt()))
        assertEquals(white, com.bunnyos.Accent.onColor(0xFF8E5BE8.toInt()))
        assertEquals(white, com.bunnyos.Accent.onColor(com.bunnyos.Accent.DEFAULT))
        assertEquals(ink, com.bunnyos.Accent.onColor(0xFFF2A81D.toInt()))
        assertEquals(white, com.bunnyos.Accent.onColor(0xFF000000.toInt()))
        assertEquals(ink, com.bunnyos.Accent.onColor(0xFFFFFFFF.toInt()))
    }

    @Test fun everyChoiceHasReadableText() {
        for (c in com.bunnyos.Accent.choices) {
            val text = com.bunnyos.Accent.onColor(c)
            fun lum(x: Int): Double { fun l(v: Int): Double { val t = v / 255.0; return if (t <= 0.03928) t / 12.92 else Math.pow((t + 0.055) / 1.055, 2.4) }
                return 0.2126 * l((x shr 16) and 255) + 0.7152 * l((x shr 8) and 255) + 0.0722 * l(x and 255) }
            val a = lum(c); val b = lum(text)
            val ratio = (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
            org.junit.Assert.assertTrue("colour %08x ratio %.2f".format(c, ratio), ratio >= 3.0)
        }
    }
}
