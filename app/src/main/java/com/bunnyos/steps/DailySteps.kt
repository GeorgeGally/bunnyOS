package com.bunnyos.steps

/** Health Services sends a whole-day total at each timestamp, including in batched deliveries. */
internal data class DailySteps(val measuredAt: Long, val count: Long) {
    fun supersedes(previous: DailySteps?): Boolean =
        count >= 0 && (previous == null || measuredAt > previous.measuredAt ||
            (measuredAt == previous.measuredAt && count > previous.count))
}
