package com.bunnyos

import android.accessibilityservice.AccessibilityService
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

internal object AccessibilityKeyPolicy {
    private const val WEAR_SYSUI = "com.google.android.wearable.sysui"
    private const val RECENTS = "com.google.android.clockwork.sysui.experiences.globallauncher.RecentsActivity"

    fun shouldConsume(keyCode: Int): Boolean = keyCode in setOf(
        KeyEvent.KEYCODE_STEM_PRIMARY,
        KeyEvent.KEYCODE_STEM_1,
        KeyEvent.KEYCODE_STEM_2,
        KeyEvent.KEYCODE_STEM_3
    )

    fun shouldReturnHome(packageName: CharSequence?, className: CharSequence?): Boolean =
        packageName == WEAR_SYSUI && className == RECENTS
}

class StemKeyAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (AccessibilityKeyPolicy.shouldReturnHome(event?.packageName, event?.className)) {
            performGlobalAction(GLOBAL_ACTION_HOME)
        }
    }

    override fun onInterrupt() = Unit

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (!AccessibilityKeyPolicy.shouldConsume(event.keyCode)) return false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            performGlobalAction(GLOBAL_ACTION_HOME)
        }
        return true
    }
}
