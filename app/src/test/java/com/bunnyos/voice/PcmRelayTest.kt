package com.bunnyos.voice

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

/**
 * The captain's words were lost in the first second of a hold: nothing recorded until the speech service had woken up,
 * about a second later. Now the watch records from the start of the hold and the relay holds it until the service reads.
 */
class PcmRelayTest {
    private class Sink : ByteArrayOutputStream() { var shut = false; override fun close() { shut = true } }

    @Test fun whatIsHeardBeforeTheServiceReadsArrivesWholeAndInOrder() {
        val out = Sink()
        val relay = PcmRelay(out, maxBytes = 1_000)
        // the child speaks while nothing is reading yet
        val heard = (0 until 10).map { i -> ByteArray(20) { (i * 20 + it).toByte() } }
        heard.forEach { assertTrue(relay.offer(it)) }
        relay.finish()
        // the service starts reading only now
        relay.pump()
        assertArrayEquals(heard.reduce { a, b -> a + b }, out.toByteArray())
        assertTrue("the end of the sound ends the stream", out.shut)
    }

    @Test fun aHoldNeverSendsMoreThanItsLimit() {
        val out = Sink()
        val relay = PcmRelay(out, maxBytes = 50)
        assertTrue(relay.offer(ByteArray(30)))
        assertFalse("full: the microphone stops", relay.offer(ByteArray(30)))
        assertFalse(relay.offer(ByteArray(30)))
        relay.finish(); relay.pump()
        assertEquals(50, out.size())
    }

    @Test fun aCancelSendsNothingMore() {
        val out = Sink()
        val relay = PcmRelay(out, maxBytes = 1_000)
        relay.offer(ByteArray(40))
        relay.abandon()
        assertFalse(relay.offer(ByteArray(40)))
        relay.pump()
        assertEquals(0, out.size())
        assertTrue(out.shut)
    }
}
