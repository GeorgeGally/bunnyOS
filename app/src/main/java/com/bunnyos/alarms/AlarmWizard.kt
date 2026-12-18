package com.bunnyos.alarms

import java.time.DayOfWeek
import java.util.UUID

internal enum class AlarmStep { LIST, TIME, SOUND, REPEAT, DAYS, SAVED, EDIT, DELETE }

/** The ready-made answers to "when does it repeat?"; anything else is picked day by day. */
internal enum class AlarmRepeat(val label: String, val days: Set<DayOfWeek>) {
    ONCE("Just once", emptySet()),
    EVERY_DAY("Every day", DayOfWeek.entries.toSet()),
    SCHOOL_DAYS("School days", DayOfWeek.entries.take(5).toSet()),
    WEEKENDS("Weekends", setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY));

    companion object {
        fun of(days: Set<DayOfWeek>): AlarmRepeat? = entries.firstOrNull { it.days == days }
    }
}

/**
 * Where the alarm screens are, and the alarm being made. The alarms open on the list. A new alarm asks
 * Time, Sound and Repeat, one each, then shows it is set and returns to the list. A saved alarm opens
 * on its own page, where each answer is changed by itself. Nothing here touches storage: the screen
 * saves [draft] when [saves] says so, then calls [saved].
 */
internal data class AlarmWizard(
    val step: AlarmStep, val draft: Alarm,
    /** The saved alarm being changed, as it was when it was opened; null while making a new one. */
    val original: Alarm? = null,
    /** On Repeat, the "Pick days" answer is showing. */
    val custom: Boolean = false,
) {
    val editing: Boolean get() = original != null

    /** Which of the [DOTS] progress dots is lit; null away from the questions of a new alarm. */
    val dot: Int? get() = if (editing) null else when (step) {
        AlarmStep.TIME -> 0
        AlarmStep.SOUND -> 1
        AlarmStep.REPEAT, AlarmStep.DAYS -> 2
        else -> null
    }

    /** Away from the list, so the crown and swipes must not wander off to another face. */
    val busy: Boolean get() = step != AlarmStep.LIST

    /** The button of this step saves the alarm: the last question of a new one, any question of a saved one. */
    val saves: Boolean get() = when (step) {
        AlarmStep.TIME, AlarmStep.SOUND -> editing
        AlarmStep.REPEAT -> !custom
        AlarmStep.DAYS -> true
        else -> false
    }

    /** The step after this one. A step that [saves] has none. */
    fun next(): AlarmWizard = when {
        step == AlarmStep.SAVED -> list()
        step == AlarmStep.REPEAT && custom -> copy(step = AlarmStep.DAYS)
        saves -> this
        step == AlarmStep.TIME -> copy(step = AlarmStep.SOUND)
        step == AlarmStep.SOUND -> copy(step = AlarmStep.REPEAT, custom = AlarmRepeat.of(draft.days) == null)
        else -> this
    }

    /** One step back; null leaves the alarms. A new alarm keeps its answers, a saved one forgets the unsaved change. */
    fun back(): AlarmWizard? = when (step) {
        AlarmStep.LIST -> null
        AlarmStep.TIME -> original?.let(::edit) ?: list()
        AlarmStep.SOUND -> original?.let(::edit) ?: copy(step = AlarmStep.TIME)
        AlarmStep.REPEAT -> original?.let(::edit) ?: copy(step = AlarmStep.SOUND)
        AlarmStep.DAYS -> copy(step = AlarmStep.REPEAT)
        AlarmStep.SAVED, AlarmStep.EDIT -> list()
        AlarmStep.DELETE -> copy(step = AlarmStep.EDIT)
    }

    fun turnHour(by: Int) = copy(draft = draft.copy(hour = (draft.hour + by).mod(24)))
    fun turnMinute(by: Int) = copy(draft = draft.copy(minute = (draft.minute + by).mod(60)))

    /** A tap on a minute arrow: on to the next five minutes that way, so half past is six taps and not thirty. */
    fun hopMinute(dir: Int) = turnMinute(if (dir > 0) 5 - draft.minute % 5 else -((draft.minute + 4) % 5 + 1))

    fun choose(sound: AlarmSound) = copy(draft = draft.copy(sound = sound))
    fun choose(repeat: AlarmRepeat) = copy(draft = draft.copy(days = repeat.days), custom = false)
    fun toggle(day: DayOfWeek) = copy(draft = draft.copy(days = if (day in draft.days) draft.days - day else draft.days + day))

    /** The sounds side by side: one along ([by] +1 or -1), or null at either end. */
    fun turnSound(by: Int): AlarmWizard? = AlarmSound.entries.getOrNull(draft.sound.ordinal + by)?.let(::choose)

    /** Which Repeat answer is showing: the ready-made ones in order, then "Pick days". */
    val repeatPage: Int get() = if (custom) AlarmRepeat.entries.size else AlarmRepeat.of(draft.days)?.ordinal ?: AlarmRepeat.entries.size

    /** The Repeat answers side by side; "Pick days" keeps the days it arrives with as a start. Null at either end. */
    fun turnRepeat(by: Int): AlarmWizard? = when (val to = repeatPage + by) {
        in AlarmRepeat.entries.indices -> choose(AlarmRepeat.entries[to])
        AlarmRepeat.entries.size -> copy(custom = true)
        else -> null
    }

    /** Opens one question of a saved alarm from its own page. */
    fun ask(question: AlarmStep): AlarmWizard = if (!editing || step != AlarmStep.EDIT) this else when (question) {
        AlarmStep.TIME, AlarmStep.SOUND -> copy(step = question)
        AlarmStep.REPEAT -> copy(step = question, custom = AlarmRepeat.of(draft.days) == null)
        else -> this
    }

    fun askDelete() = if (editing) copy(step = AlarmStep.DELETE) else this
    fun saved() = copy(step = AlarmStep.SAVED)
    fun list() = fresh().copy(step = AlarmStep.LIST)

    /** Plain values for the saved instance state. */
    fun pack(): List<Any> = listOf(step.name, custom, editing) + draft.plain() + (original?.plain() ?: emptyList())

    companion object {
        const val DOTS = 3

        /** A new alarm, at its first question. */
        fun fresh() = AlarmWizard(AlarmStep.TIME, Alarm(UUID.randomUUID().toString()))

        /** Opens a saved alarm on its own page. Saving it again switches it on and ends any snooze. */
        fun edit(alarm: Alarm) = alarm.copy(enabled = true, snoozedUntil = 0).let { AlarmWizard(AlarmStep.EDIT, it, original = it) }

        fun unpack(v: List<Any>) = AlarmWizard(AlarmStep.valueOf(v[0] as String), alarm(v, 3),
            if (v[2] as Boolean) alarm(v, 3 + PLAIN) else null, v[1] as Boolean)

        private const val PLAIN = 5
        private fun Alarm.plain(): List<Any> = listOf(id, hour, minute, sound.name, days.sumOf { 1 shl it.ordinal })
        private fun alarm(v: List<Any>, at: Int) = Alarm(v[at] as String, v[at + 1] as Int, v[at + 2] as Int,
            AlarmSound.valueOf(v[at + 3] as String), DayOfWeek.entries.filter { (v[at + 4] as Int) and (1 shl it.ordinal) != 0 }.toSet())
    }
}
