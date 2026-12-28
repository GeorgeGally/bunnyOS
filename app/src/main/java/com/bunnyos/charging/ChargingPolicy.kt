package com.bunnyos.charging

import android.media.AudioAttributes
import android.media.AudioManager
import android.view.WindowManager
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin

/** Pure decisions for the charging screen, kept free of Android so they can be tested directly. */
internal object ChargingPolicy {
    const val GOOGLE_PACKAGE = "com.google.android.wearable.sysui"
    const val GOOGLE_CHARGING =
        "com.google.android.clockwork.sysui.experiences.charging.ui.composable.ChargingComposeActivity"

    /**
     * How bright the clock is drawn: [window] is the screen brightness the window asks for (negative
     * means the watch's own setting), the rest scale the colours of the time and the small text.
     */
    enum class Glow(val window: Float, val time: Float, val detail: Float) {
        /** Untouched on the charger: the dimmest the window can ask for. */
        NIGHT(0.01f, .62f, .36f),

        /** After a tap: the same clock, easy to read. */
        LIT(-1f, 1f, .75f),
    }

    /** How long the clock stays lit after the last tap. */
    const val LIT_MILLIS = 10_000L

    fun glow(awake: Boolean, tapped: Boolean): Glow = if (awake && tapped) Glow.LIT else Glow.NIGHT

    /**
     * The charging window's flags with the screen [awake] or off. With the screen off a tap has to wake the watch,
     * which only the watch's own charging screen under this window can do, so the window lets every touch through
     * to it then; awake, it takes them again. Turning the screen on is for the plug-in alone: left on, every later
     * change to the window would turn the screen straight back on as it went off.
     */
    fun windowFlags(flags: Int, awake: Boolean): Int {
        val kept = flags and WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON.inv()
        return if (awake) kept and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv() else kept or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
    }

    /** How often the clock, battery and drift are redrawn. A once-a-second tick would be wasted work. */
    const val REDRAW_MILLIS = 1000L
    const val DOZE_REDRAW_MILLIS = 60_000L

    /** Breathing is drawn at this period only; the sleeping Friend does not need smooth motion. */
    const val BREATH_FRAME_MILLIS = 240L

    fun isGoogleChargingScreen(packageName: CharSequence?, className: CharSequence?): Boolean =
        packageName == GOOGLE_PACKAGE && className == GOOGLE_CHARGING

    /** After a ring ends, wait this long before covering the screen again. */
    const val AFTER_RING_MILLIS = 3000L

    /** Going to bunnyOS from the charging screen: the longest ours stays up waiting for bunnyOS to be drawn. */
    const val LEAVE_COVER_MILLIS = 3000L
    /** After bunnyOS's first frame, a moment for it to reach the screen before ours goes. */
    const val AFTER_DRAWN_MILLIS = 120L

    /**
     * Shown for the whole charge, except after the wearer leaves it (see [stillLeft]) and while
     * something is ringing: the window lies above every app, so it would hide the alarm or call.
     */
    fun shouldShow(plugged: Boolean, dismissedThisCharge: Boolean, ringing: Boolean): Boolean =
        plugged && !dismissedThisCharge && !ringing

    enum class Moment { PLUGGED, UNPLUGGED, SCREEN_OFF, GOOGLE_SCREEN, OTHER }

    /**
     * Leaving lasts only while the watch is in use. A minute after the screen goes off Google starts its
     * own charging screen again, so if leaving lasted the whole charge, the next look would show Google's.
     */
    fun stillLeft(left: Boolean, moment: Moment): Boolean = left && moment == Moment.OTHER

    /**
     * The app started again during a charge (an update, or the system restarting it). Leaving carries over only while
     * bunnyOS itself is on screen: otherwise Google's charging screen is, and its coming up was missed while the app was
     * gone. With the watch set to stay awake on the charger the screen never goes off either, so nothing else would
     * bring ours back for the rest of the charge.
     */
    fun leftAfterRestart(left: Boolean, bunnyInFront: Boolean): Boolean = left && bunnyInFront

    /** How long after starting again to look: bunnyOS, if it was in use, is back on screen by then. */
    const val RESTART_LOOK_MILLIS = 2000L

    /** Alarms, timers, Find, incoming calls and calls in progress; not music, speech or message chimes. */
    fun isRinging(activeUsages: Collection<Int>, audioMode: Int): Boolean =
        audioMode != AudioManager.MODE_NORMAL || activeUsages.any {
            it == AudioAttributes.USAGE_ALARM || it == AudioAttributes.USAGE_NOTIFICATION_RINGTONE ||
                it == AudioAttributes.USAGE_VOICE_COMMUNICATION
        }

    /** Slow wander of the whole layout so no pixel stays lit; each axis returns -1..1. */
    fun drift(seconds: Double): Pair<Float, Float> = Pair(
        (sin(seconds * 2 * PI / 173.0) * .6 + sin(seconds * 2 * PI / 61.0) * .4).toFloat(),
        (sin(seconds * 2 * PI / 131.0 + 1.3) * .6 + sin(seconds * 2 * PI / 47.0) * .4).toFloat(),
    )

    /** Breathing as a scale: about four seconds a breath, three percent either side. */
    fun breath(seconds: Double): Float = 1f + .03f * sin(seconds * 2 * PI / 4.2).toFloat()

    /** Where a star sits and how big it is, as fractions of the dial's width. */
    class Star(val x: Float, val y: Float, val size: Float)

    /**
     * One star for every ten percent, lit from the horizon up towards the moon. Each stays inside the
     * round dial with the drift added, and clear of the moon and the words.
     */
    val STARS = listOf(
        Star(.12f, .50f, .020f), Star(.88f, .50f, .017f), Star(.17f, .36f, .016f), Star(.84f, .34f, .022f),
        Star(.30f, .31f, .019f), Star(.70f, .30f, .015f), Star(.25f, .19f, .023f), Star(.73f, .18f, .019f),
        Star(.37f, .12f, .015f), Star(.64f, .115f, .018f),
    )

    fun starsLit(percent: Int): Int = percent.coerceIn(0, 100) * STARS.size / 100


    /** A star's brightness, 0.44..1, each on its own slow rhythm. */
    fun twinkle(star: Int, seconds: Double): Float = .72f + .28f * sin(seconds * 2 * PI / (5 + star % 4) + star * 1.7).toFloat()

    /** The snore: no letter, then z, zZ, zZZ, one step a second. */
    fun snores(seconds: Long): Int = (seconds % 4).toInt()

    fun hourText(hour: Int, is24: Boolean): String = when {
        is24 -> "%02d".format(Locale.ROOT, hour)
        else -> (if (hour % 12 == 0) 12 else hour % 12).toString()
    }

    fun minuteText(minute: Int): String = "%02d".format(Locale.ROOT, minute)

    fun meridiem(hour: Int, is24: Boolean): String? = if (is24) null else if (hour < 12) "AM" else "PM"

    fun dateText(date: LocalDate, locale: Locale): String =
        "${date.dayOfWeek.getDisplayName(TextStyle.SHORT, locale)} ${date.dayOfMonth} ${date.month.getDisplayName(TextStyle.SHORT, locale)}"

    /** The alarm line is shown only when it can ring within a day, so it never nags about next week. */
    fun alarmText(trigger: Long, now: Instant, zone: ZoneId, is24: Boolean): String? {
        if (trigger <= now.toEpochMilli() || trigger - now.toEpochMilli() > 24 * 3_600_000L) return null
        val at = Instant.ofEpochMilli(trigger).atZone(zone)
        val minutes = minuteText(at.minute)
        return if (is24) "${hourText(at.hour, true)}:$minutes" else "${hourText(at.hour, false)}:$minutes ${meridiem(at.hour, false)}"
    }

    /** Scales a colour channelwise; used to keep every lit pixel dim. */
    fun dim(argb: Int, level: Float): Int {
        val k = level.coerceIn(0f, 1f)
        val r = ((argb shr 16 and 0xff) * k).toInt()
        val g = ((argb shr 8 and 0xff) * k).toInt()
        val b = ((argb and 0xff) * k).toInt()
        return 0xff shl 24 or (r shl 16) or (g shl 8) or b
    }
}

/**
 * Leaving the charging screen for bunnyOS (the crown went home, or the wearer tapped out). Google's charging screen waits
 * under ours and bunnyOS takes a moment to be drawn, so ours goes only once bunnyOS has drawn a frame (and
 * [ChargingPolicy.AFTER_DRAWN_MILLIS] more), or after [ChargingPolicy.LEAVE_COVER_MILLIS] at most. Times are uptime ms.
 */
internal class LeaveCover {
    private var since: Long? = null
    private var drawnAt: Long? = null
    val leaving: Boolean get() = since != null

    fun start(now: Long) { if (since == null) { since = now; drawnAt = null } }

    fun drawn(now: Long) { if (since != null && drawnAt == null) drawnAt = now }

    /** How long ours stays up from [now], or null when not leaving. */
    fun waitFrom(now: Long): Long? {
        val start = since ?: return null
        val until = drawnAt?.let { it + ChargingPolicy.AFTER_DRAWN_MILLIS } ?: (start + ChargingPolicy.LEAVE_COVER_MILLIS)
        return maxOf(0L, minOf(until, start + ChargingPolicy.LEAVE_COVER_MILLIS) - now)
    }

    fun done() { since = null; drawnAt = null }
}
