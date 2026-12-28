package com.bunnyos.volume

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The one volume of the watch. Voice replies, walkie messages and music use the media stream; alarms and
 * the sound of a new message follow the same step, the alarm never too quiet to wake anyone.
 */
object Volume {
    private const val TAG = "bunnyOS.volume"
    private const val PREFS = "bunnyos_volume"
    private const val KEY = "level"
    /** How long the speaker indicator stays up. */
    const val SHOW_MS = 900L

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
    private var watching = false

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
        if (saved == null) { store?.save(level); write(am, max) } else { enforce(); follow(am) }
        // every output has a volume of its own in the system: headphones that join start at the chosen step, never louder
        if (!watching) {
            watching = true
            am.registerAudioDeviceCallback(object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(added: Array<AudioDeviceInfo>) {
                    if (added.any { it.isSink && it.type != AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }) write(am, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
                }
            }, null)
        }
    }

    /** Puts the media stream back on the remembered level when something else moved it past the cap. */
    fun enforce() {
        val am = audio() ?: return
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (VolumeLogic.overCap(am.getStreamVolume(AudioManager.STREAM_MUSIC), max)) write(am, max)
    }

    /** The media stream's step out of the device's own, for the log. */
    internal fun describe(): String = audio()?.let { "stream ${it.getStreamVolume(AudioManager.STREAM_MUSIC)}/${it.getStreamMaxVolume(AudioManager.STREAM_MUSIC)}" } ?: "stream ?"

    /** The Friend is about to speak: a media stream turned down elsewhere comes back up to the chosen step, one past the cap comes down to it. */
    fun raiseForVoice() {
        val am = audio() ?: return
        enforce()
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        // a muted media stream (the ringer on vibrate can leave it so) does not come back by setting its volume alone
        val muted = am.isStreamMute(AudioManager.STREAM_MUSIC)
        if (muted) runCatching { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0) }
            .onFailure { Log.w(TAG, "could not unmute media", it) }
        val index = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        if (muted || index == 0 || VolumeLogic.raiseTo(index, level, max) != null) write(am, max)
        if (am.isStreamMute(AudioManager.STREAM_MUSIC) || am.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) {
            Log.w(TAG, "media still silent after raising: muted=${am.isStreamMute(AudioManager.STREAM_MUSIC)} ${describe()} ringer=${am.ringerMode}")
        }
    }

    /** The child is starting music: a muted media stream comes back, and one turned right down comes back up to the chosen step. */
    fun audibleForMusic() {
        val am = audio() ?: return
        if (am.isStreamMute(AudioManager.STREAM_MUSIC)) {
            runCatching { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0) }
                .onFailure { Log.w(TAG, "could not unmute media", it) }
        }
        if (am.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) write(am, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
    }

    private fun write(am: AudioManager, max: Int) {
        runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, VolumeLogic.indexFor(level, max), 0) }
            .onFailure { Log.w(TAG, "could not set the media volume", it) }
        follow(am)
    }

    /** Alarms and message sounds take the same step. */
    private fun follow(am: AudioManager) {
        // a parent looking for the watch has the alarm at its loudest just now
        if (com.bunnyos.find.FindRingService.ringing == null) runCatching {
            am.setStreamVolume(AudioManager.STREAM_ALARM, VolumeLogic.alarmIndexFor(level, am.getStreamMaxVolume(AudioManager.STREAM_ALARM)), 0)
        }
        runCatching {
            am.setStreamVolume(AudioManager.STREAM_NOTIFICATION, VolumeLogic.indexFor(level, am.getStreamMaxVolume(AudioManager.STREAM_NOTIFICATION)), 0)
        }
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

    /** True when the crown should change the volume ([VolumeLogic.crownIsVolume]); [songGoing] is a song playing. */
    fun crownOwns(songGoing: Boolean): Boolean {
        val am = audio() ?: return false
        return VolumeLogic.crownIsVolume(am.isMusicActive, songGoing, SystemClock.uptimeMillis() - lastChangeAt)
    }
}
