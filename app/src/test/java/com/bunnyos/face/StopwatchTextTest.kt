package com.bunnyos.face

import org.junit.Assert.assertEquals
import org.junit.Test

class StopwatchTextTest {
    private fun text(ms: Long) = Chrono.minSec(ms) + "." + Chrono.millis(ms)

    @Test fun aStopwatchTimeReadsMinutesSecondsAndMilliseconds() {
        assertEquals("00:00.000", text(0))
        assertEquals("00:09.007", text(9_007))
        assertEquals("01:00.000", text(60_000))
        assertEquals("59:59.999", text(3_599_999))
        assertEquals("100:00.050", text(6_000_050))
    }
}
