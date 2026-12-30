package com.bunnyos.talk

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The captain: "the top blue led doesn't need to be there. it only appears as red LED when offline". */
class TalkLedTest {
    @Test fun noTopLightWhileConnected() {
        assertFalse(TalkLed.offline(TalkUi()))
        assertFalse(TalkLed.offline(TalkUi(unread = null, unreadCount = 2, hasNotes = true)))
    }

    @Test fun topLightOnlyWhenOffline() {
        assertTrue(TalkLed.offline(TalkUi(online = false)))
        assertTrue(TalkLed.offline(TalkUi(online = false, unreadCount = 1, hasNotes = true)))
    }

    /** A note that failed to send is not the same as being offline; its discard button says so instead. */
    @Test fun aFailedNoteAloneIsNotOffline() {
        assertFalse(TalkLed.offline(TalkUi(failed = 1, error = true)))
    }

    @Test fun nothingOnTheSleepingFaceOrOtherScreens() {
        assertFalse(TalkLed.offline(TalkUi(online = false, ambient = true)))
        assertFalse(TalkLed.offline(TalkUi(online = false, mode = TalkMode.INBOX)))
    }
}
