package com.bunnyos.talk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TalkDiscoverTest {
    private fun note(id: String, created: Long, from: String = "parent-a", listened: Boolean = false) =
        TalkNote(id, from, "You", 3000, "", true, listened, created)

    @Test fun peekShowsOnlyOnTheHomeScreenWithMessages() {
        assertFalse(InboxPeek.visible(TalkUi()))
        assertTrue(InboxPeek.visible(TalkUi(hasNotes = true)))
        assertTrue(InboxPeek.visible(TalkUi(hasNotes = true, unreadCount = 2)))
        assertFalse(InboxPeek.visible(TalkUi(mode = TalkMode.INBOX, hasNotes = true)))
        assertFalse(InboxPeek.visible(TalkUi(mode = TalkMode.PAIR, hasNotes = true)))
    }

    @Test fun peekStepsAsideForRecordingUndoFailedAndAmbient() {
        assertFalse(InboxPeek.visible(TalkUi(hasNotes = true, recording = true)))
        assertFalse(InboxPeek.visible(TalkUi(hasNotes = true, sentAgo = 1f)))
        assertFalse(InboxPeek.visible(TalkUi(hasNotes = true, failed = 1)))
        assertFalse(InboxPeek.visible(TalkUi(hasNotes = true, ambient = true)))
    }

    @Test fun hopStartsAndEndsAtRestAndStaysInRange() {
        assertEquals(0f, InboxPeek.lift(0f), 0f)
        assertEquals(0f, InboxPeek.lift(1f), 0f)
        assertEquals(0f, InboxPeek.lift(-.2f), 0f)
        for (i in 1 until 100) assertTrue(InboxPeek.lift(i / 100f) in 0f..1f)
        assertTrue(InboxPeek.lift(.2f) > .3f)
    }

    @Test fun tapPlaysTheOldestUnreadAndNeverRecords() {
        assertEquals(TalkTap.Action.PLAY_OLDEST_UNREAD, TalkTap.onTap(playing = false, hasUnread = true))
        assertEquals(TalkTap.Action.STOP, TalkTap.onTap(playing = true, hasUnread = true))
        assertEquals(TalkTap.Action.STOP, TalkTap.onTap(playing = true, hasUnread = false))
        assertEquals(TalkTap.Action.NOTHING, TalkTap.onTap(playing = false, hasUnread = false))
    }

    @Test fun holdTimeLeavesRoomForATapAndStaysShortForTalking() {
        assertTrue(TalkTap.HOLD_MS in 150L..350L)
    }

    @Test fun oldestUnreadSkipsHeardAndOwnNotes() {
        val notes = listOf(
            note("new", 300), note("mid", 200), note("old", 100),
            note("heard", 50, listened = true), note("mine", 10, from = "child"),
        )
        assertEquals("old", oldestUnread(notes)?.id)
        assertEquals("mid", oldestUnread(notes.filterNot { it.id == "old" })?.id)
        assertNull(oldestUnread(notes.filter { it.id == "heard" || it.id == "mine" }))
        assertNull(oldestUnread(emptyList()))
    }

    @Test fun refreshWhileVisibleIsSlowEnoughForTheBattery() {
        assertTrue(TalkSync.POLL_MS >= 30_000L)
    }
}
