package com.bunnyos.track

import android.Manifest
import android.app.ActivityManager
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.TriggerEvent
import android.hardware.TriggerEventListener
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.bunnyos.MainActivity
import com.bunnyos.R
import com.bunnyos.find.FindBattery
import com.bunnyos.find.FindFix
import com.bunnyos.find.FindLocator
import com.bunnyos.talk.TalkApi
import com.bunnyos.talk.TalkHttp
import com.bunnyos.talk.TalkSignals
import com.bunnyos.talk.TalkStore

/**
 * Location tracking: off until a parent switches it on in BunnyTalk. The parent's switch is kept on the watch, so tracking goes on
 * without a connection and after a restart. [TrackService] records; this decides whether it runs. Nothing here logs a position.
 */
internal object TrackWorld {
    const val TAG = "BunnyTrack"
    private const val SEEN = "track_told"
    private val main = Handler(Looper.getMainLooper())
    private val io = Handler(HandlerThread("bunnyos-track").apply { start() }.looper)
    @Volatile private var syncedAt = 0L

    var settings by mutableStateOf(TrackSettings())
        private set
    /** Recording now: the sign on every page. */
    var active by mutableStateOf(false)
        internal set
    /** Something to tell the child, or to ask: shown over the page that is open. */
    var intro by mutableStateOf(false)
        private set
    /** Location is allowed, as of the last look: while bunnyOS is in use is enough, see [TrackLogic.allowed]. */
    var ready by mutableStateOf(false)
        private set
    private var laterUntil = 0L

    /** Debug builds only: what the sensors an emulator lacks would say. */
    @Volatile var debugWorn: Boolean? = null

    fun run(block: () -> Unit) { io.post(block) }

    fun allowed(context: Context): Boolean = TrackLogic.allowed { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    /** Android lets a location service start only while bunnyOS is in front, unless location is allowed all the time. */
    private fun mayStart(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState).importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND

    /** After a start of the app, a restart of the watch or an alarm: go on with what the parent last set. */
    fun wake(context: Context, done: () -> Unit = {}) {
        val app = context.applicationContext
        io.post {
            val saved = TalkStore(app).track()?.let(TrackSettings::parse) ?: TrackSettings()
            main.post { use(app, saved); done() }
        }
    }

    /** The app came to the front: a lost push is made up for, and a permission given meanwhile counts. */
    fun looked(context: Context) {
        val app = context.applicationContext
        use(app, settings)
        val now = SystemClock.elapsedRealtime()
        if (!TalkApi.configured() || syncedAt != 0L && now - syncedAt < 60_000) return
        syncedAt = now
        io.post { sync(app) }
    }

    /** Blocking; off the main thread. No connection or an odd answer keeps the copy we have. */
    fun sync(context: Context) {
        val app = context.applicationContext
        val who = TalkStore(app).identity() ?: return
        val raw = runCatching { String(TalkApi.request("track", who.token), Charsets.UTF_8) }.getOrNull() ?: return
        TrackSettings.parse(raw)?.let { keep(app, it, who.id) }
    }

    /** Off the main thread: a new answer of the server, saved and acted on. Off deletes what was waiting to be sent. */
    fun keep(app: Context, next: TrackSettings, device: String) {
        val store = TalkStore(app)
        if (store.track() != next.encode()) store.setTrack(next.encode(), device)
        if (!next.enabled) store.setTrackQueue(null, device)
        main.post { use(app, next) }
    }

    /** Main thread. */
    fun use(app: Context, next: TrackSettings) {
        val changed = next != settings
        if (changed) { Log.i(TAG, "tracking ${if (next.enabled) "on" else "off"}${if (next.precise) ", high accuracy" else ""}"); laterUntil = 0L }
        settings = next; ready = allowed(app)
        val told = app.getSharedPreferences(SEEN, Context.MODE_PRIVATE).getLong(SEEN, -1L) == next.since
        intro = next.enabled && (!told || !ready) && SystemClock.elapsedRealtime() >= laterUntil
        if (!next.enabled) { alarm(app, null); TrackService.live?.stopSelf(); return }
        val live = TrackService.live
        if (live != null) { if (changed) live.tick(); return }
        if (ready && FindLocator.on(app) && mayStart(app)) {
            runCatching { app.startForegroundService(Intent(app, TrackService::class.java)) }
                .onFailure { Log.w(TAG, "not started: ${it.javaClass.simpleName}"); alarm(app, TrackLogic.CHECK_MS) }
        } else {
            // Android refuses a location service here, so the parent is told why and the watch looks again later, or when it is next looked at.
            val state = if (ready && !FindLocator.on(app)) TrackState.LOCATION_OFF else TrackState.PERMISSION
            alarm(app, TrackLogic.CHECK_MS)
            if (changed || SystemClock.elapsedRealtime() - saidAt > TrackLogic.CHECK_MS - 60_000) { saidAt = SystemClock.elapsedRealtime(); io.post { send(app, state) } }
        }
    }
    private var saidAt = -TrackLogic.CHECK_MS

    /** The child read it. */
    fun told(context: Context) {
        context.getSharedPreferences(SEEN, Context.MODE_PRIVATE).edit().putLong(SEEN, settings.since).apply()
        intro = false
        use(context.applicationContext, settings)
    }
    /** Not allowed this time: no nagging, but the next look at the watch in an hour asks again. */
    fun later() { laterUntil = SystemClock.elapsedRealtime() + 60 * TrackLogic.MIN; intro = false }

    /** Off the main thread: sends what waits. True when the server was reached. */
    fun send(app: Context, state: TrackState): Boolean {
        val store = TalkStore(app)
        // The pairing went, perhaps noticed by another request: its tracking goes with it.
        val who = store.identity()
        if (who == null) { main.post { use(app, TrackSettings()) }; return false }
        if (!TalkApi.configured()) return false
        val queue = TrackQueue.decode(store.trackQueue()).apply { trim(System.currentTimeMillis()) }
        val waiting = queue.size
        val end = TrackUpload(queue, { store.setTrackQueue(it.encode(), who.id) },
            { String(TalkApi.request("track/points", who.token, "POST", it.toByteArray()), Charsets.UTF_8) }, { (it as? TalkHttp)?.status }).run(state)
        Log.i(TAG, "${state.wire}: sent ${waiting - queue.size} of $waiting (${end.javaClass.simpleName.lowercase()})")
        when (end) {
            is TrackUpload.End.Done -> keep(app, end.settings, who.id)
            is TrackUpload.End.Off -> keep(app, end.settings, who.id)
            TrackUpload.End.Unpaired -> { if (store.forget(who.id)) TalkSignals.changed(); main.post { use(app, TrackSettings()) } }
            TrackUpload.End.Later -> return false
        }
        return true
    }

    fun alarm(app: Context, inMs: Long?) {
        val manager = app.getSystemService(AlarmManager::class.java)
        val tick = PendingIntent.getBroadcast(app, 0, Intent(app, TrackReceiver::class.java).setAction(TrackReceiver.TICK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (inMs == null) { manager.cancel(tick); return }
        val at = SystemClock.elapsedRealtime() + inMs
        if (android.os.Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms()) manager.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, tick)
        else manager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, tick)
    }
}

/** The next look, and the first one after the watch or the app restarted. */
class TrackReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val live = TrackService.live
        if (live != null) { live.tick(); return }
        val pending = goAsync()
        TrackWorld.wake(context) { pending.finish() }
    }
    companion object { const val TICK = "com.bunnyos.track.TICK" }
}

/**
 * Records a position every few minutes while tracking is on (see [TrackLogic.plan]) and sends what it has when there is any
 * connection. In the foreground all the time, so the child sees it and Android lets it use location with the screen off; the watch
 * itself sleeps between two looks, woken by an alarm or by the motion sensor.
 */
class TrackService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val sensors by lazy { getSystemService(SensorManager::class.java) }
    private val net by lazy { getSystemService(ConnectivityManager::class.java) }
    private val awake by lazy { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "bunnyOS:track").apply { setReferenceCounted(false) } }
    private var locator: FindLocator? = null
    private var worn: Boolean? = null
    private var movedAt = SystemClock.elapsedRealtime()
    private var tickedAt = 0L
    private var plan: TrackLogic.Plan? = null
    private var last: FindFix? = null
    private var asked: ConnectivityManager.NetworkCallback? = null
    private var askedAt = -TrackLogic.CHECK_MS
    @Volatile private var unsent = false

    private val wrist = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            val on = e.values.firstOrNull()?.let { it > 0f } ?: return
            val was = worn; worn = on
            if (was == false && on) { movedAt = SystemClock.elapsedRealtime(); soon() }
        }
        override fun onAccuracyChanged(s: Sensor?, a: Int) = Unit
    }
    /** Fires once when the wearer walks or drives off, also from deep sleep, at almost no cost; then it is armed again. */
    private val motion = object : TriggerEventListener() {
        override fun onTrigger(e: TriggerEvent?) { moved(); arm() }
    }
    private val online = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = back()
        /** Deep sleep and data saving block an app's network without taking it away. */
        override fun onBlockedStatusChanged(network: Network, blocked: Boolean) { if (!blocked) back() }
        private fun back() { if (unsent) { hold(); main.post { plan?.let { upload(it.state) } } } }
    }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try { startForeground(NOTIFICATION, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION) }
        catch (e: RuntimeException) {
            // The permission or the location switch went between the check and now.
            Log.w(TrackWorld.TAG, "not started: ${e.javaClass.simpleName}")
            TrackWorld.alarm(this, TrackLogic.CHECK_MS); stopSelf(); return START_NOT_STICKY
        }
        if (live == null) {
            live = this; TrackWorld.active = true
            sensors.getDefaultSensor(Sensor.TYPE_LOW_LATENCY_OFFBODY_DETECT, true)?.let { sensors.registerListener(wrist, it, SensorManager.SENSOR_DELAY_NORMAL) }
            arm()
            runCatching { net.registerDefaultNetworkCallback(online) }
            tick()
        }
        // Android restarts it if it has to make room; the alarm does too.
        return START_STICKY
    }

    private fun arm() { sensors.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION)?.let { sensors.requestTriggerSensor(motion, it) } }
    private fun hold() = awake.acquire(90_000L)

    internal fun moved() { movedAt = SystemClock.elapsedRealtime(); soon() }

    /** Set off after standing still: do not wait out the long pause. */
    private fun soon() {
        val next = decide()
        if (plan?.state == next.state) return
        val wait = tickedAt + next.every - SystemClock.elapsedRealtime()
        if (wait <= 0) tick() else TrackWorld.alarm(this, wait)
    }

    private fun decide() = TrackLogic.plan(TrackWorld.settings, TrackWorld.debugWorn ?: worn, SystemClock.elapsedRealtime() - movedAt,
        FindBattery.read(this).first, TrackWorld.allowed(this), FindLocator.on(this))

    /** Main thread: one look. Records when it should, sends, and sets the alarm for the next. */
    internal fun tick() {
        if (locator != null) return
        val p = decide()
        plan = p; tickedAt = SystemClock.elapsedRealtime()
        TrackWorld.alarm(this, p.every)
        hold()
        if (!p.record) { upload(p.state); return }
        locator = FindLocator(this, p.search, p.good) { fix, miss ->
            locator = null
            if (fix == null || miss != null) { Log.i(TrackWorld.TAG, "no position found"); upload(TrackState.NO_FIX) } else recorded(fix, p)
        }.also { it.start() }
    }

    private fun recorded(fix: FindFix, p: TrackLogic.Plan) {
        val before = last
        // Asked twice within seconds, Android gives the same fix again: not news.
        if (before != null && !TrackLogic.newer(before, fix)) { upload(p.state); return }
        last = fix
        if (before != null && TrackLogic.moved(before, fix)) {
            movedAt = SystemClock.elapsedRealtime()
            // It was thought to be still: the next look is the one for a watch on the move.
            if (p.state == TrackState.STILL) TrackWorld.alarm(this, decide().every)
        }
        Log.i(TrackWorld.TAG, "${p.state.wire}: recorded (±${fix.accuracy.toInt()} m), next in ${p.every / 1000} s")
        val app = applicationContext
        TrackWorld.run {
            val store = TalkStore(app); val who = store.identity()
            if (who != null) {
                val queue = TrackQueue.decode(store.trackQueue()).apply { add(fix, System.currentTimeMillis()) }
                runCatching { store.setTrackQueue(queue.encode(), who.id) }.onFailure { Log.w(TrackWorld.TAG, "not stored: ${it.javaClass.simpleName}") }
            }
        }
        upload(p.state)
    }

    private fun upload(state: TrackState) {
        if (net.activeNetwork == null) { unsent = true; ask(); return }
        val app = applicationContext
        TrackWorld.run {
            val reached = TrackWorld.send(app, state)
            unsent = !reached
            main.post { if (locator == null && awake.isHeld) awake.release() }
        }
    }

    /** A watch keeps Wi-Fi off to save battery. With something to send it may bring one up, for 20 seconds, at most every 15 minutes. */
    private fun ask() {
        val now = SystemClock.elapsedRealtime()
        if (asked != null || now - askedAt < TrackLogic.CHECK_MS) { if (locator == null && awake.isHeld) awake.release(); return }
        askedAt = now
        val found = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { main.post { upload(plan?.state ?: TrackState.STILL) }; main.postDelayed({ drop() }, 60_000) }
            override fun onUnavailable() { main.post { drop(); if (locator == null && awake.isHeld) awake.release() } }
        }
        asked = found
        runCatching { net.requestNetwork(NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), found, 20_000) }
            .onFailure { asked = null }
    }
    private fun drop() { asked?.let { runCatching { net.unregisterNetworkCallback(it) } }; asked = null }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Location tracking", NotificationManager.IMPORTANCE_LOW).apply { setSound(null, null); enableVibration(false) })
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.track_icon).setOngoing(true).setLocalOnly(true)
            .setContentTitle("Location is on").setContentText(TRACK_WORDS).setContentIntent(open).build()
    }

    override fun onDestroy() {
        if (live === this) { live = null; TrackWorld.active = false }
        main.removeCallbacksAndMessages(null)
        locator?.stop(); locator = null
        sensors.unregisterListener(wrist)
        sensors.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION)?.let { sensors.cancelTriggerSensor(motion, it) }
        runCatching { net.unregisterNetworkCallback(online) }
        drop()
        if (awake.isHeld) awake.release()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "bunnyos-track"
        private const val NOTIFICATION = 7104
        internal var live: TrackService? = null
            private set
    }
}
