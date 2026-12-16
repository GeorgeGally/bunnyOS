package com.bunnyos.talk

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** The vertical swipes of the Talk page: up on the grille opens old messages, down on the list closes it. */
internal object InboxSwipe {
    /** A swipe has to get there quickly; slower than this and the finger is holding to talk. */
    const val OPEN_WITHIN_MS = 700L
    /** Up to this far off straight still counts as vertical (sideways over vertical). */
    private const val SLANT = .75f

    /** [dx], [dy] are the finger's travel since it went down (dy < 0 is up), [ms] the time it took. */
    fun opens(dx: Float, dy: Float, ms: Long, threshold: Float): Boolean =
        ms <= OPEN_WITHIN_MS && -dy >= threshold && abs(dx) <= -dy * SLANT

    fun closes(dx: Float, dy: Float, threshold: Float): Boolean =
        dy >= threshold && abs(dx) <= dy * SLANT
}

/** How long ago, as the smallest numeral that says it: 4m, 3h, 2d. */
internal fun agoLabel(now: Long, created: Long): String {
    if (created <= 0L) return ""
    val min = ((now - created) / 60_000L).coerceAtLeast(0L)
    return when {
        min < 1 -> "now"
        min < 60 -> "${min}m"
        min < 60 * 24 -> "${min / 60}h"
        else -> "${min / (60 * 24)}d"
    }
}

/** A short tap on the grille never records: recording needs the finger to stay down. */
internal object TalkTap {
    const val HOLD_MS = 220L

    enum class Action { START_UNREAD, PAUSE, RESUME, NOTHING }

    /** One tap is the whole player: start the unread queue, pause it, resume it. */
    fun onTap(playing: Boolean, paused: Boolean, hasUnread: Boolean): Action = when {
        playing && paused -> Action.RESUME
        playing -> Action.PAUSE
        hasUnread -> Action.START_UNREAD
        else -> Action.NOTHING
    }
}

/** The back-to-back playback list and its skip and receipt rules. */
internal object TalkQueue {
    /** Every unheard family note, oldest first. */
    fun unread(notes: List<TalkNote>): List<TalkNote> =
        notes.filter { it.sender != "child" && !it.listened }.sortedWith(compareBy({ it.created }, { it.id }))

    /** [id] itself, then every newer family note, oldest first. */
    fun from(notes: List<TalkNote>, id: String): List<TalkNote> {
        val start = notes.firstOrNull { it.id == id } ?: return emptyList()
        val newer = notes.filter { it.id != id && it.sender != "child" && it.created >= start.created }
            .sortedWith(compareBy({ it.created }, { it.id }))
        return listOf(start) + newer
    }

    /** The index after moving [delta] from [index]; null past the end, and the first note restarts instead of going before it. */
    fun step(size: Int, index: Int, delta: Int): Int? {
        val i = index + delta
        return when {
            i >= size -> null
            i < 0 -> 0
            else -> i
        }
    }

    /** Played to the end, or past 70 %, is heard; the receipt to the parent is sent exactly then. */
    fun heard(positionMs: Int, durationMs: Int, ended: Boolean): Boolean =
        ended || (durationMs > 0 && positionMs.toLong() * 100 > durationMs.toLong() * 70)

    /** Swipe left is the next note, right the one before; 0 when the finger has not gone far or flat enough. */
    fun skip(dx: Float, dy: Float, threshold: Float): Int = when {
        abs(dy) > abs(dx) * .75f -> 0
        dx <= -threshold -> 1
        dx >= threshold -> -1
        else -> 0
    }

    /** Audio is kept for the newest [KEEP] notes and anything unheard. */
    const val KEEP = 20
    fun audioToKeep(notes: List<TalkNote>): Set<String> =
        (notes.sortedByDescending { it.created }.take(KEEP).map { it.id } +
            notes.filter { it.sender != "child" && !it.listened }.map { it.id }).toSet()
}

/** The note a tap plays: the oldest one from the family that has not been listened to. */
internal fun oldestUnread(notes: List<TalkNote>): TalkNote? =
    notes.filter { it.sender != "child" && !it.listened }.minByOrNull { it.created }

/** When the watch asks the server for notes while the Talk page is on show. */
internal object TalkSync {
    const val POLL_MS = 30_000L
}

/** The bubble peeking over the bottom edge of the disc when any message exists. */
internal object InboxPeek {
    /** Bubble diameter and how far its centre sits below the disc edge, as fractions of the disc. */
    const val SIZE = .28f
    const val CENTRE_BELOW_EDGE = .009f
    const val HOP = .035f
    const val HOP_EVERY_MS = 5000L
    const val HOP_MS = 900L

    fun visible(ui: TalkUi): Boolean =
        ui.mode == TalkMode.HOME && ui.hasNotes && !ui.recording && ui.sentAgo < 0f && ui.failed == 0 && !ui.ambient && ui.progress < 0f

    /** Two small decaying hops over [progress] 0..1; 0 outside the range. */
    fun lift(progress: Float): Float =
        if (progress <= 0f || progress >= 1f) 0f else abs(sin(progress * 2f * PI.toFloat())) * (1f - progress)
}

/** How long ago, in words a child can read: just now, 5 minutes ago, 1 hour ago, yesterday, 2 days ago. */
internal fun agoWords(now: Long, created: Long): String {
    if (created <= 0L) return ""
    val min = ((now - created) / 60_000L).coerceAtLeast(0L)
    fun unit(n: Long, word: String) = "$n $word${if (n == 1L) "" else "s"} ago"
    return when {
        min < 1 -> "just now"
        min < 60 -> unit(min, "minute")
        min < 60 * 24 -> unit(min / 60, "hour")
        min < 60 * 48 -> "yesterday"
        else -> unit(min / (60 * 24), "day")
    }
}

/** A note's length as a whole number of seconds, never less than 1. */
internal fun noteSeconds(durationMs: Int): Int = ((durationMs + 500) / 1000).coerceAtLeast(1)

/** The pairing code's two rows of numerals sit close: the gap between them is this fraction of a digit's height. */
internal object CodeLayout {
    const val GAP = .15f
    /** Distance between the centres of the two rows for digits [digitHeight] tall. */
    fun pitch(digitHeight: Float): Float = digitHeight * (1f + GAP)
}
