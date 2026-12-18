package com.bunnyos.face

/** The speaking clock's words: 12-hour time as a radio announcer reads it. */
object TimeWords {
    private val ONES = arrayOf(
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
        "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen",
    )
    private val TENS = arrayOf("", "", "twenty", "thirty", "forty", "fifty")

    /** 0..59 in words: "seven", "fifteen", "twenty-five", "forty". */
    fun number(n: Int): String {
        require(n in 0..59)
        if (n < 20) return ONES[n]
        val t = TENS[n / 10]
        return if (n % 10 == 0) t else "$t-${ONES[n % 10]}"
    }

    /** Hour and minute: "twelve twenty-five", "three o'clock", "nine oh five". */
    fun time(hour24: Int, minute: Int): String {
        val h = if (hour24 % 12 == 0) 12 else hour24 % 12
        val m = when {
            minute == 0 -> "o'clock"
            minute < 10 -> "oh ${number(minute)}"
            else -> number(minute)
        }
        return "${number(h)} $m"
    }

    /** "8 PM", "7:30 AM". */
    fun short(hour24: Int, minute: Int): String {
        val h = if (hour24 % 12 == 0) 12 else hour24 % 12
        val m = if (minute == 0) "" else ":" + minute.toString().padStart(2, '0')
        return "$h$m ${if (hour24 < 12) "AM" else "PM"}"
    }

    /** The full announcement for a time whose seconds are a multiple of five. */
    fun announcement(hour24: Int, minute: Int, second: Int): String {
        val sec = if (second == 0) "precisely" else "and ${number(second)} seconds"
        return "When you hear the signal, it will be ${time(hour24, minute)}, $sec."
    }

    /**
     * When the signal sounds: the first whole five seconds at least [speechMs] after [nowMs],
     * both in wall-clock milliseconds.
     */
    fun signalAt(nowMs: Long, speechMs: Long): Long {
        val earliest = nowMs + speechMs
        return (earliest + 4_999L) / 5_000L * 5_000L
    }

    /** The same time as puffy digits for the silent display: "12:25:35". */
    fun digits(hour24: Int, minute: Int, second: Int): String {
        val h = if (hour24 % 12 == 0) 12 else hour24 % 12
        return "$h:" + minute.toString().padStart(2, '0') + ":" + second.toString().padStart(2, '0')
    }
}
