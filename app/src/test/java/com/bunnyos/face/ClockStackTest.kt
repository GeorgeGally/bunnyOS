package com.bunnyos.face

import com.bunnyos.alarms.AlarmNav
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class ClockStackTest {
    @After fun back() { AlarmNav.onList = true; AlarmNav.scrollStep = null; ClockWorld.scene.snapMode(ClockScene.ANALOG) }

    private fun step(dir: Int): Int { ClockWorld.scroll(dir); return ClockWorld.scene.mode }

    @Test fun swipingUpGoesFromTheAlarmsToTheTimerAndOnToTheStopwatch() {
        ClockWorld.scene.snapMode(ClockScene.ALARMS)
        assertEquals(listOf(ClockScene.TIMER, ClockScene.STOPWATCH, ClockScene.ANALOG), listOf(step(1), step(1), step(1)))
        ClockWorld.scene.snapMode(ClockScene.STOPWATCH)
        assertEquals(listOf(ClockScene.TIMER, ClockScene.ALARMS, ClockScene.DIGITAL), listOf(step(-1), step(-1), step(-1)))
    }

    @Test fun anAlarmListKeepsTheCrownOnlyUntilItsEnd() {
        ClockWorld.scene.snapMode(ClockScene.ALARMS)
        var left = 1
        AlarmNav.scrollStep = { left-- > 0 }
        assertEquals(ClockScene.ALARMS, step(1))
        assertEquals(ClockScene.TIMER, step(1))
    }
}
