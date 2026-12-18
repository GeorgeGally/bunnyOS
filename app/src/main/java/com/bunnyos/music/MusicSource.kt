package com.bunnyos.music

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock

/** One song as the music page sees it. */
data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    /** Cover art when the source publishes it; the page draws a fallback record when null. */
    val art: Bitmap? = null,
    val album: String = "",
)

/** Whether the source can be used at all. */
enum class SourceStatus {
    /** Source works; [MusicState.track] may still be null when nothing is playing. */
    READY,
    /** Notification-listener access has not been granted, so sessions cannot be read. */
    NO_PERMISSION,
    /** The music app is not installed (or disabled) on this watch. */
    NOT_INSTALLED,
    /** My music has no audio files in its folder yet. */
    NO_FILES,
}

/** A tap on Play when YouTube Music has no live session to steer. */
enum class PlayStart {
    IDLE,
    /** YouTube Music was asked to play and has a moment to answer. */
    STARTING,
    /** It never answered: nobody is signed in, the account has no Music Premium, or it has nothing to resume. */
    REFUSED,
}

/** A snapshot of what the source is doing. Position is extrapolated by [positionNow]. */
data class MusicState(
    val status: SourceStatus = SourceStatus.READY,
    val track: Track? = null,
    val playing: Boolean = false,
    val positionMs: Long = 0L,
    /** `SystemClock.elapsedRealtime()` when [positionMs] was true. */
    val positionAt: Long = 0L,
    val speed: Float = 1f,
    val queue: List<Track> = emptyList(),
    /** Index of [track] in [queue], or -1 when unknown. */
    val queueIndex: Int = -1,
    val canPrevious: Boolean = false,
    val canNext: Boolean = false,
    /** How far a tap on Play has got while there is no [track]; only the YouTube Music remote uses it. */
    val start: PlayStart = PlayStart.IDLE,
) {
    /** Where [track] is in [queue]: [queueIndex] when it points at that song, else found by id, then by name; -1 when it is not there. */
    fun playingIndex(): Int {
        val t = track ?: return -1
        fun named(q: Track) = q.title == t.title && (q.artist == t.artist || q.artist.isEmpty())
        val at = queue.getOrNull(queueIndex)
        if (at != null && (at.id == t.id || named(at))) return queueIndex
        return queue.indexOfFirst { it.id == t.id }.takeIf { it >= 0 }
            ?: queue.indexOfFirst(::named).takeIf { it >= 0 }
            ?: if (at != null) queueIndex else -1
    }

    fun positionNow(now: Long = SystemClock.elapsedRealtime()): Long {
        val p = if (playing) positionMs + ((now - positionAt) * speed).toLong() else positionMs
        val d = track?.durationMs ?: 0L
        return if (d > 0) p.coerceIn(0L, d) else p.coerceAtLeast(0L)
    }

    fun progress(now: Long = SystemClock.elapsedRealtime()): Float {
        val d = track?.durationMs ?: 0L
        return if (d > 0) positionNow(now).toFloat() / d else 0f
    }
}

/**
 * Where the music comes from. The page only talks to this interface, so the YouTube Music
 * remote and the bundled demo tunes are interchangeable.
 */
interface MusicSource {
    val id: String
    /** Begin observing (and, for the demo, preparing audio). Called when the page becomes active. */
    fun start(context: Context)
    /** Stop observing. Playback started elsewhere keeps going. */
    fun stop()
    /** Latest snapshot; cheap, safe to call every frame. */
    val state: MusicState
    fun playPause()
    fun next()
    fun previous()
    /** Jump to an entry of [MusicState.queue]. */
    fun playQueueItem(index: Int)
    /**
     * The big friendly button when nothing is playing: opens the official app, or starts the demo.
     * Also used by the no-permission state to open the access settings.
     */
    fun openMusic(context: Context)
    /** Pause our own playback when the person switches to another source; a no-op for a remote. */
    fun pauseIfPlaying() = Unit
    /** Music is on as far as the child is concerned, even while [hush] holds it. */
    val going: Boolean get() = state.playing
    /** Keep quiet while the Friend listens and speaks, then carry on by itself. */
    fun hush(on: Boolean) = Unit
    /** Where in the song the sound is right now, or null while nothing sounds: moves only when it really plays. */
    val soundingAt: Long? get() = if (state.playing) state.positionNow() else null
    /** Play without being heard, to see that a song really starts. */
    fun mute(on: Boolean) = Unit
    /** Pause because the child asked, whatever is playing. */
    fun pause() = pauseIfPlaying()
    /** Play or carry on, without opening anything. */
    fun resume() { if (!going) playPause() }
}
