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
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log

/**
 * Exists only so the system lets bunnyOS read media sessions
 * ([MediaSessionManager.getActiveSessions] needs an enabled listener). Every notification is
 * ignored; nothing is read, kept or forwarded.
 */
class MusicListenerService : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) = Unit
    override fun onNotificationRemoved(sbn: StatusBarNotification?) = Unit
}

/**
 * A remote control for the official YouTube Music app: reads its media session (title, artist,
 * art, play state, queue when published) and sends the transport actions it advertises. It cannot
 * browse, search or start a song by itself; with no session the page hands off to the app.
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
        if (!installed(app)) { detach(); state = MusicState(status = SourceStatus.NOT_INSTALLED); return }
        if (!accessGranted(app)) { detach(); state = MusicState(status = SourceStatus.NO_PERMISSION); return }
        val msm = app.getSystemService(MediaSessionManager::class.java)
        manager = msm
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

    override fun stop() = detach()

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
            if (state.status == SourceStatus.READY || state.track != null) state = MusicState(status = SourceStatus.READY)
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
        val queue = c.queue.orEmpty()
        val active = ps?.activeQueueItemId ?: MediaSession.QueueItem.UNKNOWN_ID.toLong()
        val actions = ps?.actions ?: 0L
        state = MusicState(
            status = SourceStatus.READY,
            track = track,
            playing = ps?.state == PlaybackState.STATE_PLAYING || ps?.state == PlaybackState.STATE_BUFFERING,
            positionMs = ps?.position ?: 0L,
            positionAt = ps?.lastPositionUpdateTime?.takeIf { it > 0 } ?: SystemClock.elapsedRealtime(),
            speed = ps?.playbackSpeed?.takeIf { it > 0f } ?: 1f,
            queue = queue.map { q ->
                Track(q.queueId.toString(), q.description.title?.toString().orEmpty(), q.description.subtitle?.toString().orEmpty(), 0L, q.description.iconBitmap)
            },
            queueIndex = queue.indexOfFirst { it.queueId == active },
            canPrevious = actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L,
            canNext = actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L,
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

    override fun next() { controller?.transportControls?.skipToNext() }
    override fun previous() { controller?.transportControls?.skipToPrevious() }

    override fun playQueueItem(index: Int) {
        val c = controller ?: return
        val item = c.queue?.getOrNull(index) ?: return
        c.transportControls.skipToQueueItem(item.queueId)
    }

    override fun openMusic(context: Context) {
        val intent = when (state.status) {
            SourceStatus.NO_PERMISSION -> accessSettings(context)
            SourceStatus.NOT_INSTALLED -> null
            SourceStatus.READY -> context.packageManager.getLaunchIntentForPackage(targetPackage)
        } ?: return
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { Log.w(TAG, "could not open ${intent.action}", it) }
    }

    /** The notification-access screen for bunnyOS, if this watch's settings app has one. */
    private fun accessSettings(context: Context): Intent? {
        val pm = context.packageManager
        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= 30) add(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, listenerComponent(context).flattenToString())
            )
            add(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        return candidates.firstOrNull { it.resolveActivity(pm) != null }
    }

    private fun installed(context: Context): Boolean = try {
        context.packageManager.getApplicationInfo(targetPackage, 0).enabled
    } catch (_: PackageManager.NameNotFoundException) { false }

    companion object {
        private const val TAG = "bunnyOS.music"
        const val YT_MUSIC = "com.google.android.apps.youtube.music"

        fun listenerComponent(context: Context) = ComponentName(context, MusicListenerService::class.java)

        fun accessGranted(context: Context): Boolean =
            context.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(listenerComponent(context))

        fun installed(context: Context, pkg: String = YT_MUSIC): Boolean = try {
            context.packageManager.getApplicationInfo(pkg, 0).enabled
        } catch (_: PackageManager.NameNotFoundException) { false }
    }
}
