package com.bunnyos

import android.accessibilityservice.AccessibilityService
import android.view.KeyEvent
import com.bunnyos.charging.ChargingPolicy
import com.bunnyos.charging.ChargingTrigger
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
    override fun onServiceConnected() {
        super.onServiceConnected()
        ChargingTrigger.attach(this, accessibility = true)
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        ChargingTrigger.detach(this)
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Backstop: Google's screen came up (e.g. the power broadcast was missed), so cover it.
        if (ChargingPolicy.isGoogleChargingScreen(event?.packageName, event?.className)) {
            ChargingTrigger.launch(this, "window")
        }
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
