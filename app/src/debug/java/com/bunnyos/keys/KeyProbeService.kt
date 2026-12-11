package com.bunnyos.keys

import android.accessibilityservice.AccessibilityService
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * Debug-only key probe (never in release builds, off until enabled by hand with adb).
 * Logs every hardware key the accessibility filter sees and consumes nothing, ever.
 */
class KeyProbeService : AccessibilityService() {
    override fun onServiceConnected() {
        Log.i(TAG, "connected flags=${serviceInfo.flags} caps=${serviceInfo.capabilities}")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    override fun onKeyEvent(event: KeyEvent): Boolean {
        Log.i(TAG, "key ${KeyEvent.keyCodeToString(event.keyCode)} action=${event.action} repeat=${event.repeatCount} held=${event.eventTime - event.downTime}ms longpress=${event.isLongPress}")
        return false
    }

    private companion object {
        const val TAG = "bunnyOS.keys"
    }
}
