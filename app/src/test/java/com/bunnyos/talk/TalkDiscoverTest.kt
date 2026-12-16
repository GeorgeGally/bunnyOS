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

    @Test fun oneTapIsTheWholePlayer() {
        assertEquals(TalkTap.Action.START_UNREAD, TalkTap.onTap(playing = false, paused = false, hasUnread = true))
        assertEquals(TalkTap.Action.PAUSE, TalkTap.onTap(playing = true, paused = false, hasUnread = true))
        assertEquals(TalkTap.Action.RESUME, TalkTap.onTap(playing = true, paused = true, hasUnread = false))
        assertEquals(TalkTap.Action.NOTHING, TalkTap.onTap(playing = false, paused = false, hasUnread = false))
    }

    @Test fun unreadQueueIsOldestFirstAndFamilyOnly() {
        val notes = listOf(note("c", 300), note("a", 100), note("h", 150, listened = true), note("me", 120, from = "child"), note("b", 200))
        assertEquals(listOf("a", "b", "c"), TalkQueue.unread(notes).map { it.id })
    }

    @Test fun inboxTapPlaysFromThatNoteThroughTheNewerOnes() {
        val notes = listOf(note("n3", 300), note("n2", 200, listened = true), note("n1", 100, listened = true), note("me", 250, from = "child"))
        assertEquals(listOf("n1", "n2", "n3"), TalkQueue.from(notes, "n1").map { it.id })
        assertEquals(listOf("n3"), TalkQueue.from(notes, "n3").map { it.id })
        assertEquals(listOf("me", "n3"), TalkQueue.from(notes, "me").map { it.id })
        assertTrue(TalkQueue.from(notes, "missing").isEmpty())
    }

    @Test fun skippingMovesOneAtATimeAndStopsPastTheEnd() {
        assertEquals(1, TalkQueue.step(3, 0, 1))
        assertEquals(2, TalkQueue.step(3, 1, 1))
        assertNull(TalkQueue.step(3, 2, 1))
        assertEquals(0, TalkQueue.step(3, 0, -1))
        assertEquals(1, TalkQueue.step(3, 2, -1))
    }

    @Test fun swipeLeftIsNextRightIsPrevious() {
        assertEquals(1, TalkQueue.skip(-50f, 5f, 40f))
        assertEquals(-1, TalkQueue.skip(50f, -5f, 40f))
        assertEquals(0, TalkQueue.skip(-30f, 0f, 40f))
        assertEquals(0, TalkQueue.skip(-50f, 60f, 40f))
    }

    @Test fun heardAtTheEndOrPastSeventyPercent() {
        assertTrue(TalkQueue.heard(0, 0, true))
        assertTrue(TalkQueue.heard(7100, 10000, false))
        assertFalse(TalkQueue.heard(7000, 10000, false))
        assertFalse(TalkQueue.heard(100, 0, false))
    }

    @Test fun audioCacheKeepsTheNewestTwentyAndAnythingUnheard() {
        val notes = (1..25).map { note("n$it", it.toLong(), listened = true) } + note("old-unread", 0)
        val keep = TalkQueue.audioToKeep(notes)
        assertTrue("n25" in keep && "n6" in keep && "old-unread" in keep)
        assertFalse("n5" in keep)
        assertEquals(21, keep.size)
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

class TalkWordsTest {
    private val now = 1_000_000_000L
    private fun ago(minutes: Long) = agoWords(now, now - minutes * 60_000L)

    @Test fun smallTimesSayJustNowAndMinutes() {
        assertEquals("just now", ago(0))
        assertEquals("1 minute ago", ago(1))
        assertEquals("24 minutes ago", ago(24))
    }

    @Test fun hoursAndDaysAreSingularOrPluralRight() {
        assertEquals("1 hour ago", ago(60))
        assertEquals("1 hour ago", ago(119))
        assertEquals("5 hours ago", ago(5 * 60))
        assertEquals("yesterday", ago(25 * 60))
        assertEquals("2 days ago", ago(50 * 60))
        assertEquals("", agoWords(now, 0))
    }

    @Test fun noAbbreviationsEver() {
        for (m in listOf(0L, 1L, 59L, 60L, 600L, 1500L, 3000L, 9000L)) assertTrue(!Regex("\\d[mhd]\\b").containsMatchIn(ago(m)))
    }

    @Test fun lengthRoundsToWholeSeconds() {
        assertEquals(1, noteSeconds(200))
        assertEquals(4, noteSeconds(3600))
        assertEquals(12, noteSeconds(12_000))
    }
}

class CodeLayoutTest {
    @Test fun codeRowsAlmostTouch() {
        assertEquals(.15f, CodeLayout.GAP, 0f)
        assertEquals(115f, CodeLayout.pitch(100f), .001f)
        assertTrue(CodeLayout.pitch(80f) - 80f < 80f * .2f)
    }
}
