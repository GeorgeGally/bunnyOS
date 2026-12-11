package com.bunnyos.face

import org.junit.Assert.assertEquals
import org.junit.Test

class TimeWordsTest {
    @Test fun numbers() {
        assertEquals("zero", TimeWords.number(0))
        assertEquals("fifteen", TimeWords.number(15))
        assertEquals("twenty", TimeWords.number(20))
        assertEquals("thirty-five", TimeWords.number(35))
        assertEquals("fifty-nine", TimeWords.number(59))
    }

    @Test fun twelveHourTime() {
        assertEquals("twelve twenty-five", TimeWords.time(12, 25))
        assertEquals("twelve twenty-five", TimeWords.time(0, 25))
        assertEquals("three o'clock", TimeWords.time(15, 0))
        assertEquals("nine oh five", TimeWords.time(21, 5))
        assertEquals("eleven fifty-nine", TimeWords.time(23, 59))
        assertEquals("one ten", TimeWords.time(13, 10))
    }

    @Test fun announcement() {
        assertEquals(
            "When you hear the signal, it will be twelve twenty-five, and thirty-five seconds.",
            TimeWords.announcement(12, 25, 35),
        )
        assertEquals("When you hear the signal, it will be four o'clock, precisely.", TimeWords.announcement(16, 0, 0))
        assertEquals("When you hear the signal, it will be seven oh five, and five seconds.", TimeWords.announcement(7, 5, 5))
    }

    @Test fun digits() {
        assertEquals("12:25:35", TimeWords.digits(0, 25, 35))
        assertEquals("4:00:05", TimeWords.digits(16, 0, 5))
    }

    @Test fun signalRoundsUpToFiveSeconds() {
        assertEquals(10_000L, TimeWords.signalAt(1_000L, 6_000L))
        assertEquals(10_000L, TimeWords.signalAt(4_000L, 6_000L))
        assertEquals(15_000L, TimeWords.signalAt(4_001L, 6_000L))
        assertEquals(5_000L, TimeWords.signalAt(0L, 5_000L))
    }
}
