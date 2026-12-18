package com.bunnyos.find

import android.app.ActivityOptions
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.bunnyos.R
import com.bunnyos.talk.TalkApi
import com.bunnyos.talk.TalkHttp
import com.bunnyos.talk.TalkStore

/** Battery level and charging state, read from the sticky battery broadcast; no receiver is kept. */
internal object FindBattery {
    fun read(context: Context): Pair<Int?, Boolean> {
        val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null to false
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1); val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val pct = if (level >= 0 && scale > 0) (level * 100 / scale) else null
        return pct to (status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL)
    }
    fun header(context: Context): String? = read(context).let { (l, c) -> FindLogic.batteryHeader(l, c) }
}

/**
 * Rings the watch for a parent. Started by a find push (or the debug push): it goes to the foreground at once, then asks the
 * family server, with this watch's own token, whether there really is a live ring. Only then it rings: alarm stream at full
 * volume, strong vibration and a bright ring screen, until a tap on the watch, a parent's Stop, or two minutes.
 */
class FindRingService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val io = HandlerThread("bunnyos-find").apply { start() }
    private val net = Handler(io.looper)
    private var player: MediaPlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var savedVolume = -1
    private var started = 0L
    private val vibrator by lazy { getSystemService(Vibrator::class.java) }
    private val audio by lazy { getSystemService(AudioManager::class.java) }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            CHECK -> {
                // Every start of a foreground service must go to the foreground, even when it is already ringing.
                goForeground(ringing)
                val wanted = intent.getStringExtra(EXTRA_ID)
                if (ringing != null && (wanted == null || wanted == ringing?.id)) return START_NOT_STICKY
                net.post { check(wanted) }
            }
            STOP -> if (ringing == null || ringing?.id == intent.getStringExtra(EXTRA_ID)) finish(null)
            FOUND -> ringing?.let { r -> finish("found", r) }
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun identity() = TalkStore(this).identity()

    /** Fetches the live ring; rings only when there is one (and, after a push, only that one). */
    private fun check(wanted: String?) {
        val token = identity()?.token
        // A push often lands as the network wakes up: a few quick tries before giving up (a 4xx answer is final).
        var command: FindCommand? = null
        for (attempt in 0 until 3) {
            if (token == null) break
            try { command = FindLogic.parsePending(String(TalkApi.request("find/pending", token), Charsets.UTF_8)); break }
            catch (e: Exception) {
                Log.i(TAG, "check failed: ${(e as? TalkHttp)?.status ?: e.javaClass.simpleName}")
                if (e is TalkHttp && e.status in 400..499) break
                Thread.sleep(2000L * (attempt + 1))
            }
        }
        main.post {
            if (command == null || (wanted != null && command.id != wanted)) { Log.i(TAG, "no live ring"); if (ringing == null) stopSelf(); return@post }
            if (ringing?.id == command.id) return@post
            ring(command)
        }
    }

    private fun goForeground(command: FindCommand?) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Find the watch", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null); enableVibration(false); lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        })
        val open = PendingIntent.getActivity(this, 0, Intent(this, FindRingActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val found = PendingIntent.getService(this, 1, Intent(this, FindRingService::class.java).setAction(FOUND), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val b = Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.alarm_icon)
            .setCategory(Notification.CATEGORY_ALARM).setVisibility(Notification.VISIBILITY_PUBLIC).setOngoing(true).setLocalOnly(true)
        if (command == null) b.setContentTitle("BunnyTalk").setContentText("Checking…")
        else b.setContentTitle("${command.byLabel} is looking for your watch").setContentText("Tap to stop")
            .setContentIntent(open).setFullScreenIntent(open, true)
            .addAction(Notification.Action.Builder(null, "Found it", found).build())
        startForeground(NOTIFICATION, b.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        if (command != null) runCatching {
            // The full-screen intent wakes a sleeping screen; when the watch is already awake, bring the ring screen up ourselves.
            val options = ActivityOptions.makeBasic()
            if (Build.VERSION.SDK_INT >= 34) options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
            open.send(this, 0, null, null, null, null, options.toBundle())
        }
    }

    private fun ring(command: FindCommand) {
        releaseAudio()
        ringing = command; started = System.currentTimeMillis()
        goForeground(command)
        val power = getSystemService(PowerManager::class.java)
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "bunnyOS:find").apply { acquire(FindLogic.RING_MS + 15_000) }
        @Suppress("DEPRECATION")
        power.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE, "bunnyOS:find-screen").acquire(15_000)
        // Silent and muted watches still ring: the alarm stream at its loudest, put back afterwards.
        runCatching {
            savedVolume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
            audio.setStreamVolume(AudioManager.STREAM_ALARM, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
        }
        player = runCatching {
            MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                resources.openRawResourceFd(R.raw.alarm_robot).use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }
                isLooping = true; setVolume(1f, 1f)
                setWakeMode(this@FindRingService, PowerManager.PARTIAL_WAKE_LOCK)
                prepare(); start()
            }
        }.onFailure { Log.w(TAG, "player failed", it) }.getOrNull()
        vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 500, 250, 500, 900), 0),
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        Log.i(TAG, "ringing ${command.id} stream=alarm volume=${audio.getStreamVolume(AudioManager.STREAM_ALARM)}/${audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)} playing=${player?.isPlaying == true}")
        send(command.id, FindLogic.report("ringing", FindBattery.read(this).first, FindBattery.read(this).second))
        main.postDelayed(tick, FindLogic.POLL_MS)
    }

    /** Every few seconds while ringing: has a parent stopped it? Also the two-minute cap. */
    private val tick = object : Runnable {
        override fun run() {
            val r = ringing ?: return
            if (System.currentTimeMillis() - started >= FindLogic.RING_MS) { finish("timeout", r); return }
            net.post {
                val token = identity()?.token ?: return@post
                val live = runCatching { FindLogic.parsePending(String(TalkApi.request("find/pending", token), Charsets.UTF_8)) }
                main.post {
                    if (ringing?.id != r.id) return@post
                    if (live.isSuccess && live.getOrNull()?.id != r.id) { Log.i(TAG, "stopped by a parent"); finish(null) }
                    else main.postDelayed(this, FindLogic.POLL_MS)
                }
            }
        }
    }

    private fun send(id: String, body: String) {
        val token = identity()?.token ?: return
        net.post {
            try {
                val answer = String(TalkApi.request("find/$id/report", token, "POST", body.toByteArray()), Charsets.UTF_8)
                if (!FindLogic.keepRinging(answer)) main.post { if (ringing?.id == id) finish(null) }
            } catch (e: Exception) { Log.i(TAG, "report failed: ${(e as? TalkHttp)?.status ?: e.javaClass.simpleName}") }
        }
    }

    /** Ends the ring; [state] is what to tell the server (null when the server already knows, as after a parent's Stop). */
    private fun finish(state: String?, command: FindCommand? = ringing) {
        if (state != null && command != null) { val (b, c) = FindBattery.read(this); send(command.id, FindLogic.report(state, b, c)) }
        main.removeCallbacks(tick)
        releaseAudio()
        ringing = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        // Let a last report go out before the thread ends with the service.
        net.post { main.post { stopSelf() } }
    }

    private fun releaseAudio() {
        player?.runCatching { stop(); release() }
        player = null
        vibrator.cancel()
        if (savedVolume >= 0) runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, savedVolume, 0) }
        savedVolume = -1
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    override fun onDestroy() {
        main.removeCallbacks(tick)
        releaseAudio()
        ringing = null
        io.quitSafely()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "BunnyFind"
        internal const val CHECK = "com.bunnyos.find.CHECK"
        internal const val STOP = "com.bunnyos.find.STOP"
        internal const val FOUND = "com.bunnyos.find.FOUND"
        internal const val EXTRA_ID = "id"
        private const val CHANNEL = "bunnyos-find"
        private const val NOTIFICATION = 7101
        internal var ringing by mutableStateOf<FindCommand?>(null)
            private set

        /** A find push (or the debug push): check that ring, or stop it. A stop never starts anything. */
        internal fun onPush(context: Context, push: FindLogic.Push) {
            if (TalkStore(context).identity() == null) return
            when (push) {
                is FindLogic.Push.Check -> runCatching {
                    context.startForegroundService(Intent(context, FindRingService::class.java).setAction(CHECK).putExtra(EXTRA_ID, push.id))
                }.onFailure { Log.w(TAG, "could not start: ${it.javaClass.simpleName}") }
                is FindLogic.Push.Stop -> if (ringing?.id == push.id)
                    context.startService(Intent(context, FindRingService::class.java).setAction(STOP).putExtra(EXTRA_ID, push.id))
            }
        }

        /** The watch was tapped. */
        internal fun found(context: Context) {
            if (ringing != null) context.startService(Intent(context, FindRingService::class.java).setAction(FOUND))
        }

        private var lastCheck = 0L
        /** While the watch is in use: a ring may be waiting that no push brought (push off or lost). At most once a minute. */
        internal fun checkSoon(context: Context) {
            val now = System.currentTimeMillis()
            if (ringing != null || now - lastCheck < 60_000 || !TalkApi.configured() || TalkStore(context).identity() == null) return
            lastCheck = now
            Thread {
                val token = TalkStore(context).identity()?.token ?: return@Thread
                val c = runCatching { FindLogic.parsePending(String(TalkApi.request("find/pending", token), Charsets.UTF_8)) }.getOrNull() ?: return@Thread
                Handler(Looper.getMainLooper()).post { onPush(context, FindLogic.Push.Check(c.id)) }
            }.start()
        }
    }
}
