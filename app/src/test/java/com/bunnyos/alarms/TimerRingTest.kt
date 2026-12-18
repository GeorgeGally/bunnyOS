package com.bunnyos.alarms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimerRingTest {
    @Test fun itRingsTwoMinutesRestsOneAndRemindsOnce() {
        val seen = generateSequence(TimerRing.begin(false)) { it.next(false) }.takeWhile { it != TimerRing.OFF }.toList()
        assertEquals(listOf(TimerRing.RINGING, TimerRing.WAITING, TimerRing.REMINDER), seen)
        assertEquals(listOf(120_000L, 60_000L, 120_000L), seen.map { it.lastsMs })
        assertEquals(listOf(true, false, true), seen.map { it.audible })
    }

    @Test fun onceOffItStaysOff() {
        assertEquals(TimerRing.OFF, TimerRing.OFF.next(false))
        assertEquals(TimerRing.OFF, TimerRing.OFF.interrupted())
    }

    @Test fun itWaitsForARingingAlarm() {
        assertEquals(TimerRing.WAITING, TimerRing.begin(true))
        assertEquals(TimerRing.WAITING, TimerRing.RINGING.interrupted())
        assertEquals(TimerRing.WAITING, TimerRing.WAITING.next(true))
        assertEquals(TimerRing.REMINDER, TimerRing.WAITING.next(false))
    }

    @Test fun theSoundGrowsToTheAlarmsLoudness() {
        val steps = listOf(0L, 5_000L, 10_000L, 15_000L).map(TimerRing::volume)
        assertTrue(steps.zipWithNext().all { (a, b) -> a < b })
        assertEquals(.7f, steps.last(), .001f)
        assertEquals(.7f, TimerRing.volume(120_000L), .001f)
    }
}
