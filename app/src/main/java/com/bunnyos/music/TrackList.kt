package com.bunnyos.music

import com.bunnyos.voice.SongMatch
import java.io.File

/** The pure rules behind My music: which files count, how they are named and ordered, where next/previous go. */
object TrackList {
    val EXTENSIONS = setOf("mp3", "m4a", "ogg", "flac", "wav", "aac", "opus")

    /**
     * Whether a press of the play button pauses: only when the song is really sounding, which is when the button shows
     * Pause. Wanted but still loading, or waiting while the Friend talks, the button shows Play, so a press plays.
     */
    fun pressPauses(wantPlay: Boolean, prepared: Boolean, hushed: Boolean): Boolean = wantPlay && prepared && !hushed

    /** How far into a song Previous still restarts it instead of going back a song. */
    const val RESTART_AFTER_MS = 3000L

    fun isAudio(name: String): Boolean =
        !name.startsWith(".") && name.substringAfterLast('.', "").lowercase() in EXTENSIONS

    /** Audio files in a stable, case-insensitive name order. */
    fun audioFiles(files: Array<File>?): List<File> =
        files.orEmpty().filter { it.isFile && isAudio(it.name) }.sortedBy { it.name.lowercase() }

    /** Title and artist read from a file name, for files with no tags: "Artist - Title.mp3". */
    fun namesFromFile(name: String): Pair<String, String> {
        val base = name.substringBeforeLast('.').replace('_', ' ').trim()
        val i = base.indexOf(" - ")
        return if (i > 0 && i < base.length - 3) base.substring(i + 3).trim() to base.substring(0, i).trim() else base to ""
    }

    fun nextIndex(i: Int, size: Int): Int = if (size <= 0) -1 else (i + 1).mod(size)
    fun previousIndex(i: Int, size: Int): Int = if (size <= 0) -1 else (i - 1).mod(size)

    /** Previous restarts the song once it has been going a few seconds, like every player. */
    fun previousRestarts(positionMs: Long): Boolean = positionMs > RESTART_AFTER_MS

    /** The song asked for and then the same artist's others, as ids: what plays first. */
    fun artistFirst(songs: List<Track>, id: String): List<String> {
        val asked = songs.firstOrNull { it.id == id } ?: return emptyList()
        return listOf(id) + songs.filter { it.id != id && SongMatch.sameArtist(it.artist, asked.artist) }.map { it.id }
    }

    /** [songs] with the ones in [first] moved to the front, in that order; the rest keep theirs. */
    fun <T> arranged(songs: List<T>, first: List<String>, id: (T) -> String): List<T> {
        if (first.isEmpty()) return songs
        val at = songs.associateBy(id)
        val front = first.mapNotNull { at[it] }
        return front + songs.filter { id(it) !in first }
    }

    /** Where to start: the saved song when it is still in the folder, else the first one. */
    fun resumeIndex(ids: List<String>, savedId: String?): Int =
        if (ids.isEmpty()) -1 else ids.indexOf(savedId).takeIf { it >= 0 } ?: 0

    /** A saved position is worth resuming only when it is inside the song and not at its very end. */
    fun resumePosition(savedMs: Long, durationMs: Long): Long =
        if (savedMs <= 0L || (durationMs > 0 && savedMs >= durationMs - 2000L)) 0L else savedMs
}
