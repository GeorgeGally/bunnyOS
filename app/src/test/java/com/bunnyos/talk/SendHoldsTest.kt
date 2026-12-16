package com.bunnyos.talk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SendHoldsTest {
    private val queued = mutableListOf<Runnable>()
    private val sent = mutableListOf<String>()
    private val holds = SendHolds({ r, _ -> queued.add(r) }, { queued.remove(it) })

    @Test fun heldNoteSendsOnceWhenTheUndoWindowEnds() {
        holds.hold("a", 5000) { sent.add(it) }
        assertTrue(holds.isHeld("a"))
        queued.toList().forEach { it.run() }
        assertEquals(listOf("a"), sent)
        assertFalse(holds.isHeld("a"))
    }
    @Test fun undoStopsTheSend() {
        holds.hold("a", 5000) { sent.add(it) }
        assertTrue(holds.undo("a"))
        queued.toList().forEach { it.run() }
        assertTrue(sent.isEmpty())
        assertFalse(holds.undo("a"))
    }
    @Test fun undoAfterTheSendDoesNothing() {
        holds.hold("a", 5000) { sent.add(it) }
        queued.toList().forEach { it.run() }
        assertFalse(holds.undo("a"))
        assertEquals(listOf("a"), sent)
    }
    @Test fun flushSendsEveryHeldNoteNow() {
        holds.hold("a", 5000) { sent.add(it) }
        holds.hold("b", 5000) { sent.add(it) }
        holds.flush { sent.add(it) }
        assertEquals(listOf("a", "b"), sent)
        assertTrue(queued.isEmpty())
    }
}
