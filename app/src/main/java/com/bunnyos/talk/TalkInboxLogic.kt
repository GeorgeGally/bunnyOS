package com.bunnyos.talk

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.cos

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

    /** At [HOLD_MS]: a finger still within [slop] of where it landed is talking; further off, it is on its way somewhere. */
    fun talks(dx: Float, dy: Float, slop: Float) = hypot(dx, dy) <= slop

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

    /** What the child has sent, newest first. */
    fun own(notes: List<TalkNote>): List<TalkNote> =
        notes.filter { it.sender == "child" }.sortedByDescending { it.created }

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

    /** Audio is kept for the newest [KEEP] notes, the child's own newest [KEEP] and anything unheard. */
    const val KEEP = 20
    fun audioToKeep(notes: List<TalkNote>): Set<String> =
        (notes.sortedByDescending { it.created }.take(KEEP).map { it.id } +
            own(notes).take(KEEP).map { it.id } +
            notes.filter { it.sender != "child" && !it.listened }.map { it.id }).toSet()
}

/** The note a tap plays: the oldest one from the family that has not been listened to. */
internal fun oldestUnread(notes: List<TalkNote>): TalkNote? =
    notes.filter { it.sender != "child" && !it.listened }.minByOrNull { it.created }

/** When the watch asks the server for notes while the Talk page is on show. */
internal object TalkSync {
    const val POLL_MS = 30_000L
}

/** The light under the grille opens the messages when any message exists; an unsent note never takes its place. */
internal object InboxPeek {
    /** How far the light's centre sits below the disc centre, as a fraction of the disc: clear of the talk button. */
    const val CENTRE_DROP = .40f

    fun visible(ui: TalkUi): Boolean = ui.hasNotes && idle(ui)

    private fun idle(ui: TalkUi) =
        ui.mode == TalkMode.HOME && !ui.recording && ui.sentAgo < 0f && !ui.ambient && ui.progress < 0f
}

/**
 * The walkie's two lights, like a real walkie-talkie's: the big one at the bottom flashes green while a note from Mum or
 * Dad waits to be heard, and is dark otherwise; the one at the top is there only when the walkie is offline, and is red.
 */
internal object TalkLed {
    enum class State { OFF, NEW }

    fun state(ui: TalkUi): State = if (ui.mode == TalkMode.HOME && !ui.ambient && MessageGlow.lit(ui)) State.NEW else State.OFF

    /** The top light: red when the walkie cannot reach anyone (notes wait then); connected, there is no top light at all. */
    fun offline(ui: TalkUi): Boolean = ui.mode == TalkMode.HOME && !ui.ambient && !ui.online
}

/** The message light breathes while a family note is unplayed and goes calm once the last one has been heard. */
internal object MessageGlow {
    /** Seconds from calm to brightest and back: a flash a second, like a walkie's message light. */
    const val PERIOD = 1.1f

    fun lit(ui: TalkUi): Boolean = ui.unreadCount > 0

    /**
     * 0..1 through the flash at [t] seconds: a blink, not a breath, so it holds full and holds dark with quick ramps between.
     * 0 when nothing is new or motion is [reduced], which still leaves the light lit.
     */
    fun pulse(ui: TalkUi, t: Float, reduced: Boolean): Float =
        if (reduced || !lit(ui)) 0f else (.5f - 1.5f * cos(2f * PI.toFloat() * t / PERIOD)).coerceIn(0f, 1f)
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
