package com.bunnyos.alarms

/**
 * The finished timer's ring: it rings for up to two minutes, rests for one, then rings once more.
 * A dismissal ends it from anywhere.
 */
internal enum class TimerRing(val lastsMs: Long) {
    OFF(0L), RINGING(120_000L), WAITING(60_000L), REMINDER(120_000L);

    val audible get() = this == RINGING || this == REMINDER

    /** The state that follows when this one has lasted its time. While an alarm rings the timer keeps waiting its turn. */
    fun next(alarmRinging: Boolean): TimerRing = when (this) {
        RINGING -> WAITING
        WAITING -> if (alarmRinging) WAITING else REMINDER
        OFF, REMINDER -> OFF
    }

    /** An alarm started ringing over it. */
    fun interrupted(): TimerRing = if (this == OFF) OFF else WAITING

    companion object {
        fun begin(alarmRinging: Boolean) = if (alarmRinging) WAITING else RINGING

        private const val SOFT = .12f
        private const val FULL = .7f
        private const val RISE_MS = 15_000f

        /** The sound starts softly and grows to the alarms' loudness. */
        fun volume(elapsedMs: Long) = SOFT + (FULL - SOFT) * (elapsedMs / RISE_MS).coerceIn(0f, 1f)
    }
}
