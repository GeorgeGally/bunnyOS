package com.bunnyos.talk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The message icon glows for exactly as long as a family note is unplayed. */
class MessageGlowTest {
    private fun note(id: String, sender: String, listened: Boolean) =
        TalkNote(id, sender, "", 3000, "", received = true, listened = listened, created = 1L)

    /** The page's state for [notes], counted the way TalkPage counts them. */
    private fun ui(vararg notes: TalkNote) =
        TalkUi(hasNotes = notes.isNotEmpty(), unreadCount = TalkQueue.unread(notes.toList()).size)

    @Test fun glowsUntilTheLastUnplayedNoteIsHeard() {
        val mum = note("a", "parent-b", false); val dad = note("b", "parent-a", false)
        assertTrue(MessageGlow.lit(ui(mum, dad)))
        assertTrue(MessageGlow.lit(ui(mum.copy(listened = true), dad)))
        assertFalse(MessageGlow.lit(ui(mum.copy(listened = true), dad.copy(listened = true))))
    }

    @Test fun ownNotesAndAnEmptyBoxStayCalm() {
        assertFalse(MessageGlow.lit(ui()))
        assertFalse(MessageGlow.lit(ui(note("c", "child", false))))
    }

    /** The captain found a soft breath "hardly noticeable": the light blinks, holding dark and holding full in turn. */
    @Test fun blinksRatherThanBreathes() {
        val lit = ui(note("a", "parent-a", false))
        assertEquals(0f, MessageGlow.pulse(lit, MessageGlow.PERIOD * .1f, false), .001f)
        assertEquals(1f, MessageGlow.pulse(lit, MessageGlow.PERIOD * .4f, false), .001f)
        assertEquals(1f, MessageGlow.pulse(lit, MessageGlow.PERIOD * .6f, false), .001f)
        assertEquals(0f, MessageGlow.pulse(lit, MessageGlow.PERIOD * .9f, false), .001f)
    }

    @Test fun pulsesOnlyWhileLit() {
        val lit = ui(note("a", "parent-a", false)); val calm = ui(note("a", "parent-a", true))
        assertEquals(0f, MessageGlow.pulse(lit, 0f, false), .001f)
        assertEquals(1f, MessageGlow.pulse(lit, MessageGlow.PERIOD / 2, false), .001f)
        assertEquals(0f, MessageGlow.pulse(lit, MessageGlow.PERIOD / 2, true), .001f)
        assertEquals(0f, MessageGlow.pulse(calm, MessageGlow.PERIOD / 2, false), .001f)
    }
}
