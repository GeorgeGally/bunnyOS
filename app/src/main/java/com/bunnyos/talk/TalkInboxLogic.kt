package com.bunnyos.talk

import kotlin.math.abs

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
