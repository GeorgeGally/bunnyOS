package com.bunnyos.talk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TalkUnreadTest {
    private val a = "11111111-1111-1111-1111-111111111111"
    private val b = "22222222-2222-2222-2222-222222222222"
    private val mine = "33333333-3333-3333-3333-333333333333"
    private fun row(id: String, sender: String, listened: Boolean, expires: Long = 9_000L) =
        """{"id":"$id","sender":"$sender","expires":$expires,"receipts":[{"recipient":"child","received":1,"listened":${if (listened) "2" else "null"}}]}"""
    private fun snap(vararg rows: String) = """{"messages":[${rows.joinToString(",")}]}"""

    @Test fun unreadIgnoresHeardOwnAndExpired() {
        val raw = snap(row(a, "parent-a", false), row(b, "parent-b", true), row(mine, "child", false), row("44444444-4444-4444-4444-444444444444", "parent-a", false, 10L))
        assertEquals(listOf(a), UnreadTracker.unreadIn(raw, 100L))
    }

    @Test fun garbageMeansNothingUnread() {
        assertEquals(emptyList<String>(), UnreadTracker.unreadIn(null, 0L))
        assertEquals(emptyList<String>(), UnreadTracker.unreadIn("nope", 0L))
    }

    @Test fun pushShowsSignBeforeSnapshotAndSnapshotTakesOver() {
        val t = UnreadTracker()
        t.arrived(a)
        assertEquals(listOf(a), t.ids.value)
        t.snapshot(snap(row(a, "parent-a", false)), 100L)
        assertEquals(listOf(a), t.ids.value)
        t.snapshot(snap(row(a, "parent-a", true)), 100L)
        assertTrue(t.ids.value.isEmpty())
    }

    @Test fun listeningClearsTheSignEvenIfSnapshotIsStale() {
        val t = UnreadTracker()
        val stale = snap(row(a, "parent-a", false))
        t.snapshot(stale, 100L)
        t.listened(a)
        assertTrue(t.ids.value.isEmpty())
        t.snapshot(stale, 100L)
        assertTrue(t.ids.value.isEmpty())
        t.arrived(a)
        assertTrue(t.ids.value.isEmpty())
    }

    @Test fun twoUnreadStayUntilBothHeard() {
        val t = UnreadTracker()
        t.snapshot(snap(row(a, "parent-a", false), row(b, "parent-b", false)), 100L)
        assertEquals(listOf(a, b), t.ids.value)
        t.listened(a)
        assertEquals(listOf(b), t.ids.value)
        t.listened(b)
        assertTrue(t.ids.value.isEmpty())
    }

    @Test fun heardSurvivesRestartViaSavedIds() {
        val t = UnreadTracker()
        t.listened(a)
        val again = UnreadTracker()
        again.loadHeard(t.heardIds())
        again.snapshot(snap(row(a, "parent-a", false)), 100L)
        assertTrue(again.ids.value.isEmpty())
    }

    /** The captain deleted parent notes in the app, and they stayed on the watch: a pushed note a later list leaves out is gone. */
    @Test fun aPushedNoteDeletedBeforeAnyListGoesWithTheNextList() {
        val t = UnreadTracker()
        t.arrived(a, at = 1_000L)
        assertEquals(listOf(a), t.ids.value)
        t.snapshot(snap(), 100L, askedAt = 2_000L)
        assertTrue(t.ids.value.isEmpty())
    }

    /** A list asked for before the push came cannot know the note yet, so the light stays until a list that can. */
    @Test fun aListOlderThanThePushKeepsIt() {
        val t = UnreadTracker()
        t.arrived(a, at = 3_000L)
        t.snapshot(snap(), 100L, askedAt = 2_000L)
        assertEquals(listOf(a), t.ids.value)
        t.snapshot(snap(), 100L)
        assertEquals(listOf(a), t.ids.value)
    }

    /** A failed or cut-off answer is not a list: nothing is dropped on it. */
    @Test fun onlyAWholeListCounts() {
        assertEquals(null, UnreadTracker.complete("<html>502</html>"))
        assertEquals(null, UnreadTracker.complete("""{"messages":[{"id":"$a","""))
        assertEquals(null, UnreadTracker.complete(null))
        assertEquals(listOf(a), UnreadTracker.complete(snap(row(a, "parent-a", false))))
        assertEquals(emptyList<String>(), UnreadTracker.complete(snap()))
    }

    @Test fun deletedMessageDropsOut() {
        val t = UnreadTracker()
        t.snapshot(snap(row(a, "parent-a", false)), 100L)
        t.snapshot(snap(), 100L)
        assertTrue(t.ids.value.isEmpty())
    }

    @Test fun alertIsQuietAtNightAndSilentInDoNotDisturb() {
        assertEquals(AlertLevel.CHIME, TalkAlertPolicy.level(14, 1))
        assertEquals(AlertLevel.CHIME, TalkAlertPolicy.level(7, 1))
        assertEquals(AlertLevel.QUIET, TalkAlertPolicy.level(20, 1))
        assertEquals(AlertLevel.QUIET, TalkAlertPolicy.level(3, 1))
        assertEquals(AlertLevel.SILENT, TalkAlertPolicy.level(14, 3))
        assertEquals(AlertLevel.SILENT, TalkAlertPolicy.level(14, 4))
        assertFalse(TalkAlertPolicy.isNight(12))
    }
}
