package com.bunnyos.keys

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import com.bunnyos.MainActivity

/**
 * Debug-only prototype, off until enabled by hand with adb; see docs/design/hardware-keys.md.
 *
 * Makes a short side-button press mean "next app" without filtering a single key: the system
 * keeps every key (so a long press always reaches the power menu), and when its short-press
 * action opens the Recents screen this service sends bunnyOS to the next app instead.
 * It never asks for key events, so it cannot swallow anything.
 */
class SideButtonService : AccessibilityService() {
    private var lastAt = 0L

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        if (event.packageName != WEAR_SYSUI || event.className != RECENTS) return
        val now = SystemClock.uptimeMillis()
        // pressed over anything else, the button stays the watch's own, so nothing gets locked away
        if (now - MainActivity.lastInFrontAt > JUST_LEFT_MS) return
        if (now - lastAt < DEBOUNCE_MS) return
        lastAt = now
        Log.i(TAG, "recents opened by the side button: next app")
        startActivity(
            Intent(this, MainActivity::class.java)
                .putExtra("nextapp", true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        )
    }

    override fun onInterrupt() = Unit

    private companion object {
        const val TAG = "bunnyOS.keys"
        const val WEAR_SYSUI = "com.google.android.wearable.sysui"
        const val RECENTS = "com.google.android.clockwork.sysui.experiences.globallauncher.RecentsActivity"
        const val DEBOUNCE_MS = 400L
        const val JUST_LEFT_MS = 1500L
    }
}
