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

    @Test fun noNetworkIsNotOff() {
        assertEquals(true, VoiceRecheck.isUnreachable(java.net.UnknownHostException()))
        assertEquals(true, VoiceRecheck.isUnreachable(java.net.SocketTimeoutException()))
        assertEquals(true, VoiceRecheck.isUnreachable(java.net.ConnectException()))
        assertEquals(false, VoiceRecheck.isUnreachable(com.bunnyos.talk.TalkHttp(403)))
        assertEquals(VoiceSettings.NO_CONNECTION_LINE, VoiceRecheck.offLine(true))
        assertEquals(VoiceSettings.OFF_LINE, VoiceRecheck.offLine(false))
    }

    @Test fun aRejectedCredentialIsALostPairingNeverVoiceOff() {
        assertEquals(VoiceRecheck.Answer.PAIRING_LOST, VoiceRecheck.answer(401))
        assertEquals(VoiceRecheck.Answer.OFF, VoiceRecheck.answer(403))
        assertEquals(VoiceRecheck.Answer.OFF, VoiceRecheck.answer(404))
        assertEquals(VoiceRecheck.Answer.KEEP, VoiceRecheck.answer(500))
        assertEquals(VoiceRecheck.Answer.KEEP, VoiceRecheck.answer(429))
    }
}
