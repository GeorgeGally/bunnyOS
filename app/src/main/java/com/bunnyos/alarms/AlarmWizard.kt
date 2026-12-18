package com.bunnyos.alarms

import java.time.DayOfWeek
import java.util.UUID

internal enum class AlarmStep { NEW, TIME, SOUND, REPEAT, DAYS, SAVED, LIST, DELETE }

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
 * Where the alarm screens are, and the alarm being made: New alarm, Time, Sound, Repeat, one question
 * each, then the saved message and the list. Changing a saved alarm walks the same steps with its
 * answers filled in. Nothing here touches storage: the screen saves [draft], then calls [saved].
 */
internal data class AlarmWizard(val step: AlarmStep, val draft: Alarm, val editing: Boolean = false) {
    /** Which of the [DOTS] progress dots is lit; null away from the steps. */
    val dot: Int? get() = when (step) {
        AlarmStep.NEW -> if (editing) null else 0
        AlarmStep.TIME -> 1
        AlarmStep.SOUND -> 2
        AlarmStep.REPEAT, AlarmStep.DAYS -> 3
        AlarmStep.SAVED, AlarmStep.LIST, AlarmStep.DELETE -> null
    }

    /** Halfway through an alarm, so the crown and swipes must not wander off to another face. */
    val busy: Boolean get() = step != AlarmStep.LIST && (step != AlarmStep.NEW || editing)

    /** The step after this one. The last question has none: it ends by saving. */
    fun next(): AlarmWizard = when (step) {
        AlarmStep.NEW -> copy(step = AlarmStep.TIME)
        AlarmStep.TIME -> copy(step = AlarmStep.SOUND)
        AlarmStep.SOUND -> copy(step = AlarmStep.REPEAT)
        AlarmStep.SAVED -> copy(step = AlarmStep.LIST)
        else -> this
    }

    /** One step back, keeping every answer; null leaves the alarms. */
    fun back(): AlarmWizard? = when (step) {
        AlarmStep.NEW -> if (editing) list() else null
        AlarmStep.TIME -> copy(step = AlarmStep.NEW)
        AlarmStep.SOUND -> copy(step = AlarmStep.TIME)
        AlarmStep.REPEAT -> copy(step = AlarmStep.SOUND)
        AlarmStep.DAYS -> copy(step = AlarmStep.REPEAT)
        AlarmStep.SAVED -> list()
        AlarmStep.DELETE -> copy(step = AlarmStep.NEW)
        AlarmStep.LIST -> fresh()
    }

    fun turnHour(by: Int) = copy(draft = draft.copy(hour = (draft.hour + by).mod(24)))
    fun turnMinute(by: Int) = copy(draft = draft.copy(minute = (draft.minute + by).mod(60)))
    fun choose(sound: AlarmSound) = copy(draft = draft.copy(sound = sound))
    fun choose(repeat: AlarmRepeat) = copy(draft = draft.copy(days = repeat.days))
    fun toggle(day: DayOfWeek) = copy(draft = draft.copy(days = if (day in draft.days) draft.days - day else draft.days + day))

    fun pickDays() = copy(step = AlarmStep.DAYS)
    fun askDelete() = if (editing) copy(step = AlarmStep.DELETE) else this
    fun saved() = copy(step = AlarmStep.SAVED)
    fun list() = fresh().copy(step = AlarmStep.LIST)

    /** Plain values for the saved instance state. */
    fun pack(): List<Any> = listOf(step.name, editing, draft.id, draft.hour, draft.minute, draft.sound.name,
        draft.days.sumOf { 1 shl it.ordinal })

    companion object {
        const val DOTS = 4

        fun fresh() = AlarmWizard(AlarmStep.NEW, Alarm(UUID.randomUUID().toString()))

        /** Opens a saved alarm. Saving it again switches it on and ends any snooze. */
        fun edit(alarm: Alarm) = AlarmWizard(AlarmStep.NEW, alarm.copy(enabled = true, snoozedUntil = 0), editing = true)

        fun unpack(v: List<Any>) = AlarmWizard(AlarmStep.valueOf(v[0] as String),
            Alarm(v[2] as String, v[3] as Int, v[4] as Int, AlarmSound.valueOf(v[5] as String),
                DayOfWeek.entries.filter { (v[6] as Int) and (1 shl it.ordinal) != 0 }.toSet()), v[1] as Boolean)
    }
}
