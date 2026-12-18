package com.bunnyos.face

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import com.bunnyos.alarms.TimerRingService

/**
 * Stopwatch and timer state for the clock app. Times are anchored to `elapsedRealtime`, so both
 * keep running while you scroll away, switch app or the screen sleeps; the timer's finish is an
 * exact alarm, so it rings even when the watch is dimmed.
 */
object Chrono {
    /** Time source; review renders swap in a simulated clock. */
    var clock: () -> Long = { SystemClock.elapsedRealtime() }
    /** Review renders turn the real alarm off. */
    var alarms = true

    // ---- stopwatch
    var swRunning = false; private set
    private var swStartedAt = 0L
    private var swBanked = 0L
    val laps = ArrayList<Long>()

    fun stopwatchMs(now: Long = clock()) = swBanked + if (swRunning) now - swStartedAt else 0L

    /** Minutes and seconds of a stopwatch time, MM:SS; the minutes go on past an hour. */
    fun minSec(ms: Long) = (ms / 60_000L).toString().padStart(2, '0') + ":" + (ms / 1000L % 60L).toString().padStart(2, '0')

    /** The milliseconds left over, always three digits. */
    fun millis(ms: Long) = (ms % 1000L).toString().padStart(3, '0')

    /** At zero, with nothing under way. */
    val stopwatchIdle get() = !swRunning && swBanked == 0L && laps.isEmpty()

    fun stopwatchToggle() {
        val now = clock()
        if (swRunning) { swBanked += now - swStartedAt; swRunning = false } else { swStartedAt = now; swRunning = true }
    }

    /** Lap while running, reset while stopped. */
    fun stopwatchLapOrReset() {
        if (swRunning) laps.add(stopwatchMs()) else { swBanked = 0L; laps.clear() }
    }

    // ---- timer
    val presets = intArrayOf(1, 3, 5, 10)
    var timerMinutes = 3; private set
    var timerRunning = false; private set
    private var timerEndsAt = 0L
    private var timerPausedLeft = -1L
    /** elapsedRealtime when the timer last finished, for the finish animation; 0 = not ringing. */
    var finishedAt = 0L; private set
    /** True while the minutes are being set with the crown. */
    var editing = false

    /** A length that is not whole minutes (a spoken "ninety seconds"); 0 = use [timerMinutes]. */
    private var customMs = 0L

    fun timerTotalMs() = if (customMs > 0L) customMs else timerMinutes * 60_000L

    fun timerLeftMs(now: Long = clock()): Long = when {
        timerRunning -> (timerEndsAt - now).coerceAtLeast(0L)
        timerPausedLeft >= 0L -> timerPausedLeft
        else -> timerTotalMs()
    }

    /** Set and waiting: not running, paused or ringing. */
    val timerIdle get() = !timerRunning && finishedAt == 0L && timerLeftMs() == timerTotalMs()

    fun setMinutes(context: Context, m: Int) {
        resetTimer(context)
        customMs = 0L
        timerMinutes = m.coerceIn(1, 99)
    }

    /** Start the timer now for [seconds] (1 second to 99 minutes), replacing whatever was set; the voice uses this. */
    fun startSeconds(context: Context, seconds: Int) {
        val s = seconds.coerceIn(1, 99 * 60)
        resetTimer(context)
        timerMinutes = ((s + 59) / 60).coerceIn(1, 99)
        customMs = if (s % 60 == 0) 0L else s * 1000L
        timerToggle(context)
    }

    fun nudgeMinutes(context: Context, dir: Int) = setMinutes(context, timerMinutes + dir)

    fun timerToggle(context: Context) {
        val now = clock()
        finishedAt = 0L
        editing = false
        TimerRingService.hush(context)
        if (timerRunning) {
            timerPausedLeft = (timerEndsAt - now).coerceAtLeast(0L)
            timerRunning = false
            cancelAlarm(context)
        } else {
            val left = if (timerPausedLeft > 0L) timerPausedLeft else timerTotalMs()
            timerEndsAt = now + left
            timerPausedLeft = -1L
            timerRunning = true
            scheduleAlarm(context, timerEndsAt)
        }
    }

    fun resetTimer(context: Context) {
        timerRunning = false
        timerPausedLeft = -1L
        finishedAt = 0L
        TimerRingService.hush(context)
        cancelAlarm(context)
    }

    /** Called by the alarm (or the UI if it notices first). */
    internal fun finish(now: Long = clock()) {
        if (!timerRunning && finishedAt != 0L) return
        timerRunning = false
        timerPausedLeft = -1L
        finishedAt = now
    }

    fun dismiss() { finishedAt = 0L; customMs = 0L }

    private fun pending(context: Context) = PendingIntent.getBroadcast(
        context, 7, Intent(context, TimerDoneReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun scheduleAlarm(context: Context, at: Long) {
        if (!alarms) return
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = pending(context)
        if (am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
        else am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
    }

    private fun cancelAlarm(context: Context) {
        if (!alarms) return
        context.getSystemService(AlarmManager::class.java).cancel(pending(context))
    }
}

/** The timer's finish: hands over to the ring, which goes on until it is dismissed. */
class TimerDoneReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Chrono.finish()
        runCatching { TimerRingService.ring(context) }.onFailure { Log.e("bunnyOS.timer", "could not ring", it) }
    }
}
