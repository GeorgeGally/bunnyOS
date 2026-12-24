package com.bunnyos.volume

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * One volume for everything the Friend says or plays. Voice replies, walkie messages and music all
 * use the media stream, so this sets that stream and nothing else: alarms and the ringer are never
 * touched, and Do Not Disturb is left alone, except Wear's bedtime mode, which ends when the child starts music.
 */
object Volume {
    private const val TAG = "bunnyOS.volume"
    private const val PREFS = "bunnyos_volume"
    private const val KEY = "level"
    /** How long the speaker indicator stays up. */
    const val SHOW_MS = 1500L
    /** The crown keeps owning volume this long after a sound ends, so a turn does not jump pages. */
    private const val HOLD_MS = 2500L

    var level by mutableIntStateOf(VolumeLogic.DEFAULT_LEVEL)
        private set
    /** Bumped on every change that should show the indicator. */
    var shown by mutableLongStateOf(0L)
        private set

    /** True while the Volume page itself is showing: it draws the level, so the pop-up stays away. */
    var onPage by mutableStateOf(false)

    private var app: Context? = null
    private var store: VolumeStore? = null
    private var lastChangeAt = 0L

    private fun audio() = app?.getSystemService(AudioManager::class.java)

    /** Start-up: apply the remembered level, or on first run the default one (the current volume when that is louder, held under the cap). */
    fun init(context: Context) {
        val ctx = context.applicationContext
        app = ctx
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        store = VolumeStore(object : VolumeKeep {
            override fun get() = if (prefs.contains(KEY)) prefs.getInt(KEY, VolumeLogic.DEFAULT_LEVEL) else null
            override fun put(level: Int) { prefs.edit().putInt(KEY, level).apply() }
        })
        val am = audio() ?: return
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val saved = store?.saved()
        level = saved ?: VolumeLogic.firstLevel(am.getStreamVolume(AudioManager.STREAM_MUSIC), max)
        if (saved == null) { store?.save(level); write(am, max) } else enforce()
    }

    /** Puts the media stream back on the remembered level when something else moved it past the cap. */
    fun enforce() {
        val am = audio() ?: return
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (VolumeLogic.overCap(am.getStreamVolume(AudioManager.STREAM_MUSIC), max)) write(am, max)
    }

    /** The Friend is about to speak: a media stream turned down elsewhere comes back up to the chosen step. */
    fun raiseForVoice() {
        val am = audio() ?: return
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (VolumeLogic.raiseTo(am.getStreamVolume(AudioManager.STREAM_MUSIC), level, max) != null) write(am, max)
    }

    /**
     * The child is starting music. The watch's bedtime mode silences media, whatever the volume and wherever it plays, so it
     * ends; then a muted media stream comes back, and one turned right down comes back up to the chosen step.
     */
    fun audibleForMusic() {
        val ctx = app ?: return
        val am = audio() ?: return
        if (am.isStreamMute(AudioManager.STREAM_MUSIC)) {
            val bedtime = runCatching { android.provider.Settings.Global.getInt(ctx.contentResolver, BEDTIME_MODE, 0) == 1 }.getOrDefault(false)
            if (bedtime) runCatching { android.provider.Settings.Global.putInt(ctx.contentResolver, BEDTIME_MODE, 0) }
                .onSuccess { Log.i(TAG, "bedtime mode ended for music") }.onFailure { Log.w(TAG, "could not end bedtime mode", it) }
            runCatching { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0) }
                .onFailure { Log.w(TAG, "could not unmute media", it) }
        }
        if (am.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) write(am, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
    }

    /** Wear's own bedtime mode: on, it silences media along with the rest. */
    private const val BEDTIME_MODE = "bedtime_mode"

    private fun write(am: AudioManager, max: Int) {
        runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, VolumeLogic.indexFor(level, max), 0) }
    }

    /** Sets a level (1..5) and remembers it. The pop-up shows it unless [show] is false, for a page that draws the level itself. */
    fun set(newLevel: Int, test: Boolean = false, show: Boolean = true) {
        val am = audio() ?: return
        level = store?.save(newLevel) ?: VolumeLogic.clamp(newLevel)
        write(am, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
        lastChangeAt = SystemClock.uptimeMillis()
        if (show) shown = lastChangeAt
        if (test) VolumeSounds.play(level)
    }

    /** The Friend was tapped on the Volume page: it says the current step again. */
    fun sample() {
        shown = SystemClock.uptimeMillis()
        VolumeSounds.play(level)
    }

    fun step(dir: Int, test: Boolean = false) = set(VolumeLogic.step(level, dir), test)

    /** Music's own slider: 0..1 of the allowed range, kept under the cap. */
    fun setFraction(f: Float, show: Boolean = true) = set(Math.round(f.coerceIn(0f, 1f) * VolumeLogic.STEPS), show = show)

    fun fraction(): Float = level.toFloat() / VolumeLogic.STEPS

    /** True when the crown should change the volume: a sound is playing, or one just changed it. */
    fun crownOwns(): Boolean {
        val am = audio() ?: return false
        return am.isMusicActive || SystemClock.uptimeMillis() - lastChangeAt < HOLD_MS
    }
}
