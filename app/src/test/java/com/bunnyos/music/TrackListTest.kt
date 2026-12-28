package com.bunnyos.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TrackListTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun onlyAudioFilesCount() {
        listOf("a.mp3", "b.M4A", "c.ogg", "d.flac", "e.wav").forEach { assertTrue(it, TrackList.isAudio(it)) }
        listOf("notes.txt", "cover.jpg", "song", ".hidden.mp3", "mp3").forEach { assertFalse(it, TrackList.isAudio(it)) }
    }

    @Test
    fun filesComeBackInNameOrderIgnoringCase() {
        listOf("b.mp3", "A.mp3", "c.txt", "C.flac").forEach { tmp.newFile(it) }
        tmp.newFolder("d.mp3")
        assertEquals(listOf("A.mp3", "b.mp3", "C.flac"), TrackList.audioFiles(tmp.root.listFiles()).map { it.name })
        assertEquals(emptyList<String>(), TrackList.audioFiles(null).map { it.name })
    }

    @Test
    fun fileNamesGiveTitleAndArtistWhenThereAreNoTags() {
        assertEquals("Moon Bakery" to "Sleepy Orchestra", TrackList.namesFromFile("Sleepy Orchestra - Moon Bakery.mp3"))
        assertEquals("pebble parade" to "", TrackList.namesFromFile("pebble_parade.ogg"))
        assertEquals("- odd" to "", TrackList.namesFromFile("- odd.mp3"))
    }

    @Test
    fun nextAndPreviousWrapRound() {
        assertEquals(1, TrackList.nextIndex(0, 3))
        assertEquals(0, TrackList.nextIndex(2, 3))
        assertEquals(2, TrackList.previousIndex(0, 3))
        assertEquals(-1, TrackList.nextIndex(0, 0))
        assertEquals(0, TrackList.nextIndex(0, 1))
    }

    @Test
    fun previousRestartsOnlyOnceTheSongIsUnderway() {
        assertFalse(TrackList.previousRestarts(1_000L))
        assertFalse(TrackList.previousRestarts(TrackList.RESTART_AFTER_MS))
        assertTrue(TrackList.previousRestarts(TrackList.RESTART_AFTER_MS + 1))
    }

    @Test
    fun resumeGoesToTheSavedSongOrTheFirst() {
        val ids = listOf("a", "b", "c")
        assertEquals(1, TrackList.resumeIndex(ids, "b"))
        assertEquals(0, TrackList.resumeIndex(ids, "gone"))
        assertEquals(0, TrackList.resumeIndex(ids, null))
        assertEquals(-1, TrackList.resumeIndex(emptyList(), "b"))
    }

    @Test
    fun savedPositionIsKeptUnlessItIsAtTheStartOrTheEnd() {
        assertEquals(42_000L, TrackList.resumePosition(42_000L, 180_000L))
        assertEquals(0L, TrackList.resumePosition(0L, 180_000L))
        assertEquals(0L, TrackList.resumePosition(179_000L, 180_000L))
        assertEquals(5_000L, TrackList.resumePosition(5_000L, 0L))
    }

    @Test fun theArtistsOtherSongsComeAfterTheOneAskedFor() {
        val songs = listOf("a" to "Gloop", "b" to "The Dumplings", "c" to "", "d" to "Dumplings feat. Zed", "e" to "", "f" to "Various", "g" to "Various").map { (id, by) -> Track(id, "Song $id", by, 0L) }
        assertEquals(listOf("d", "b"), TrackList.artistFirst(songs, "d"))
        assertEquals(listOf("c"), TrackList.artistFirst(songs, "c"))
        assertEquals(listOf("f"), TrackList.artistFirst(songs, "f"))
        assertEquals(emptyList<String>(), TrackList.artistFirst(songs, "gone"))
        assertEquals(listOf("d", "b", "a", "c", "e", "f", "g"), TrackList.arranged(songs, listOf("d", "gone", "b")) { it.id }.map { it.id })
        assertEquals(songs, TrackList.arranged(songs, emptyList()) { it.id })
    }

    // a press of a button that shows Play must never pause: wanted but waiting for the Friend, or still loading, it plays
    @Test
    fun aPressPausesOnlyASongThatIsSounding() {
        assertTrue(TrackList.pressPauses(wantPlay = true, prepared = true, hushed = false))
        assertFalse(TrackList.pressPauses(wantPlay = true, prepared = true, hushed = true))
        assertFalse(TrackList.pressPauses(wantPlay = true, prepared = false, hushed = false))
        assertFalse(TrackList.pressPauses(wantPlay = false, prepared = true, hushed = false))
        assertFalse(TrackList.pressPauses(wantPlay = false, prepared = false, hushed = false))
    }
}
