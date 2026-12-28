package com.bunnyos

import android.view.KeyEvent
import com.bunnyos.AccessibilityKeyPolicy.Press
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibilityKeyPolicyTest {
    @Test
    fun consumesAllWearStemKeys() {
        listOf(
            KeyEvent.KEYCODE_STEM_PRIMARY,
            KeyEvent.KEYCODE_STEM_1,
            KeyEvent.KEYCODE_STEM_2,
            KeyEvent.KEYCODE_STEM_3
        ).forEach { assertTrue(AccessibilityKeyPolicy.shouldConsume(it)) }
    }

    @Test
    fun leavesPowerAndRegularNavigationKeysToSystem() {
        listOf(KeyEvent.KEYCODE_POWER, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_BACK)
            .forEach { assertFalse(AccessibilityKeyPolicy.shouldConsume(it)) }
    }

    @Test
    fun aPressOverBunnyOsTurnsThePageOnceAndOverAnythingElseOnlyComesBack() {
        val long = 1_000_000L
        fun press(at: Long, left: Long, last: Long = 0) = AccessibilityKeyPolicy.press(at, left, last)
        assertEquals(Press.NEXT_PAGE, press(long, Long.MAX_VALUE))
        assertEquals("Recents has just covered it", Press.NEXT_PAGE, press(long, long - 300))
        assertEquals("something else was in front", Press.RETURN, press(long, long - 10_000))
        assertEquals("the key, then the Recents it opened", Press.IGNORE, press(long + 120, long + 20, last = long))
        assertEquals("the next press", Press.NEXT_PAGE, press(long + 600, Long.MAX_VALUE, last = long))
    }

    @Test
    fun theTopButtonOnMusicGoesBackUpToThePlayerAndNeverLeavesMusic() {
        // the captain: "when u are on music player and click the top button it should go back to the player at the top"
        assertTrue(AccessibilityKeyPolicy.backToPlayer("music"))
        assertFalse(AccessibilityKeyPolicy.backToPlayer("clock"))
        assertFalse(AccessibilityKeyPolicy.backToPlayer("friend"))
        assertFalse(AccessibilityKeyPolicy.backToPlayer(null))
        assertEquals("music", AccessibilityKeyPolicy.PLAYER_PAGE)
    }

    @Test
    fun twoPressesAtAParentsPaceAreADoubleAndAThirdStartsAgain() {
        val first = 1_000_000L
        assertEquals(1, AccessibilityKeyPolicy.pressNumber(first, 0, 0))
        assertEquals(2, AccessibilityKeyPolicy.pressNumber(first + 250, first, 1))
        // a relaxed double press, slower than the old 400 ms run, still counts (the captain: "double is settings")
        assertEquals(2, AccessibilityKeyPolicy.pressNumber(first + 500, first, 1))
        assertEquals("a third starts again", 1, AccessibilityKeyPolicy.pressNumber(first + 700, first + 500, 2))
        assertEquals("two separate presses", 1, AccessibilityKeyPolicy.pressNumber(first + 600, first, 1))
        assertEquals(Press.IGNORE, AccessibilityKeyPolicy.press(first + 250, Long.MAX_VALUE, lastPressAt = first))
    }

    @Test
    fun recognizesOnlyWearOsRecentsForHomeRecovery() {
        assertTrue(
            AccessibilityKeyPolicy.shouldReturnHome(
                "com.google.android.wearable.sysui",
                "com.google.android.clockwork.sysui.experiences.globallauncher.RecentsActivity"
            )
        )
        assertFalse(
            AccessibilityKeyPolicy.shouldReturnHome(
                "com.google.android.wearable.sysui",
                "com.google.android.clockwork.sysui.mainui.activity.SysUiActivity"
            )
        )
        assertFalse(AccessibilityKeyPolicy.shouldReturnHome("com.bunnyos", "MainActivity"))
    }

    // the watch, 2026-12-25: a press turned the page as a key, then the system opened Recents 428 ms later and it turned again
    @Test
    fun recentsAfterAPressTheKeyFilterAlreadyAnsweredOnlyCoversIt() {
        val pressedAt = 1_000_000L
        val recentsAt = pressedAt + 428
        assertEquals(Press.COVER, AccessibilityKeyPolicy.recentsOpened(recentsAt, recentsAt - 20, pressedAt, keysArrive = true))
        assertEquals(Press.COVER, AccessibilityKeyPolicy.recentsOpened(recentsAt, Long.MAX_VALUE, pressedAt, keysArrive = true))
        // with no key reaching the filter, Recents is the only sign of a press and still turns the page
        assertEquals(Press.NEXT_PAGE, AccessibilityKeyPolicy.recentsOpened(recentsAt, recentsAt - 20, pressedAt, keysArrive = false))
    }
}
