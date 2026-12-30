package com.bunnyos.face

/**
 * Whether a tap on the analog clock was meant: only then does the clock speak. A touch the pager or a
 * face swipe took, one that slid, a brush that came while the screen was only just waking, or one that
 * landed as a page or face was still settling is not a request to hear the time.
 */
internal object ClockTap {
    /** Nothing that has only just appeared or woken is tapped on purpose. */
    const val SETTLE_MS = 700L
    /** A tap is short; longer is a hold (it chooses the face) or a resting palm. */
    const val LONGEST_MS = 400L
    /** The notice about a tap that could not be answered is only for that tap, said straight after it. */
    const val NOTICE_MS = 15_000L

    /** All times on one clock, in milliseconds. [travel] is how far the finger went, against [slop]. */
    fun meant(
        downAt: Long, upAt: Long, travel: Float, slop: Float, takenByOther: Boolean,
        shownAt: Long, faceAt: Long, awakeAt: Long,
    ): Boolean =
        !takenByOther && travel <= slop && upAt - downAt <= LONGEST_MS &&
            downAt - maxOf(shownAt, faceAt, awakeAt) >= SETTLE_MS

    /** Whether a failure is to be told now: from a meant tap on the clock on screen, and fresh. */
    fun tell(failedAt: Long, tappedAt: Long, now: Long): Boolean =
        tappedAt > 0L && failedAt >= tappedAt && now - failedAt <= NOTICE_MS
}
