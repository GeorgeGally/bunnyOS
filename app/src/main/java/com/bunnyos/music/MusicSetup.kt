package com.bunnyos.music

import android.content.Context
import android.content.Intent
import android.net.Uri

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

        /**
         * What the page may say when it comes to the front, whatever it said before. An installed,
         * allowed app with no live session is READY, never "get the app".
         */
        fun status(installed: Boolean, accessGranted: Boolean): SourceStatus = when {
            !installed -> SourceStatus.NOT_INSTALLED
            !accessGranted -> SourceStatus.NO_PERMISSION
            else -> SourceStatus.READY
        }
    }
}

/** The words on the YouTube screen when it is set up but no song is live. No button while it is starting. */
data class IdleWords(val title: String, val line: String = "", val button: String = "") {
    companion object {
        fun youtube(start: PlayStart): IdleWords = when (start) {
            PlayStart.IDLE -> IdleWords("Nothing playing", button = "Play")
            PlayStart.STARTING -> IdleWords("Starting")
            PlayStart.REFUSED -> IdleWords("Can't play yet", "Needs sign-in and Music Premium", "Open app")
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
         * are any, then YouTube Music when it is on the watch, then the demo tunes. Demo tunes picked
         * earlier give way to real songs.
         */
        fun initial(saved: String?, hasSongs: Boolean, youtubeInstalled: Boolean): MusicMode =
            fromKey(saved)?.takeUnless { it == DEMO && hasSongs } ?: when {
                hasSongs -> MINE
                youtubeInstalled -> YOUTUBE
                else -> DEMO
            }
    }
}

/** Intent for the one-tap install button. */
object MusicLinks {
    /** The Play Store listing for [pkg] on the watch. */
    fun playStore(context: Context, pkg: String): Intent? =
        listOf("market://details?id=$pkg", "https://play.google.com/store/apps/details?id=$pkg")
            .map { Intent(Intent.ACTION_VIEW, Uri.parse(it)).addCategory(Intent.CATEGORY_BROWSABLE) }
            .firstOrNull { it.resolveActivity(context.packageManager) != null }
}
