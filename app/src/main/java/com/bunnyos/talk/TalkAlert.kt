package com.bunnyos.talk

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.net.Uri
import com.bunnyos.MainActivity
import com.bunnyos.R

/** How loud a new walkie message may be right now. */
internal enum class AlertLevel { CHIME, QUIET, SILENT }

internal object TalkAlertPolicy {
    const val NIGHT_START = 20
    const val NIGHT_END = 7
    fun isNight(hour: Int) = hour >= NIGHT_START || hour < NIGHT_END
    /** [filter] is NotificationManager.getCurrentInterruptionFilter(): 1 all, 2 priority, 3 none, 4 alarms. */
    fun level(hour: Int, filter: Int): AlertLevel = when {
        filter == 3 || filter == 4 || filter == 2 -> AlertLevel.SILENT
        isNight(hour) -> AlertLevel.QUIET
        else -> AlertLevel.CHIME
    }
}

internal object TalkAlert {
    private const val CHIME = "bunnytalk-chime-v2"
    private const val QUIET = "bunnytalk-quiet-v2"
    val chimeVibration = longArrayOf(0, 90, 110, 140)
    val quietVibration = longArrayOf(0, 70)

    private fun channels(manager: NotificationManager, context: Context) {
        val sound = Uri.parse("${ContentResolver.SCHEME_ANDROID_RESOURCE}://${context.packageName}/${R.raw.walkie_chime}")
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        manager.createNotificationChannel(NotificationChannel(CHIME, "Walkie messages", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(sound, attrs); enableVibration(true); vibrationPattern = chimeVibration
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE; setShowBadge(true)
        })
        manager.createNotificationChannel(NotificationChannel(QUIET, "Walkie messages (night)", NotificationManager.IMPORTANCE_DEFAULT).apply {
            setSound(null, null); enableVibration(true); vibrationPattern = quietVibration
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        })
    }

    /** Posts the walkie notification for note [id]: [text] says who it is from, and [fullScreen] wakes a sleeping watch. */
    fun post(context: Context, id: String, hour: Int, text: String = "New message", fullScreen: PendingIntent? = null) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val level = TalkAlertPolicy.level(hour, manager.currentInterruptionFilter)
        channels(manager, context)
        // a tap goes straight to the voice message, playing
        val intent = Intent(context, MainActivity::class.java).setAction(MainActivity.OPEN_BUNNYTALK).putExtra(MainActivity.EXTRA_PLAY, true)
        val action = PendingIntent.getActivity(context, id.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val channel = if (level == AlertLevel.CHIME) CHIME else QUIET
        val b = Notification.Builder(context, channel).setSmallIcon(R.drawable.walkie_icon)
            .setContentTitle("Walkie").setContentText(text).setContentIntent(action)
            .setAutoCancel(true).setLocalOnly(true).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setCategory(Notification.CATEGORY_MESSAGE).setOnlyAlertOnce(true).setTimeoutAfter(6 * 3600_000L)
        if (fullScreen != null) b.setFullScreenIntent(fullScreen, true)
        manager.notify("bunnytalk", id.hashCode(), b.build())
    }
    fun cancel(context: Context, id: String) {
        context.getSystemService(NotificationManager::class.java).cancel("bunnytalk", id.hashCode())
    }
}
