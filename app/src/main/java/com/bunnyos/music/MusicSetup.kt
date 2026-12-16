package com.bunnyos.music

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings

/** What the YouTube Music remote still needs before it can show now-playing. */
enum class SetupStep {
    /** YouTube Music is not on the watch. */
    INSTALL,
    /** bunnyOS has no notification access, so it cannot see the app's media session. */
    ACCESS,
    /** Everything is switched on, but YouTube Music has no session yet. */
    OPEN,
    /** A session is live: show the remote. */
    READY;

    companion object {
        /** The first missing step, in the order the person has to do them. */
        fun of(installed: Boolean, accessGranted: Boolean, sessionActive: Boolean): SetupStep = when {
            !installed -> INSTALL
            !accessGranted -> ACCESS
            !sessionActive -> OPEN
            else -> READY
        }
    }
}

/** Where the music page gets its songs. */
enum class MusicMode(val key: String, val label: String) {
    DEMO("demo", "Demo tunes"),
    MINE("mine", "My music"),
    YOUTUBE("youtube", "YouTube Music");

    /** The mode the "switch" text moves to: demo, my music, YouTube, round again. */
    fun next(): MusicMode = entries[(ordinal + 1) % entries.size]

    companion object {
        fun fromKey(key: String?): MusicMode? = entries.firstOrNull { it.key == key }

        /**
         * The mode to start in: the last one picked, otherwise the person's own songs when there
         * are any, then YouTube Music when it is on the watch, then the demo tunes.
         */
        fun initial(saved: String?, hasSongs: Boolean, youtubeInstalled: Boolean): MusicMode =
            fromKey(saved) ?: when {
                hasSongs -> MINE
                youtubeInstalled -> YOUTUBE
                else -> DEMO
            }
    }
}

/** Intents for the one-tap setup buttons. Both resolve only when the watch has the screen. */
object MusicLinks {
    /** The Play Store listing for [pkg] on the watch. */
    fun playStore(context: Context, pkg: String): Intent? =
        listOf("market://details?id=$pkg", "https://play.google.com/store/apps/details?id=$pkg")
            .map { Intent(Intent.ACTION_VIEW, Uri.parse(it)).addCategory(Intent.CATEGORY_BROWSABLE) }
            .firstOrNull { it.resolveActivity(context.packageManager) != null }

    /** bunnyOS's own row in Notification access, else the list, else the watch's Settings home (some watches have no such screen). */
    fun notificationAccess(context: Context): Intent? {
        val pm = context.packageManager
        return listOf(
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, YouTubeMusicSource.listenerComponent(context).flattenToString()),
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
            Intent(Settings.ACTION_SETTINGS),
        ).firstOrNull { it.resolveActivity(pm) != null }
    }
}
