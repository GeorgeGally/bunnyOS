package com.bunnyos.face

import android.app.NotificationManager
import org.junit.Assert.assertEquals
import org.junit.Test

class SpeakingClockTest {
    @Test fun aTapIsSpokenUnderDoNotDisturbButNotInTotalSilenceOrWhenMuted() {
        fun heard(filter: Int, volume: Int = 10) = SpeakingClock.canBeHeard(filter, volume)
        assertEquals(true, heard(NotificationManager.INTERRUPTION_FILTER_ALL))
        assertEquals(true, heard(NotificationManager.INTERRUPTION_FILTER_PRIORITY)) // the watch's Do Not Disturb
        assertEquals(true, heard(NotificationManager.INTERRUPTION_FILTER_ALARMS))
        assertEquals(true, heard(NotificationManager.INTERRUPTION_FILTER_UNKNOWN))
        assertEquals(false, heard(NotificationManager.INTERRUPTION_FILTER_NONE))
        assertEquals(false, heard(NotificationManager.INTERRUPTION_FILTER_ALL, volume = 0))
    }

    @Test fun onlyADeliberateTapSpeaksAndOnlyItsFailureIsTold() {
        fun meant(downAt: Long = 10_000, upAt: Long = downAt + 80, travel: Float = 2f, taken: Boolean = false,
                  shownAt: Long = 0, faceAt: Long = 0, awakeAt: Long = 0) =
            ClockTap.meant(downAt, upAt, travel, slop = 8f, takenByOther = taken, shownAt = shownAt, faceAt = faceAt, awakeAt = awakeAt)
        assertEquals(true, meant())
        assertEquals(false, meant(travel = 20f))             // the end of a swipe
        assertEquals(false, meant(taken = true))             // the pager took the finger
        assertEquals(false, meant(upAt = 10_000 + 600))      // a resting palm, or a hold
        assertEquals(false, meant(awakeAt = 9_700))          // the touch that woke the screen
        assertEquals(false, meant(shownAt = 9_800))          // the page had only just arrived
        assertEquals(false, meant(faceAt = 9_900))           // a face just slid in
        assertEquals(true, ClockTap.tell(failedAt = 5_000, tappedAt = 4_000, now = 6_000))
        assertEquals(false, ClockTap.tell(failedAt = 5_000, tappedAt = 0, now = 6_000))        // no tap asked
        assertEquals(false, ClockTap.tell(failedAt = 3_000, tappedAt = 4_000, now = 6_000))    // from before this tap
        assertEquals(false, ClockTap.tell(failedAt = 5_000, tappedAt = 4_000, now = 40_000))   // long past
    }
}
