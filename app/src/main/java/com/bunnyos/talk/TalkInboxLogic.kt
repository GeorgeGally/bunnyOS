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

    enum class Action { PLAY_OLDEST_UNREAD, STOP, NOTHING }

    /** A finger lifted before [HOLD_MS] was a tap; only one still down after it opens the microphone. */
    fun onTap(playing: Boolean, hasUnread: Boolean): Action = when {
        playing -> Action.STOP
        hasUnread -> Action.PLAY_OLDEST_UNREAD
        else -> Action.NOTHING
    }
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
        ui.mode == TalkMode.HOME && ui.hasNotes && !ui.recording && ui.sentAgo < 0f && ui.failed == 0 && !ui.ambient

    /** Two small decaying hops over [progress] 0..1; 0 outside the range. */
    fun lift(progress: Float): Float =
        if (progress <= 0f || progress >= 1f) 0f else abs(sin(progress * 2f * PI.toFloat())) * (1f - progress)
}
