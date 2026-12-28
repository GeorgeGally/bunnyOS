package com.bunnyos.music

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

class SongLibraryTest {
    private lateinit var dir: File
    private val a = "11111111-1111-4111-8111-111111111111"
    private val b = "22222222-2222-4222-8222-222222222222"
    private val c = "33333333-3333-4333-8333-333333333333"
    private val MB = 1024L * 1024

    @Before fun setUp() { dir = Files.createTempDirectory("songs").toFile() }
    @After fun tearDown() { dir.deleteRecursively() }

    private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private fun song(id: String, size: Long, sha: String = "0".repeat(64)) = ParentSong(id, "T", "", size, sha, 1000)
    private fun file(name: String, bytes: Int = 10) = File(dir, name).apply { writeBytes(ByteArray(bytes)) }

    @Test fun namesOnlyParentSongs() {
        assertEquals(a, SongLibrary.idOf("bunny-$a.m4a"))
        assertNull(SongLibrary.idOf("Artist - Song.mp3"))
        assertNull(SongLibrary.idOf(".bunny-$a.part"))
        assertNull(SongLibrary.idOf("bunny-not-a-uuid-at-all-but-36-chars.m4a"))
        assertFalse(TrackList.isAudio(SongLibrary.partName(a)))
        assertFalse(TrackList.isAudio(SongLibrary.INDEX))
        assertTrue(TrackList.isAudio(SongLibrary.fileName(a)))
    }

    @Test fun parseDropsMalformedSongs() {
        val raw = """{"version":7,"songs":[
            {"id":"$a","title":"Moon","artist":"Band","size":100,"sha256":"${"a".repeat(64)}","durationMs":3000},
            {"id":"../../etc","title":"x","size":100,"sha256":"${"a".repeat(64)}"},
            {"id":"$b","title":"","size":0,"sha256":"${"a".repeat(64)}"},
            {"id":"$c","title":"","size":5,"sha256":"short"}]}"""
        val lib = SongLibrary.parse(raw)
        assertEquals(7, lib.version)
        assertEquals(listOf(a), lib.songs.map { it.id })
        assertEquals("Moon", lib.songs[0].title)
    }

    @Test fun planFetchesMissingAndRemovesDeletedButNeverHandPushedFiles() {
        val mine = file("Artist - Song.mp3")
        val kept = file(SongLibrary.fileName(a))
        val gone = file(SongLibrary.fileName(b))
        val goneTail = file(SongLibrary.partName(b))
        val lib = ParentLibrary(3, listOf(song(a, 10), song(c, 5 * MB)))
        val p = SongLibrary.plan(lib, dir.listFiles()!!.toList(), freeBytes = 10_000 * MB)
        assertEquals(listOf(c), p.fetch.map { it.id })
        assertEquals(setOf(gone, goneTail), p.remove.toSet())
        assertFalse(mine in p.remove); assertFalse(kept in p.remove)
        assertEquals(0, p.heldBack)
    }

    @Test fun aFullLibraryComesToTheWatchWhole() {
        // the server's limits: 120 songs, 1 GB; the list and the plan take every one of them
        val ids = (1..120).map { "%08x-1111-4111-8111-111111111111".format(it) }
        val size = 1024 * MB / 120
        val raw = ids.joinToString(",", "{\"version\":120,\"songs\":[", "]}") { "{\"id\":\"$it\",\"title\":\"T\",\"size\":$size,\"sha256\":\"${"a".repeat(64)}\"}" }
        val p = SongLibrary.plan(SongLibrary.parse(raw), emptyList(), freeBytes = 18L * 1024 * MB)
        assertEquals(ids, p.fetch.map { it.id })
        assertEquals(0, p.heldBack)
    }

    @Test fun storageFloorHoldsBackSongsInOrder() {
        val lib = ParentLibrary(1, listOf(song(a, 300 * MB), song(b, 300 * MB), song(c, 1 * MB)))
        // 1.5 GB free, 1 GB floor: the first fits, the second would cross the floor, so it and every later song wait
        val p = SongLibrary.plan(lib, emptyList(), freeBytes = 1500 * MB, floor = 1024 * MB)
        assertEquals(listOf(a), p.fetch.map { it.id })
        assertEquals(2, p.heldBack)
        // a song the parent removed is deleted first, and its space counts
        val old = file(SongLibrary.fileName("44444444-4444-4444-8444-444444444444"), 1)
        val p2 = SongLibrary.plan(lib, listOf(old), freeBytes = 1625 * MB - 1, floor = 1024 * MB)
        assertEquals(listOf(old), p2.remove)
        assertEquals(listOf(a, b, c), p2.fetch.map { it.id })
    }

    @Test fun partAlreadyFetchedCountsTowardTheBudget() {
        // with one byte already on the watch, the song needs one byte less: just enough to stay above the floor
        file(SongLibrary.partName(a), 1)
        val p = SongLibrary.plan(ParentLibrary(1, listOf(song(a, 100 * MB))), dir.listFiles()!!.toList(), freeBytes = 1124 * MB - 1, floor = 1024 * MB)
        assertEquals(listOf(a), p.fetch.map { it.id })
    }

    @Test fun resumeOnlyFromATruePrefix() {
        assertEquals(0L, SongLibrary.resumeFrom(0, 100))
        assertEquals(40L, SongLibrary.resumeFrom(40, 100))
        assertEquals(0L, SongLibrary.resumeFrom(100, 100))
        assertEquals(0L, SongLibrary.resumeFrom(150, 100))
    }

    @Test fun promoteRenamesOnlyAVerifiedSong() {
        val bytes = ByteArray(5000) { (it % 251).toByte() }
        val s = song(a, bytes.size.toLong(), sha(bytes))
        val part = File(dir, SongLibrary.partName(a)).apply { writeBytes(bytes) }
        assertTrue(SongLibrary.promote(part, s, dir))
        assertFalse(part.exists())
        assertTrue(File(dir, SongLibrary.fileName(a)).readBytes().contentEquals(bytes))
    }

    @Test fun promoteDeletesAShortOrCorruptPart() {
        val bytes = ByteArray(5000) { 7 }
        val s = song(a, bytes.size.toLong(), sha(bytes))
        val short = File(dir, SongLibrary.partName(a)).apply { writeBytes(bytes.copyOf(4000)) }
        assertFalse(SongLibrary.promote(short, s, dir))
        assertFalse(short.exists()); assertFalse(File(dir, SongLibrary.fileName(a)).exists())
        val bad = File(dir, SongLibrary.partName(a)).apply { writeBytes(bytes.copyOf().also { it[100] = 9 }) }
        assertFalse(SongLibrary.promote(bad, s, dir))
        assertFalse(bad.exists()); assertFalse(File(dir, SongLibrary.fileName(a)).exists())
    }

    @Test fun indexKeepsRenamesAndOrder() {
        val lib = ParentLibrary(2, listOf(ParentSong(a, "Moon", "Band", 1, "0".repeat(64), 0), ParentSong(b, "Sun", "", 1, "0".repeat(64), 0)))
        val named = SongLibrary.readIndex(SongLibrary.indexJson(lib))
        assertEquals("Moon", named[a]?.title); assertEquals("Band", named[a]?.artist)
        assertEquals(0, named[a]?.order); assertEquals(1, named[b]?.order)
        assertTrue(SongLibrary.readIndex("not json").isEmpty())
        assertTrue(SongLibrary.readIndex(null).isEmpty())
    }
}
