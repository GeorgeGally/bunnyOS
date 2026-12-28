package com.bunnyos.talk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TalkNoticeTest {
    private val now = 1_000_000L
    private val mumNote = "11111111-1111-1111-1111-111111111111"
    private val dadNote = "22222222-2222-2222-2222-222222222222"
    private val oldNote = "33333333-3333-3333-3333-333333333333"
    private val ownNote = "44444444-4444-4444-4444-444444444444"

    /** One row of GET /messages as the BunnyTalk server writes it (companion/bunnytalk/server.mjs). */
    private fun row(id: String, sender: String, created: Long, expires: Long = now + 3_600_000, listened: Long? = null) =
        """{"id":"$id","clientId":"c-$id","sender":"$sender","recipients":["child"],"created":$created,"expires":$expires,"durationMs":1000,
           "receipts":[{"recipient":"child","received":${created + 1},"listened":${listened ?: "null"}}]}"""
    private fun inbox(vararg rows: String) = """{"messages":[${rows.joinToString(",")}]}"""

    @Test fun eachNoteFromMumOrDadIsPutUpFrontOnceEvenWhenItComesAfterBeingOffline() {
        // A push names Mum's note before the watch could fetch it: up it goes at once, without a name.
        val unread = mutableSetOf(mumNote)
        var noticed = emptySet<String>()
        val first = TalkNoticeLogic.due(null, unread, noticed, now, pushed = mumNote)!!
        assertEquals(listOf(mumNote), first.ids)
        assertEquals("A message for you!", first.line)
        noticed = TalkNoticeLogic.keep(noticed, null, first.ids)

        // Later the fetch lists it, with a note Dad sent while the watch was offline, one already heard, one expired, and the
        // child's own: only Dad's is new; Mum's was announced already.
        val snapshot = inbox(
            row(dadNote, "parent-a", created = now - 50_000),
            row(mumNote, "parent-b", created = now - 60_000),
            row(oldNote, "parent-b", created = now - 90_000, listened = now - 80_000),
            row("55555555-5555-5555-5555-555555555555", "parent-a", created = now - 9_000_000, expires = now - 1),
            row(ownNote, "child", created = now - 10_000),
        )
        unread += dadNote
        val second = TalkNoticeLogic.due(snapshot, unread, noticed, now)!!
        assertEquals(listOf(dadNote), second.ids)
        assertEquals("Daddy sent you a message!", second.line)
        noticed = TalkNoticeLogic.keep(noticed, snapshot, second.ids)

        // Fetching again (or after a restart, with the saved list) announces nothing more.
        assertNull(TalkNoticeLogic.due(snapshot, unread, noticed, now))
        assertNull(TalkNoticeLogic.due(snapshot, unread, noticed, now, pushed = dadNote))
    }

    @Test fun twoNewNotesFromBothParentsSayBothNames() {
        val snapshot = inbox(row(dadNote, "parent-a", created = now - 5_000), row(mumNote, "parent-b", created = now - 6_000))
        val due = TalkNoticeLogic.due(snapshot, setOf(mumNote, dadNote), emptySet(), now)!!
        assertEquals(listOf(mumNote, dadNote), due.ids)
        assertEquals("Mommy and Daddy sent you 2 messages!", due.line)
        assertEquals("Mommy & Daddy" to "sent you 2 messages!", due.lines())
    }

    @Test fun aNoteTheChildHasAlreadyPlayedOnTheWatchIsNotAnnounced() {
        // the server has not caught up with the listen yet, but the watch knows: it is not unread there
        val snapshot = inbox(row(mumNote, "parent-b", created = now - 5_000))
        assertNull(TalkNoticeLogic.due(snapshot, emptySet(), emptySet(), now))
    }
}
