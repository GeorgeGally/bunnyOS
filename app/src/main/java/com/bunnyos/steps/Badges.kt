package com.bunnyos.steps

import org.json.JSONObject
import java.time.LocalDate

/** The prize for one day's steps. A day below the bronze goal simply has none. */
enum class Badge(val label: String) {
    NONE("No badge"), BRONZE("Bronze"), SILVER("Silver"), GOLD("Gold");

    val next: Badge? get() = entries.getOrNull(ordinal + 1)
}

/** How many steps in a day earn each badge. A parent sets them in the family app; these are the defaults. */
internal data class StepGoals(val bronze: Int = 3000, val silver: Int = 6000, val gold: Int = 10000) {
    fun needed(badge: Badge): Int = when (badge) {
        Badge.NONE -> 0
        Badge.BRONZE -> bronze
        Badge.SILVER -> silver
        Badge.GOLD -> gold
    }

    fun badge(steps: Long): Badge = Badge.entries.last { steps >= needed(it) }

    /** How far [steps] are from the badge already held to the next one, 0..1; 1 once gold is earned. */
    fun progress(steps: Long): Float {
        val held = badge(steps)
        val next = held.next ?: return 1f
        val from = needed(held)
        return ((steps - from).toFloat() / (needed(next) - from)).coerceIn(0f, 1f)
    }

    fun encode(): String = JSONObject().put("bronze", bronze).put("silver", silver).put("gold", gold).toString()

    companion object {
        val DEFAULT = StepGoals()
        const val MIN = 500
        const val MAX = 50000

        /** Three goals in range, each above the one before; anything else is refused. */
        fun clean(bronze: Int, silver: Int, gold: Int): StepGoals? =
            if (bronze in MIN..MAX && gold in MIN..MAX && bronze < silver && silver < gold) StepGoals(bronze, silver, gold) else null

        /** The family server's answer, or the copy kept on the watch. Null when it is not a usable set of goals. */
        fun parse(raw: String?): StepGoals? = runCatching {
            val j = JSONObject(raw ?: return null)
            fun whole(key: String): Int {
                val n = j.getDouble(key)
                require(n == Math.floor(n) && n in MIN.toDouble()..MAX.toDouble())
                return n.toInt()
            }
            clean(whole("bronze"), whole("silver"), whole("gold"))
        }.getOrNull()
    }
}

/** The best badge each day has earned. Days without one are not listed. */
typealias BadgeHistory = Map<LocalDate, Badge>

/**
 * Adds what the recorded steps earn under [goals]. A badge is never taken back: a day keeps its best one
 * when the steps history forgets the day, and when a parent later raises the goals.
 */
internal fun BadgeHistory.withSteps(history: StepHistory, goals: StepGoals): BadgeHistory {
    var out = this
    for ((day, sample) in history) {
        val now = goals.badge(sample.count)
        if (now > (out[day] ?: Badge.NONE)) out = out + (day to now)
    }
    return out
}

/** How many days have earned at least each badge. */
data class BadgeTally(val bronze: Int = 0, val silver: Int = 0, val gold: Int = 0) {
    /** Days with [badge] or better. */
    fun days(badge: Badge): Int = when (badge) {
        Badge.NONE -> 0
        Badge.BRONZE -> bronze
        Badge.SILVER -> silver
        Badge.GOLD -> gold
    }

    companion object {
        fun of(badges: BadgeHistory) = BadgeTally(
            badges.values.count { it >= Badge.BRONZE },
            badges.values.count { it >= Badge.SILVER },
            badges.values.count { it >= Badge.GOLD },
        )
    }
}

/** The pages of the Steps stack, top to bottom; the stack wraps round. */
internal enum class StepsView {
    TODAY, MEDALS, WEEK, MONTH;

    companion object {
        fun of(page: Int): StepsView = entries[page.mod(entries.size)]
    }
}

/**
 * One day of the medal page. [progress] is only set for today: how far along to the next badge.
 * [steps] is null for a day the watch has no count for.
 */
internal data class PrizeDay(val date: LocalDate, val badge: Badge, val today: Boolean, val progress: Float?, val steps: Long?)

/** Today and the six days before it, oldest first. */
internal fun prizeRow(badges: BadgeHistory, history: StepHistory, goals: StepGoals, today: LocalDate): List<PrizeDay> =
    List(7) { i ->
        val date = today.minusDays((6 - i).toLong())
        val isToday = i == 6
        PrizeDay(date, badges[date] ?: Badge.NONE, isToday,
            if (isToday) goals.progress(history[date]?.count ?: 0L) else null, history[date]?.count)
    }

/** How the earned badges are written down: one line per day, "badge/2026-12-19" to "GOLD". */
internal object BadgeKeep {
    private const val PREFIX = "badge/"

    /** Reads the badges back out of everything stored; anything that is not a badge line is skipped. */
    fun load(all: Map<String, *>): BadgeHistory = all.mapNotNull { (key, value) ->
        if (!key.startsWith(PREFIX) || value !is String) return@mapNotNull null
        val day = runCatching { LocalDate.parse(key.removePrefix(PREFIX)) }.getOrNull() ?: return@mapNotNull null
        val badge = Badge.entries.find { it.name == value }?.takeIf { it != Badge.NONE } ?: return@mapNotNull null
        day to badge
    }.toMap()

    /** The lines to write so that what is stored for [before] becomes [after]. */
    fun changes(before: BadgeHistory, after: BadgeHistory): Map<String, String> =
        after.filter { (day, badge) -> before[day] != badge }.entries.associate { (day, badge) -> "$PREFIX$day" to badge.name }
}
