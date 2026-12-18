package com.bunnyos.music

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import android.view.KeyEvent

/**
 * Exists only so the system lets bunnyOS read media sessions
 * ([MediaSessionManager.getActiveSessions] needs an enabled listener). Every notification is
 * ignored; nothing is read, kept or forwarded.
 */
class MusicListenerService : NotificationListenerService() {
    // The system keeps this process bound, which is what lets the charging screen hear the charger.
    override fun onListenerConnected() = com.bunnyos.charging.ChargingTrigger.attach(this)
    override fun onListenerDisconnected() = com.bunnyos.charging.ChargingTrigger.detach(this)
    override fun onNotificationPosted(sbn: StatusBarNotification?) = Unit
    override fun onNotificationRemoved(sbn: StatusBarNotification?) = Unit
}

/**
 * A remote control for the official YouTube Music app: reads its media session (title, artist,
 * art, play state, queue when published) and sends the transport actions it advertises. With no
 * live session, Play opens the app and presses Play there, which resumes its last queue; when no
 * song comes, the page says what is missing.
 */
class YouTubeMusicSource(
    /** The only package whose session is read. Debug builds may point it at bunnyOS's own demo. */
    private val targetPackage: String = YT_MUSIC,
) : MusicSource {
    override val id = "youtube"

    @Volatile override var state: MusicState = MusicState(status = SourceStatus.NOT_INSTALLED); private set

    private var context: Context? = null
    private var manager: MediaSessionManager? = null
    private var controller: MediaController? = null
    private val main = Handler(Looper.getMainLooper())
    private var listening = false
    /** Play was tapped with nothing live: the session that appears is told to play, once. */
    private var wantPlay = false
    private val giveUp = Runnable { refused() }
    private val press = Runnable { pressPlay() }

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { list -> pick(list) }

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = refresh()
        override fun onPlaybackStateChanged(s: PlaybackState?) = refresh()
        override fun onQueueChanged(queue: MutableList<MediaSession.QueueItem>?) = refresh()
        override fun onSessionDestroyed() { attach(null) }
    }

    override fun start(context: Context) {
        val app = context.applicationContext
        this.context = app
        val now = SetupStep.status(installed(app), accessGranted(app))
        if (now != SourceStatus.READY) { detach(); state = MusicState(status = now); return }
        val msm = app.getSystemService(MediaSessionManager::class.java)
        manager = msm
        // Said now, not when a session turns up: with none live the last missing step would stay on screen.
        if (state.status != now) state = MusicState(status = now)
        val component = listenerComponent(app)
        try {
            if (!listening) { msm.addOnActiveSessionsChangedListener(sessionsChanged, component, main); listening = true }
            pick(msm.getActiveSessions(component))
        } catch (e: SecurityException) {
            Log.w(TAG, "session access refused", e)
            detach()
            state = MusicState(status = SourceStatus.NO_PERMISSION)
        }
    }

    override fun stop() {
        settle()
        detach()
        if (state.start != PlayStart.IDLE) state = state.copy(start = PlayStart.IDLE)
    }

    private fun detach() {
        if (listening) runCatching { manager?.removeOnActiveSessionsChangedListener(sessionsChanged) }
        listening = false
        attach(null)
    }

    private fun pick(list: List<MediaController>?) {
        attach(list?.firstOrNull { it.packageName == targetPackage })
    }

    private fun attach(c: MediaController?) {
        if (c?.sessionToken == controller?.sessionToken && c != null) { refresh(); return }
        controller?.unregisterCallback(callback)
        controller = c
        c?.registerCallback(callback, main)
        refresh()
    }

    private fun refresh() {
        val c = controller
        if (c == null) {
            if (state.status == SourceStatus.READY || state.track != null) state = MusicState(status = SourceStatus.READY, start = state.start)
            return
        }
        val md = c.metadata
        val ps = c.playbackState
        val track = md?.let {
            Track(
                id = it.getString(MediaMetadata.METADATA_KEY_MEDIA_ID) ?: it.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty(),
                title = it.getString(MediaMetadata.METADATA_KEY_TITLE) ?: it.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE).orEmpty(),
                artist = it.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: it.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE).orEmpty(),
                durationMs = it.getLong(MediaMetadata.METADATA_KEY_DURATION),
                art = art(it),
            )
        }
        val playing = ps?.state == PlaybackState.STATE_PLAYING || ps?.state == PlaybackState.STATE_BUFFERING
        if (playing && track != null) settle()
        else if (wantPlay && track != null) { settle(); c.transportControls.play() }
        val queue = c.queue.orEmpty()
        val active = ps?.activeQueueItemId ?: MediaSession.QueueItem.UNKNOWN_ID.toLong()
        val actions = ps?.actions ?: 0L
        state = MusicState(
            status = SourceStatus.READY,
            track = track,
            playing = playing,
            positionMs = ps?.position ?: 0L,
            positionAt = ps?.lastPositionUpdateTime?.takeIf { it > 0 } ?: SystemClock.elapsedRealtime(),
            speed = ps?.playbackSpeed?.takeIf { it > 0f } ?: 1f,
            queue = queue.map { q ->
                Track(q.queueId.toString(), q.description.title?.toString().orEmpty(), q.description.subtitle?.toString().orEmpty(), 0L, q.description.iconBitmap)
            },
            queueIndex = queue.indexOfFirst { it.queueId == active },
            canPrevious = actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L,
            canNext = actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L,
            start = if (track == null) state.start else PlayStart.IDLE,
        )
    }

    private fun art(md: MediaMetadata): Bitmap? =
        md.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)

    override fun playPause() {
        val c = controller ?: return
        if (state.playing) c.transportControls.pause() else c.transportControls.play()
    }

    /** The Friend is talking and this was playing: it is told to carry on afterwards. */
    private var held = false
    private var quiet = false
    override val going get() = held || state.playing

    override fun hush(on: Boolean) {
        val c = controller
        quiet = on
        if (on && state.playing) { held = true; c?.transportControls?.pause() }
        else if (!on && held) { held = false; c?.transportControls?.play() }
    }

    override fun pause() { held = false; controller?.transportControls?.pause() }
    override fun resume() { if (going) return; if (quiet) held = true else controller?.transportControls?.play() }

    override fun next() { controller?.transportControls?.skipToNext() }
    override fun previous() { controller?.transportControls?.skipToPrevious() }

    override fun playQueueItem(index: Int) {
        val c = controller ?: return
        val item = c.queue?.getOrNull(index) ?: return
        c.transportControls.skipToQueueItem(item.queueId)
    }

    /**
     * Ask YouTube Music to carry on with its last queue. With no live session the app is opened
     * first and pressed there: Android stops it starting its player from the background, and it
     * refuses media browser connections from other apps. On screen it also shows what it needs.
     */
    private fun begin(context: Context) {
        wantPlay = true
        state = state.copy(start = PlayStart.STARTING)
        main.postDelayed(giveUp, ANSWER_MS)
        val live = controller
        if (live != null) live.transportControls.play()
        else { openApp(context); main.postDelayed(press, APP_OPEN_MS) }
    }

    /** No song came in time: the page says what is missing. */
    private fun refused() {
        settle()
        if (state.track != null) return
        Log.i(TAG, "YouTube Music did not start; session ${if (controller == null) "not live" else "live but empty"}")
        state = state.copy(start = PlayStart.REFUSED)
    }

    /** A headset-style Play press, sent only to YouTube Music's own media-button receiver. */
    private fun pressPlay() {
        val app = context ?: return
        val intent = Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(targetPackage)
        val receiver = app.packageManager.queryBroadcastReceivers(intent, 0).firstOrNull()?.activityInfo ?: return
        intent.component = ComponentName(receiver.packageName, receiver.name)
        for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            app.sendBroadcast(Intent(intent).putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(action, KeyEvent.KEYCODE_MEDIA_PLAY)))
        }
    }

    /** Playing, or the page has gone: nothing left to ask for. */
    private fun settle() {
        main.removeCallbacks(giveUp)
        main.removeCallbacks(press)
        wantPlay = false
    }

    private fun openApp(context: Context) = open(context, context.packageManager.getLaunchIntentForPackage(targetPackage))

    private fun open(context: Context, intent: Intent?) {
        if (intent == null) return
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { Log.w(TAG, "could not open ${intent.action}", it) }
    }

    /** The one button of each setup step: install the app, play, or open it again once Play went unanswered. Access has no button: Wear OS has no screen for it. */
    override fun openMusic(context: Context) {
        when (SetupStep.of(state.status != SourceStatus.NOT_INSTALLED, state.status != SourceStatus.NO_PERMISSION, state.track != null)) {
            SetupStep.INSTALL -> open(context, MusicLinks.playStore(context, targetPackage))
            SetupStep.ACCESS -> Unit
            SetupStep.OPEN -> when (state.start) {
                PlayStart.IDLE -> begin(context)
                PlayStart.STARTING -> Unit
                PlayStart.REFUSED -> openApp(context)
            }
            SetupStep.READY -> openApp(context)
        }
    }

    private fun installed(context: Context): Boolean = try {
        context.packageManager.getApplicationInfo(targetPackage, 0).enabled
    } catch (_: PackageManager.NameNotFoundException) { false }

    companion object {
        private const val TAG = "bunnyOS.music"
        /** A cold YouTube Music needs a few seconds to open and load its last queue. */
        private const val ANSWER_MS = 8000L
        /** Time for the app to come to the front before the Play press. */
        private const val APP_OPEN_MS = 2500L
        const val YT_MUSIC = "com.google.android.apps.youtube.music"

        fun listenerComponent(context: Context) = ComponentName(context, MusicListenerService::class.java)

        fun accessGranted(context: Context): Boolean =
            context.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(listenerComponent(context))

        fun installed(context: Context, pkg: String = YT_MUSIC): Boolean = try {
            context.packageManager.getApplicationInfo(pkg, 0).enabled
        } catch (_: PackageManager.NameNotFoundException) { false }
    }
}
