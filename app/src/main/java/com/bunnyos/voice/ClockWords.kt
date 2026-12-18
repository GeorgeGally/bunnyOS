package com.bunnyos.voice

/** Reads a spoken time of day: "8 pm", "half past 6 in the morning", "quarter to 8", "730", "noon". */
internal object ClockWords {
    private const val DAY = 24 * 60
    /** Before this hour the night is not over: "tomorrow" still means the morning to come. */
    private const val NIGHT_ENDS = 4 * 60

    private enum class Part { MORNING, EVENING, NIGHT }

    /**
     * The minutes of the day that [words] can mean, earliest first: one when morning or evening was said
     * or the 24-hour clock was used, two when "seven thirty" leaves it open. Null when they are no clear time.
     */
    fun parse(words: List<String>): List<Int>? {
        var part: Part? = null
        var exact: Part? = null
        var twelve: Part? = null
        val core = ArrayList<String>()
        for (w in words) when (w) {
            "am" -> exact = Part.MORNING
            "pm" -> exact = Part.EVENING
            "morning" -> part = Part.MORNING
            "afternoon", "evening" -> part = Part.EVENING
            "night", "tonight" -> part = Part.NIGHT
            "noon", "midday" -> twelve = Part.EVENING
            "midnight" -> twelve = Part.MORNING
            "oclock", "o" -> {}
            "after" -> core += "past"
            "till", "til", "until", "before" -> core += "to"
            else -> core += w
        }
        // "set the alarm to eight", "wake me up at ten minutes to eight"
        while (core.firstOrNull() == "to") core.removeAt(0)
        if (core.size > 1 && (core[1] == "minutes" || core[1] == "minute")) core.removeAt(1)
        if (twelve != null) {
            if (core.isEmpty() || core.size == 2 && core[1] in RELATIVE) core += "12" else if (core != listOf("12")) return null
        }
        val said = twelve ?: exact ?: part
        return when {
            core.size == 1 -> {
                val n = core[0].toIntOrNull() ?: return null
                if (core[0].length >= 3) at(n / 100, said, n % 100) else at(n, said, 0)
            }
            core.size == 2 && core[0] == "half" -> at(core[1].toIntOrNull(), said, 30)
            core.size == 2 -> at(core[0].toIntOrNull(), said, core[1].toIntOrNull())
            core.size == 3 && core[1] in RELATIVE -> {
                val n = when (core[0]) { "half" -> 30; "quarter" -> 15; else -> core[0].toIntOrNull() }
                at(core[2].toIntOrNull(), said, n, before = core[1] == "to")
            }
            else -> null
        }
    }

    private val RELATIVE = setOf("past", "to")

    private fun at(hour: Int?, part: Part?, minutes: Int?, before: Boolean = false): List<Int>? {
        if (hour == null || minutes == null || hour !in 0..23 || minutes !in 0..59) return null
        val hours = when {
            part == Part.MORNING -> if (hour <= 12) listOf(hour % 12) else return null
            hour == 0 -> if (part == Part.EVENING) return null else listOf(0)
            hour > 12 -> listOf(hour)
            part == Part.EVENING -> listOf(hour % 12 + 12)
            // "twelve at night" and "two at night" are after midnight, "eight at night" is not
            part == Part.NIGHT -> listOf(if (hour == 12) 0 else if (hour <= 4) hour else hour + 12)
            else -> listOf(hour % 12, hour % 12 + 12)
        }
        return hours.map { (it * 60 + if (before) -minutes else minutes).mod(DAY) }.sorted()
    }

    /** Which of [times] comes next after [now], all in minutes of the day; with [tomorrow], null when the next one is still today. */
    fun next(times: List<Int>, now: Int, tomorrow: Boolean = false): Int? =
        if (tomorrow && now >= NIGHT_ENDS) times.firstOrNull { it <= now } else times.minByOrNull { (it - now - 1).mod(DAY) }
}
