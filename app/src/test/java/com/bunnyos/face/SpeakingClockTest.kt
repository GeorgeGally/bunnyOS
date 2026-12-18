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
}
