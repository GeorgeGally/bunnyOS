package com.bunnyos

import android.view.KeyEvent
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
}
