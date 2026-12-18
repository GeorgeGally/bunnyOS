package com.bunnyos.music

import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/** A song a parent added on the family page, as the server lists it. */
data class ParentSong(val id: String, val title: String, val artist: String, val size: Long, val sha256: String, val durationMs: Long)

/** The parent's library at one version. */
data class ParentLibrary(val version: Long, val songs: List<ParentSong>)

/** What one sync should do: fetch these (in order), remove those, and whether the storage floor stopped some. */
data class SyncPlan(val fetch: List<ParentSong>, val remove: List<File>, val heldBack: Int)

/**
 * The pure rules behind parent songs on the watch. Songs live in the My music folder as `bunny-<id>.m4a`, next to any
 * files pushed by hand, which are never touched. A download goes to a hidden `.bunny-<id>.part`, and only a file whose
 * size and SHA-256 match the server's list is renamed into place, so a half-fetched song can never play.
 */
object SongLibrary {
    /** Never fill the watch: stop fetching while less than this would be left free. */
    const val FREE_FLOOR = 1024L * 1024 * 1024
    private val ID = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")
    private val SHA = Regex("^[0-9a-f]{64}$")
    private val FILE = Regex("^bunny-([0-9a-f-]{36})\\.m4a$")
    const val INDEX = ".bunny-library.json"

    fun fileName(id: String) = "bunny-$id.m4a"
    fun partName(id: String) = ".bunny-$id.part"
    /** The song id of a parent song file, or null for any other file. */
    fun idOf(name: String): String? = FILE.matchEntire(name)?.groupValues?.get(1)?.takeIf { ID.matches(it) }

    /** The server's list; songs with a malformed id, size or checksum are left out rather than trusted. */
    fun parse(raw: String): ParentLibrary {
        val j = JSONObject(raw)
        val arr = j.getJSONArray("songs")
        val songs = (0 until arr.length()).mapNotNull { i ->
            val s = arr.getJSONObject(i)
            val id = s.optString("id"); val sha = s.optString("sha256"); val size = s.optLong("size", -1)
            if (!ID.matches(id) || !SHA.matches(sha) || size <= 0) null
            else ParentSong(id, s.optString("title").ifBlank { "Song" }, s.optString("artist"), size, sha, s.optLong("durationMs"))
        }
        return ParentLibrary(j.getLong("version"), songs)
    }

    /**
     * Which songs to fetch and which files to remove, given the files in the folder and the free space.
     * Songs are fetched oldest first; once one would leave less than [floor] free, it and every later one wait.
     */
    fun plan(lib: ParentLibrary, files: List<File>, freeBytes: Long, floor: Long = FREE_FLOOR): SyncPlan {
        val wanted = lib.songs.associateBy { it.id }
        val have = files.mapNotNull { f -> idOf(f.name)?.let { it to f } }.toMap()
        val remove = have.filterKeys { it !in wanted }.values.toMutableList()
        // parts of songs the parent removed go too
        files.filter { it.name.startsWith(".bunny-") && it.name.endsWith(".part") && it.name.removePrefix(".bunny-").removeSuffix(".part") !in wanted }.forEach { remove += it }
        var free = freeBytes + remove.filter { it.name.endsWith(".m4a") }.sumOf { it.length() }
        val fetch = mutableListOf<ParentSong>()
        var held = 0
        for (s in lib.songs) {
            if (s.id in have) continue
            val part = files.firstOrNull { it.name == partName(s.id) }?.length() ?: 0L
            val need = (s.size - part).coerceAtLeast(0)
            if (held > 0 || free - need < floor) { held++; continue }
            free -= need
            fetch += s
        }
        return SyncPlan(fetch, remove, held)
    }

    /** Where to resume a part: its length when it is a true prefix of the song, else from the start. */
    fun resumeFrom(partLength: Long, size: Long): Long = if (partLength in 1 until size) partLength else 0L

    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input -> val b = ByteArray(64 * 1024); while (true) { val n = input.read(b); if (n < 0) break; md.update(b, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Moves a finished part into place only when its size and checksum match. A part that does not match is deleted,
     * so the next sync starts the song again. True when the song is now playable.
     */
    fun promote(part: File, song: ParentSong, dir: File): Boolean {
        if (!part.isFile || part.length() != song.size || sha256(part) != song.sha256) { part.delete(); return false }
        val target = File(dir, fileName(song.id))
        if (!part.renameTo(target)) { part.delete(); return false }
        return true
    }

    /** Titles and artists by song id, so a parent's rename shows without fetching the song again. */
    fun indexJson(lib: ParentLibrary): String {
        val o = JSONObject().put("version", lib.version)
        val songs = JSONObject()
        lib.songs.forEach { songs.put(it.id, JSONObject().put("title", it.title).put("artist", it.artist).put("added", lib.songs.indexOf(it))) }
        return o.put("songs", songs).toString()
    }

    data class Named(val title: String, val artist: String, val order: Int)

    fun readIndex(raw: String?): Map<String, Named> = runCatching {
        val songs = JSONObject(raw ?: return emptyMap()).getJSONObject("songs")
        songs.keys().asSequence().associateWith { k -> songs.getJSONObject(k).let { Named(it.optString("title"), it.optString("artist"), it.optInt("added")) } }
    }.getOrDefault(emptyMap())
}
