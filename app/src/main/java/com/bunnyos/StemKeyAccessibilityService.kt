package com.bunnyos

import android.accessibilityservice.AccessibilityService
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import com.bunnyos.alarms.AlarmPlaybackService
import com.bunnyos.alarms.TimerRingService
import com.bunnyos.charging.ChargingPolicy
import com.bunnyos.charging.ChargingTrigger
import com.bunnyos.find.FindRingService
import com.bunnyos.music.MusicWorld
import com.bunnyos.parent.ParentPadActivity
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

    /** What a press of the crown does. [COVER] only brings bunnyOS back over Recents, on the page it is on. */
    enum class Press { NEXT_PAGE, RETURN, IGNORE, COVER }

    /**
     * Over bunnyOS ([lastInFrontAt] is [Long.MAX_VALUE] while it is in front, then when it was left) a press turns to the
     * next page; over anything else it only comes back. One press can be seen twice, as a key and as the Recents it opened.
     */
    fun press(now: Long, lastInFrontAt: Long, lastPressAt: Long): Press = when {
        now - lastPressAt < SAME_PRESS_MS -> Press.IGNORE
        lastInFrontAt == Long.MAX_VALUE || now - lastInFrontAt < JUST_LEFT_MS -> Press.NEXT_PAGE
        else -> Press.RETURN
    }

    /**
     * The system opened Recents. While real presses reach this service ([keysArrive]) each one has already been answered
     * as a key, so Recents is only the system's own late echo of one (on the watch it ran a press's deferred single-press
     * action as the next press came, 0.4 s after this service had turned the page): it is covered, never a page more.
     * Only presses that never reach the key filter (`input keyevent`) are counted from Recents.
     */
    fun recentsOpened(now: Long, lastInFrontAt: Long, lastPressAt: Long, keysArrive: Boolean): Press =
        if (keysArrive) Press.COVER else press(now, lastInFrontAt, lastPressAt)

    /**
     * Which press of a quick run this one is: 1 alone, 2 for a double (within [DOUBLE_PRESS_MS] of the first, at a
     * parent's easy pace); a third starts again. The first always acts at once, so a single press is never slower.
     */
    fun pressNumber(now: Long, lastDownAt: Long, before: Int): Int =
        if (now - lastDownAt in 1 until DOUBLE_PRESS_MS && before == 1) 2 else 1

    /** The top button, once, over bunnyOS: always Music (straight to the player while a song plays). */
    const val PLAYER_PAGE = "music"

    /**
     * One press of the top button with [showing] in front stays on Music and only goes back up to the player, from the
     * wheel of songs or the volume arc. The captain: "when u are on music player and click the top button it should go
     * back to the player at the top".
     */
    fun backToPlayer(showing: String?): Boolean = showing == PLAYER_PAGE

    const val SAME_PRESS_MS = 400L
    /** Two presses of the top button this close are the parent's double press. The captain: "one press is music. double is settings". */
    const val DOUBLE_PRESS_MS = 550L
    /** Recents pauses bunnyOS a moment before its window is announced. */
    const val JUST_LEFT_MS = 1500L
}

class StemKeyAccessibilityService : AccessibilityService() {
    private var lastPressAt = -AccessibilityKeyPolicy.SAME_PRESS_MS
    private var lastDownAt = -AccessibilityKeyPolicy.SAME_PRESS_MS
    /** A real press has come through the key filter since this service started. */
    private var keysArrive = false
    /** Which press of a quick run the last one was ([AccessibilityKeyPolicy.pressNumber]). */
    private var run = 0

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
            ChargingTrigger.googleScreenShown()
        }
        if (AccessibilityKeyPolicy.shouldReturnHome(event?.packageName, event?.className)) recentsOpened()
    }

    private fun recentsOpened() {
        val press = AccessibilityKeyPolicy.recentsOpened(SystemClock.uptimeMillis(), MainActivity.lastInFrontAt, lastPressAt, keysArrive)
        if (press == AccessibilityKeyPolicy.Press.COVER) {
            Log.i("bunnyOS.keys", "recents opened after a press already answered: covered")
            startActivity(MainActivity.backInFront(this, nextPage = false))
        } else pressed()
    }

    /** Recents is never left up: even a press already answered brings bunnyOS back over it. */
    private fun pressed() {
        val now = SystemClock.uptimeMillis()
        val press = AccessibilityKeyPolicy.press(now, MainActivity.lastInFrontAt, lastPressAt)
        Log.i("bunnyOS.keys", "crown pressed: $press")
        if (press != AccessibilityKeyPolicy.Press.IGNORE) lastPressAt = now
        // not HOME: once Recents has stopped bunnyOS, HOME starts it again on its first page
        if (press == AccessibilityKeyPolicy.Press.RETURN) performGlobalAction(GLOBAL_ACTION_HOME)
        else startActivity(MainActivity.backInFront(this, nextPage = press == AccessibilityKeyPolicy.Press.NEXT_PAGE))
    }

    override fun onInterrupt() = Unit

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (!AccessibilityKeyPolicy.shouldConsume(event.keyCode)) return false
        keysArrive = true
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            run = AccessibilityKeyPolicy.pressNumber(event.eventTime, lastDownAt, run)
            Log.i("bunnyOS.keys", "top button down: press $run, ${event.eventTime - lastDownAt} ms after the last")
            lastDownAt = event.eventTime
            if (run == 1) pressedOnce() else pressedTwice()
        }
        return true
    }

    /** A ringing alarm, timer or lost watch is not covered. */
    private fun ringing() = AlarmPlaybackService.ringing != null || TimerRingService.state.audible || FindRingService.ringing != null

    /**
     * The top button, once: over bunnyOS, Music, straight to the player while a song plays; on Music, back up to the
     * player, never off Music (the crown's own press, a HOME, turns the page). Over anything else it only comes back to
     * bunnyOS, as before. The first of a double press goes there too; the second opens the PIN pad.
     */
    private fun pressedOnce() {
        val now = SystemClock.uptimeMillis()
        val press = AccessibilityKeyPolicy.press(now, MainActivity.lastInFrontAt, lastPressAt)
        if (press == AccessibilityKeyPolicy.Press.IGNORE) return
        lastPressAt = now
        if (press == AccessibilityKeyPolicy.Press.RETURN) { Log.i("bunnyOS.keys", "top button: back to bunnyOS"); performGlobalAction(GLOBAL_ACTION_HOME); return }
        if (ringing()) { startActivity(MainActivity.backInFront(this, nextPage = false)); return }
        val song = MusicWorld.going
        val showing = if (MainActivity.lastInFrontAt == Long.MAX_VALUE) com.bunnyos.pages.PageNav.showing else null
        val back = AccessibilityKeyPolicy.backToPlayer(showing)
        Log.i("bunnyOS.keys", "top button: music" + if (back) ", back up to the player" else if (song) ", straight to the player" else "")
        if (back) MusicWorld.toPlayer()
        // no splash: spent on arrival, so only set while a song plays or Music is already in front
        if (song || back) MusicWorld.straight = true
        startActivity(MainActivity.openPage(this, AccessibilityKeyPolicy.PLAYER_PAGE))
    }

    /** Two quick presses of the top button: the parent's way to the PIN pad, from any page. */
    private fun pressedTwice() {
        if (ringing()) return
        Log.i("bunnyOS.keys", "top button pressed twice: parent pad")
        ParentPadActivity.open(this)
    }
}
