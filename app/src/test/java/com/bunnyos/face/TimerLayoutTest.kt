package com.bunnyos.face

import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimerLayoutTest {
    private val ringInside = ClockDial.RING_R - 0.026f
    private val chips = Chrono.presets.indices.map { ClockScene.chipX(it) to ClockScene.chipY(it) }

    @Test fun presetsAreBigSeparateTargetsInsideTheRing() {
        // 44 dp across on the smallest dial, 192 dp
        assertTrue(ClockScene.CHIP_HIT * 2 * 96 >= 44f)
        chips.forEach { (x, y) -> assertTrue(hypot(x, y) + ClockScene.CHIP_R <= ringInside) }
        chips.zipWithNext { a, b -> assertTrue(hypot(a.first - b.first, a.second - b.second) >= ClockScene.CHIP_HIT * 2) }
    }

    @Test fun theTimeIsBiggerAndStaysInsideTheRingAndOffThePresets() {
        for (lift in listOf(0f, 1f)) for (text in listOf("1:00", "3:00", "10:00", "99:00")) {
            val s = ClockScene.timeScale(text, lift)
            assertTrue("$text $s", s >= 0.8f * 1.2f)
            // the outer zeros are round: check the circle their corners follow, with the stroke
            val k = ClockDial.DIGIT_H / 10f * s
            val round = 3f * k
            val ink = round + 0.05f * s
            val x = ClockScene.timeWidth(text, s) / 2f - round
            val y = ClockScene.timeY(lift)
            val corner = 5f * k - round
            assertTrue("$text ring", hypot(x, y - corner) + ink <= ringInside)
            if (lift == 1f) chips.forEach { (cx, cy) ->
                assertTrue("$text preset", hypot(kotlin.math.abs(cx) - x, cy - y - corner) >= ink + ClockScene.CHIP_R)
            }
        }
        // the same width for every second: no shifting as it ticks
        assertEquals(ClockScene.timeWidth("1:11", 1f), ClockScene.timeWidth("8:58", 1f), 0f)
    }
}
