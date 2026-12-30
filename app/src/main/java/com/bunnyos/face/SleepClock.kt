package com.bunnyos.face

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.wear.ongoing.OngoingActivity
import com.bunnyos.MainActivity
import com.bunnyos.R

/**
 * Keeps bunnyOS on screen while the watch sleeps. About a minute into always-on, Wear OS sends an app to the back and
 * shows the system's own face, unless the app has an Ongoing Activity: this is that, a silent notification that is there
 * only while bunnyOS is in front. Without permission to notify nothing is shown, and the watch goes back to its face.
 */
internal object SleepClock {
    private const val TAG = "bunnyOS.sleep"
    private const val CHANNEL = "in_front"
    private const val ID = 7301

    fun hold(context: Context) {
        val app = context.applicationContext
        val manager = app.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) { Log.i(TAG, "may not notify: the watch goes back to its own face when it sleeps"); return }
        runCatching {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "bunnyOS is open", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
            val touch = PendingIntent.getActivity(app, ID, MainActivity.backInFront(app, nextPage = false), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val notice = NotificationCompat.Builder(app, CHANNEL)
                .setSmallIcon(R.drawable.alarm_icon).setContentTitle("bunnyOS").setContentIntent(touch)
                .setOngoing(true).setSilent(true).setLocalOnly(true).setCategory(Notification.CATEGORY_STATUS)
            OngoingActivity.Builder(app, ID, notice).setStaticIcon(R.drawable.alarm_icon).setTouchIntent(touch).build().apply(app)
            manager.notify(ID, notice.build())
        }.onFailure { Log.w(TAG, "could not hold the screen", it) }
    }

    fun letGo(context: Context) { context.getSystemService(NotificationManager::class.java).cancel(ID) }
}
