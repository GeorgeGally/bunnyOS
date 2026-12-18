package com.bunnyos.talk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The child's own sent notes: listed newest first and kept on the watch even when the parents talk a lot. */
class OwnNotesTest {
    private fun note(id: String, sender: String, created: Long) =
        TalkNote(id, sender, "", 3000, "", received = true, listened = true, created = created)

    @Test fun ownNotesAreNewestFirstAndTheirAudioIsKept() {
        val sent = (1..25).map { note("own$it", "child", it.toLong()) }
        val family = (1..30).map { note("family$it", if (it % 2 == 0) "parent-a" else "parent-b", 1000L + it) }
        val notes = (sent + family).shuffled(java.util.Random(7))

        assertEquals((25 downTo 1).map { "own$it" }, TalkQueue.own(notes).map { it.id })

        val keep = TalkQueue.audioToKeep(notes)
        assertTrue((6..25).all { "own$it" in keep })
        assertFalse("own5" in keep)
        assertTrue((11..30).all { "family$it" in keep })
    }
}
