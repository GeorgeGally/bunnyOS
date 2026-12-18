package com.bunnyos.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceRecheckTest {
    @Test fun pressWhileOffAndPairedAsksFirst() {
        assertEquals(true, VoiceRecheck.checkOnPress(enabled = false, paired = true))
    }

    @Test fun pressWhileOnOrUnpairedDoesNotAsk() {
        assertEquals(false, VoiceRecheck.checkOnPress(enabled = true, paired = true))
        assertEquals(false, VoiceRecheck.checkOnPress(enabled = false, paired = false))
    }

    @Test fun backgroundChecksAreSpaced() {
        assertEquals(true, VoiceRecheck.due(1_000, 0, VoiceRecheck.PERIOD_MS))
        assertEquals(false, VoiceRecheck.due(100_000, 1_000, VoiceRecheck.PERIOD_MS))
        assertEquals(true, VoiceRecheck.due(301_000, 1_000, VoiceRecheck.PERIOD_MS))
        assertEquals(false, VoiceRecheck.due(10_000, 1_000, VoiceRecheck.RESUME_GAP_MS))
        assertEquals(true, VoiceRecheck.due(21_000, 1_000, VoiceRecheck.RESUME_GAP_MS))
    }
}
