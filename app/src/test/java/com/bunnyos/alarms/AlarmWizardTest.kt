package com.bunnyos.alarms

import java.time.DayOfWeek
import org.junit.Assert.*
import org.junit.Test

class AlarmWizardTest {
    private val saved = Alarm("a", 6, 45, AlarmSound.ROBOT, AlarmRepeat.WEEKENDS.days, enabled = false, snoozedUntil = 99)

    @Test fun aNewAlarmAsksOneThingAtATimeThenShowsTheList() {
        var w = AlarmWizard.fresh()
        val steps = mutableListOf(w.step to w.dot)
        repeat(3) { w = w.next(); steps += w.step to w.dot }
        assertEquals(listOf(AlarmStep.NEW to 0, AlarmStep.TIME to 1, AlarmStep.SOUND to 2, AlarmStep.REPEAT to 3), steps)
        assertEquals("the last question ends by saving", w, w.next())
        w = w.saved()
        assertEquals(AlarmStep.SAVED, w.step)
        assertNull(w.dot)
        assertEquals(AlarmStep.LIST, w.next().step)
    }

    @Test fun backWalksTheStepsInReverseAndKeepsTheAnswers() {
        var w: AlarmWizard? = AlarmWizard.fresh().next().turnHour(2).next().choose(AlarmSound.TRUMPET).next()
            .choose(AlarmRepeat.SCHOOL_DAYS).pickDays()
        val answers = w!!.draft
        for (step in listOf(AlarmStep.REPEAT, AlarmStep.SOUND, AlarmStep.TIME, AlarmStep.NEW)) {
            w = w!!.back()
            assertEquals(step, w!!.step)
            assertEquals(answers, w.draft)
        }
        assertNull("back from New alarm leaves", w!!.back())
    }

    @Test fun backFromTheListOffersANewAlarm() {
        val w = AlarmWizard.edit(saved).list().back()!!
        assertEquals(AlarmStep.NEW, w.step)
        assertFalse(w.editing)
        assertNotEquals("a", w.draft.id)
    }

    @Test fun editingOpensTheSameStepsFilledInAndSwitchesTheAlarmOn() {
        val w = AlarmWizard.edit(saved)
        assertEquals(saved.copy(enabled = true, snoozedUntil = 0), w.draft)
        assertEquals(AlarmStep.TIME, w.next().step)
        assertEquals(AlarmStep.LIST, w.back()!!.step)
    }

    @Test fun onlyASavedAlarmCanBeDeletedAndBackCancels() {
        assertEquals(AlarmStep.NEW, AlarmWizard.fresh().askDelete().step)
        val asking = AlarmWizard.edit(saved).askDelete()
        assertEquals(AlarmStep.DELETE, asking.step)
        assertEquals(AlarmWizard.edit(saved), asking.back())
    }

    @Test fun timeWrapsRoundBothWays() {
        val w = AlarmWizard.fresh()
        assertEquals(23, w.turnHour(-8).draft.hour)
        assertEquals(0, w.turnHour(17).draft.hour)
        assertEquals(59, w.turnMinute(-1).draft.minute)
        assertEquals("minutes never move the hour", 7, w.turnMinute(-1).draft.hour)
    }

    @Test fun pickedDaysThatMatchAReadyMadeAnswerAreThatAnswer() {
        val w = AlarmWizard.fresh().pickDays().toggle(DayOfWeek.SUNDAY).toggle(DayOfWeek.SATURDAY)
        assertEquals(AlarmRepeat.WEEKENDS, AlarmRepeat.of(w.draft.days))
        assertNull(AlarmRepeat.of(w.toggle(DayOfWeek.SUNDAY).draft.days))
    }

    @Test fun onlyTheNewScreenAndTheListLetTheCrownMoveOn() {
        val fresh = AlarmWizard.fresh()
        assertFalse(fresh.busy)
        assertFalse(fresh.list().busy)
        for (w in listOf(fresh.next(), fresh.next().next(), fresh.pickDays(), fresh.saved(), AlarmWizard.edit(saved))) assertTrue(w.busy)
    }

    @Test fun survivesBeingPackedAway() {
        val w = AlarmWizard.edit(saved).next().next()
        assertEquals(w, AlarmWizard.unpack(w.pack()))
    }
}
