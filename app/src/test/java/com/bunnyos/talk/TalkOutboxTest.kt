package com.bunnyos.talk

import org.junit.Assert.assertEquals
import org.junit.Test

class TalkOutboxTest {
    /** The watch's outbox on disk: what is in it outlives any one sender. */
    private class Disk(vararg notes: Waiting) : TalkOutbox.Box {
        val kept = notes.toMutableList()
        val refusedIds = mutableListOf<String>()
        override fun waiting() = kept.filterNot { it.id in refusedIds }
        override fun gone(id: String) { kept.removeAll { it.id == id } }
        override fun refused(id: String) { refusedIds += id }
    }

    @Test fun offlineNotesWaitThenGoOnceEachInOrder() {
        // recorded offline, listed out of order on disk
        val disk = Disk(Waiting("c", 30), Waiting("a", 10), Waiting("b", 20), Waiting("d", 40))
        val server = mutableListOf<String>()
        var online = false
        var lostAfterUpload = "b"
        fun send(id: String): TalkOutbox.Sent {
            if (!online) return TalkOutbox.Sent.LATER
            if (id == "c") return TalkOutbox.Sent.REFUSED
            // the server keeps one note per id, however often it is sent
            if (id !in server) server += id
            // the connection drops after the upload, before the watch hears back
            if (id == lostAfterUpload) { lostAfterUpload = ""; online = false; return TalkOutbox.Sent.LATER }
            return TalkOutbox.Sent.GONE
        }

        assertEquals(TalkOutbox.Drain.LATER, TalkOutbox.drain(disk, ::send))
        assertEquals(listOf("a", "b", "c", "d"), disk.waiting().sortedBy { it.created }.map { it.id })

        online = true
        assertEquals(TalkOutbox.Drain.LATER, TalkOutbox.drain(disk, ::send))
        assertEquals(listOf("b", "c", "d"), disk.waiting().sortedBy { it.created }.map { it.id })

        // the app restarts: a new sender works from the same disk
        online = true
        assertEquals(TalkOutbox.Drain.DONE, TalkOutbox.drain(disk, ::send))
        assertEquals(listOf("a", "b", "d"), server)
        assertEquals(listOf("c"), disk.kept.map { it.id })
        assertEquals(listOf("c"), disk.refusedIds)
    }
}
