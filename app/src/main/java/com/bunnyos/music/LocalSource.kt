package com.bunnyos.music

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.io.File

/**
 * "My music": audio files stored on the watch, in the app's own Music folder
 * (`/sdcard/Android/data/<package>/files/Music`, reachable with `adb push`, no permission needed).
 * Titles and artists come from the tags (file name as a fallback), cover art from the file or a
 * generated cover. Playback is a [MediaPlayer] that keeps going when the page is left, published
 * as a [MediaSession]; the last song and position are remembered.
 */
class LocalSource : MusicSource {
    override val id = "mine"

    private class Entry(val file: File, val track: Track)

    private val main = Handler(Looper.getMainLooper())
    private var context: Context? = null
    private var entries: List<Entry> = emptyList()
    private var index = 0
    private var player: MediaPlayer? = null
    private var prepared = false
    private var wantPlay = false
    private var pendingSeek = 0L
    private var session: MediaSession? = null
    private var focus: AudioFocusRequest? = null
    @Volatile private var scanned = false
    private var art: Pair<String, Bitmap>? = null
    private var scanToken = 0
    private var wake: PlaybackWakeLock? = null
    @Volatile private var path = AudioPath.SOFTWARE

    @Volatile override var state: MusicState = MusicState(); private set

    /** The Friend is listening or speaking: the song waits, still the one that is on. */
    private var hushed = false
    /** Asked to play before the folder was read: this song, or any when blank. */
    private var asked: String? = null
    override val going get() = wantPlay || asked != null
    /** The folder as it was when [entries] were read. */
    @Volatile private var seenFolder = ""

    /** The songs on the watch, for asking by name; [look] reads them. */
    val songs: List<Track> get() = entries.map { it.track }
    val read get() = scanned
    /** Ids of the songs moved to the front of the list, since a song of that artist was asked for. */
    private var first: List<String> = emptyList()

    /** Playing unheard, see [mute]; [mutedFrom] is where a song loaded meanwhile began. */
    private var muted = false
    private var mutedFrom: Long? = null
    override val soundingAt: Long? get() = player?.takeIf { prepared }?.let { p -> runCatching { if (p.isPlaying) p.currentPosition.toLong() else null }.getOrNull() }

    override fun mute(on: Boolean) {
        if (muted == on) return
        muted = on
        val from = mutedFrom
        mutedFrom = null
        if (prepared) runCatching { player?.let { p -> level(p); if (from != null) p.seekTo(from.toInt()) } }
    }

    private fun level(p: MediaPlayer) { val v = if (muted) 0f else 1f; p.setVolume(v, v) }

    override fun hush(on: Boolean) {
        if (hushed == on) return
        hushed = on
        if (!wantPlay || !prepared) return
        runCatching { if (on) player?.pause() else player?.start() }
        publish()
    }

    /** Read the songs ahead of a request, only when the folder changed since the last time. */
    fun look(context: Context) {
        val app = context.applicationContext
        this.context = app
        rescan(app, onlyIfChanged = true)
    }

    /** Play the song [id] and then the same artist's others, or carry on with the last one when null. */
    fun playSong(id: String?) {
        if (!scanned) { asked = id.orEmpty(); return }
        if (id.isNullOrEmpty() || entries.none { it.track.id == id }) { resume(); return }
        // the place in the song that was on is kept under its own name, before the list moves
        if (prepared) saveResume()
        releasePlayer()
        first = TrackList.artistFirst(entries.map { it.track }, id)
        entries = TrackList.arranged(entries, first) { it.track.id }
        playQueueItem(entries.indexOfFirst { it.track.id == id })
    }

    override fun start(context: Context) {
        val app = context.applicationContext
        this.context = app
        if (session == null) session = MediaSession(app, "bunnyOS my music").apply {
            setCallback(object : MediaSession.Callback() {
                // a headset or the system asks for one or the other, never a toggle
                override fun onPlay() { if (entries.isNotEmpty() && !TrackList.pressPauses(wantPlay, prepared, hushed)) play() }
                override fun onPause() { if (isPlaying()) pause() }
                override fun onSkipToNext() = next()
                override fun onSkipToPrevious() = previous()
                override fun onSkipToQueueItem(id: Long) = playQueueItem(id.toInt())
                override fun onSeekTo(pos: Long) { player?.takeIf { prepared }?.seekTo(pos.toInt()); publish() }
            }, main)
            isActive = true
        }
        rescan(app)
    }

    /** Playback started here keeps going when the page is left. */
    override fun stop() = Unit

    /** Songs a parent sent arrived or went: look at the folder again. */
    fun refresh() { context?.let { rescan(it) } }

    /** Re-read the folder (the page calls this each time it opens, so freshly pushed files show up). */
    private fun rescan(app: Context, onlyIfChanged: Boolean = false) {
        val token = ++scanToken
        Thread({
            val now = folder(app).listFiles().orEmpty().sortedBy { it.name }.joinToString { "${it.name}:${it.length()}:${it.lastModified()}" }
            if (onlyIfChanged && scanned && now == seenFolder) return@Thread
            val list = scan(app)
            main.post { if (token == scanToken) { seenFolder = now; adopt(list) } }
        }, "bunnyOS-my-music-scan").apply { isDaemon = true; start() }
    }

    private fun adopt(found: List<Entry>) {
        val list = TrackList.arranged(found, first) { it.track.id }
        val current = entries.getOrNull(index)?.track?.id
        val firstTime = !scanned
        scanned = true
        // a parent renaming a song changes its title, not its file
        val same = list.size == entries.size && list.indices.all { list[it].track == entries[it].track }
        if (same && !firstTime) return
        entries = list
        val keep = list.indexOfFirst { it.track.id == current }
        if (firstTime || keep < 0) {
            val saved = prefs()?.getString(KEY_ID, null)
            index = TrackList.resumeIndex(list.map { it.track.id }, saved)
            pendingSeek = if (index >= 0 && list[index].track.id == saved) {
                TrackList.resumePosition(prefs()?.getLong(KEY_POS, 0L) ?: 0L, list[index].track.durationMs)
            } else 0L
            if (index < 0) { releasePlayer(); wantPlay = false }
        } else index = keep
        asked?.let { asked = null; playSong(it) }
        // a song waiting to resume shows its cover before it is played
        if (pendingSeek > 0 && !prepared) list.getOrNull(index)?.let { loadArt(it) }
        publish()
    }

    private fun prefs() = context?.getSharedPreferences("bunnyos_music", Context.MODE_PRIVATE)

    private fun saveResume() {
        val e = entries.getOrNull(index) ?: return
        prefs()?.edit()?.putString(KEY_ID, e.track.id)?.putLong(KEY_POS, positionMs())?.apply()
    }

    private fun positionMs(): Long =
        if (prepared) runCatching { player?.currentPosition?.toLong() }.getOrNull() ?: pendingSeek else pendingSeek

    private fun isPlaying() = wantPlay

    // ------------------------------------------------------------------ transport

    override fun pauseIfPlaying() { asked = null; if (wantPlay) pause() }

    override fun playPause() {
        if (entries.isEmpty()) return
        if (TrackList.pressPauses(wantPlay, prepared, hushed)) pause() else play()
    }

    private fun play() {
        if (!requestFocus()) return
        wantPlay = true
        val p = player
        if (p != null && prepared) { if (!hushed) p.start(); publish() } else load(index, pendingSeek)
    }

    override fun pause() {
        asked = null
        wantPlay = false
        if (prepared) runCatching { player?.pause() }
        saveResume()
        publish()
    }

    override fun next() = goTo(TrackList.nextIndex(index, entries.size), wantPlay || state.track == null)

    override fun previous() {
        if (prepared && TrackList.previousRestarts(positionMs())) {
            player?.seekTo(0); publish()
        } else goTo(TrackList.previousIndex(index, entries.size), wantPlay)
    }

    override fun playQueueItem(index: Int) = goTo(index.coerceIn(0, (entries.size - 1).coerceAtLeast(0)), true)

    /** The page's big button: start (or resume) the songs. */
    override fun openMusic(context: Context) { if (!wantPlay) playPause() }

    private fun goTo(i: Int, play: Boolean) {
        if (i < 0 || i >= entries.size) return
        if (prepared || player != null) saveResume()
        index = i
        pendingSeek = 0L
        if (play && requestFocus()) { wantPlay = true; load(i, 0L) }
        else { wantPlay = false; releasePlayer(); publish() }
    }

    private fun load(i: Int, seekTo: Long) {
        val app = context ?: return
        val e = entries.getOrNull(i) ?: return
        releasePlayer()
        val p = MediaPlayer()
        player = p
        runCatching {
            p.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            if (wake == null) wake = PlaybackWakeLock(app)
            wake?.hold(e.track.durationMs)
            probeOffload(app, e)
            p.setDataSource(e.file.path)
            p.setOnPreparedListener { mp ->
                if (player !== mp) return@setOnPreparedListener
                prepared = true
                if (seekTo > 0) mp.seekTo(seekTo.toInt())
                level(mp)
                if (muted) mutedFrom = seekTo
                if (wantPlay && !hushed) mp.start()
                loadArt(e)
                publish()
            }
            p.setOnCompletionListener { mp ->
                if (player !== mp) return@setOnCompletionListener
                prefs()?.edit()?.putLong(KEY_POS, 0L)?.apply()
                goTo(TrackList.nextIndex(index, entries.size), true)
            }
            p.setOnErrorListener { mp, what, extra ->
                Log.w(TAG, "cannot play ${e.file.name}: $what/$extra")
                if (player === mp) {
                    // skip a broken file rather than stall; stop when every file fails in a row
                    releasePlayer()
                    if (++failures < entries.size) goTo(TrackList.nextIndex(index, entries.size), true) else { wantPlay = false; failures = 0; publish() }
                }
                true
            }
            p.prepareAsync()
        }.onFailure { Log.w(TAG, "could not open ${e.file.name}", it); releasePlayer(); wantPlay = false; publish() }
        publish()
    }

    private var failures = 0
    private var resumeOnGain = false

    /** Ask the watch, off the main thread, which route this song takes, and log it. The system player chooses the route itself; this records what it can use. */
    private fun probeOffload(app: Context, e: Entry) {
        Thread({
            val p = OffloadProbe.pathFor(app, e.file)
            path = p
            Log.i(TAG, "audio path for ${e.file.name}: $p")
        }, "bunnyOS-my-music-offload").apply { isDaemon = true; start() }
    }

    /** Hold the CPU only while a song is actually meant to be playing; let go the moment it is not. */
    private fun syncWake() {
        if (!(wantPlay && player != null)) wake?.release()
    }

    private fun releasePlayer() {
        prepared = false
        player?.let { p -> p.setOnPreparedListener(null); p.setOnCompletionListener(null); p.setOnErrorListener(null); runCatching { p.release() } }
        player = null
        wake?.release()
    }

    /** Release audio and the session (switching to another source). */
    fun release() {
        if (prepared) saveResume()
        wantPlay = false
        releasePlayer()
        abandonFocus()
        session?.release(); session = null
        publish()
    }

    // ------------------------------------------------------------------ audio focus

    private fun requestFocus(): Boolean {
        val app = context ?: return false
        val am = app.getSystemService(AudioManager::class.java)
        val req = focus ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setOnAudioFocusChangeListener({ change ->
                when (change) {
                    AudioManager.AUDIOFOCUS_LOSS -> { resumeOnGain = false; if (wantPlay) pause() }
                    // a call or another app's short sound: step aside, and carry on when it is over
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (wantPlay) { resumeOnGain = true; pause() }
                    AudioManager.AUDIOFOCUS_GAIN -> if (resumeOnGain) { resumeOnGain = false; play() }
                }
            }, main)
            .build().also { focus = it }
        return am.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonFocus() {
        val app = context ?: return
        focus?.let { app.getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) }
    }

    // ------------------------------------------------------------------ state

    private fun publish() {
        syncWake()
        val now = SystemClock.elapsedRealtime()
        val e = entries.getOrNull(index)
        val track = e?.track?.let { t -> if (art?.first == t.id) t.copy(art = art?.second) else t }
        val queue = entries.map { it.track }
        val pos = positionMs()
        if (wantPlay || prepared) started = true
        state = when {
            !scanned -> MusicState()
            entries.isEmpty() -> MusicState(status = SourceStatus.NO_FILES)
            else -> MusicState(
                status = SourceStatus.READY,
                // before the first press the page shows its "Play" idle screen; once a song is chosen it shows the song
                track = if (wantPlay || prepared || pendingSeek > 0 || started) track else null,
                playing = wantPlay && prepared && !hushed,
                positionMs = pos,
                positionAt = now,
                queue = queue,
                queueIndex = index,
                canPrevious = true,
                canNext = entries.size > 1,
            )
        }
        val s = session ?: return
        if (e == null) return
        s.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, e.track.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, e.track.artist)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, e.track.durationMs)
                .apply { track?.art?.let { putBitmap(MediaMetadata.METADATA_KEY_ART, it) } }
                .build()
        )
        s.setPlaybackState(
            PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                    PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SEEK_TO)
                .setState(if (wantPlay && prepared && !hushed) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, pos, if (wantPlay && !hushed) 1f else 0f, now)
                .build()
        )
    }

    private var started = false

    /** The cover for the song now playing: the file's own, else a generated one. Decoded off the main thread. */
    private fun loadArt(e: Entry) {
        if (art?.first == e.track.id) return
        Thread({
            val bmp = readArt(e.file) ?: GeneratedCover.paint(e.track.title)
            main.post { if (entries.getOrNull(index)?.track?.id == e.track.id) { art = e.track.id to bmp; publish() } }
        }, "bunnyOS-my-music-art").apply { isDaemon = true; start() }
    }

    // ------------------------------------------------------------------ files

    companion object {
        private const val TAG = "bunnyOS.music"
        private const val KEY_ID = "mine_id"
        private const val KEY_POS = "mine_pos"

        /** The folder to put songs in; created on first use. */
        fun folder(context: Context): File {
            val dir = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: File(context.filesDir, "Music")
            if (!dir.exists()) dir.mkdirs()
            return dir
        }

        /** Cheap count for choosing a starting mode: no tag reading. */
        fun hasSongs(context: Context): Boolean = TrackList.audioFiles(folder(context).listFiles()).isNotEmpty()

        /** Tags already read, by path, length and date: each song that arrives looks at the folder again, and a large library must not be read whole every time. */
        private val tagged = java.util.concurrent.ConcurrentHashMap<String, Track>()
        private fun stamp(f: File) = "${f.path}:${f.length()}:${f.lastModified()}"

        private fun scan(context: Context): List<Entry> {
            val mmr = MediaMetadataRetriever()
            try {
                val dir = folder(context)
                // songs a parent sent carry the title and artist the parent gave them, and come after hand-pushed files, oldest first
                val named = SongLibrary.readIndex(runCatching { File(dir, SongLibrary.INDEX).readText() }.getOrNull())
                val files = TrackList.audioFiles(dir.listFiles()).sortedWith(compareBy({ SongLibrary.idOf(it.name) != null }, { named[SongLibrary.idOf(it.name)]?.order ?: 0 }))
                tagged.keys.retainAll(files.mapTo(HashSet()) { stamp(it) })
                return files.map { f ->
                    val own = tagged.getOrPut(stamp(f)) { readTags(mmr, f) }
                    val given = named[SongLibrary.idOf(f.name)]
                    Entry(f, if (given == null) own else own.copy(title = given.title.ifBlank { own.title }, artist = given.artist))
                }
            } finally { runCatching { mmr.release() } }
        }

        /** Title, artist, album and length from the file's tags, or its name when it has none. */
        private fun readTags(mmr: MediaMetadataRetriever, f: File): Track {
            val (nameTitle, nameArtist) = TrackList.namesFromFile(f.name)
            var title = nameTitle; var artist = nameArtist; var album = ""; var dur = 0L
            runCatching {
                mmr.setDataSource(f.path)
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }?.let { title = it.trim() }
                (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST))
                    ?.takeIf { it.isNotBlank() }?.let { artist = it.trim() }
                album = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.trim().orEmpty()
                dur = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            }
            return Track(f.name, title, artist, dur, album = album)
        }

        private fun readArt(file: File): Bitmap? {
            val mmr = MediaMetadataRetriever()
            return try {
                mmr.setDataSource(file.path)
                val bytes = mmr.embeddedPicture ?: return null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= 256) sample *= 2
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            } catch (_: Exception) { null } finally { runCatching { mmr.release() } }
        }
    }
}

/** A soft two-tone cover for songs with no art, tinted from the title so each song keeps its own. */
object GeneratedCover {
    private const val S = 256

    fun paint(title: String): Bitmap {
        val h = (title.hashCode() and 0x7fffffff) % 360
        val bmp = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, S.toFloat(), S.toFloat(), Color.HSVToColor(floatArrayOf(h.toFloat(), 0.32f, 1f)), Color.HSVToColor(floatArrayOf(((h + 40) % 360).toFloat(), 0.45f, 0.92f)), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, S.toFloat(), S.toFloat(), p)
        p.shader = null
        p.color = Color.argb(110, 255, 255, 255)
        c.drawCircle(S * 0.34f, S * 0.36f, S * 0.22f, p)
        c.drawCircle(S * 0.7f, S * 0.68f, S * 0.15f, p)
        return bmp
    }
}
