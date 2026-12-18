package com.bunnyos.alarms

import java.time.DayOfWeek
import org.junit.Assert.*
import org.junit.Test

class AlarmWizardTest {
    private val saved = Alarm("a", 6, 45, AlarmSound.ROBOT, AlarmRepeat.WEEKENDS.days, enabled = false, snoozedUntil = 99)
    private val opened = saved.copy(enabled = true, snoozedUntil = 0)

    @Test fun theAlarmsOpenOnTheListAndBackFromItLeaves() {
        val home = AlarmWizard.fresh().list()
        assertEquals(AlarmStep.LIST, home.step)
        assertFalse(home.busy)
        assertNull(home.dot)
        assertNull(home.back())
    }

    @Test fun aNewAlarmAsksOneThingAtATimeAndSavesOnTheLast() {
        var w = AlarmWizard.fresh()
        val steps = mutableListOf(Triple(w.step, w.dot, w.saves))
        repeat(2) { w = w.next(); steps += Triple(w.step, w.dot, w.saves) }
        assertEquals(listOf(Triple(AlarmStep.TIME, 0, false), Triple(AlarmStep.SOUND, 1, false), Triple(AlarmStep.REPEAT, 2, true)), steps)
        assertEquals("the last question ends by saving", w, w.next())
        w = w.saved()
        assertEquals(AlarmStep.SAVED, w.step)
        assertNull(w.dot)
        assertEquals(AlarmStep.LIST, w.next().step)
        assertEquals(AlarmStep.LIST, w.back()!!.step)
    }

    @Test fun backWalksANewAlarmInReverseAndKeepsTheAnswers() {
        var w: AlarmWizard? = AlarmWizard.fresh().turnHour(2).next().choose(AlarmSound.TRUMPET).next()
            .choose(AlarmRepeat.SCHOOL_DAYS).turnRepeat(2)!!.next()
        assertEquals(AlarmStep.DAYS, w!!.step)
        val answers = w.draft
        for (step in listOf(AlarmStep.REPEAT, AlarmStep.SOUND, AlarmStep.TIME)) {
            w = w!!.back()
            assertEquals(step, w!!.step)
            assertEquals(answers, w.draft)
        }
        assertEquals("back from the first question gives the alarm up", AlarmStep.LIST, w!!.back()!!.step)
    }

    @Test fun aSavedAlarmOpensOnItsOwnPageSwitchedOn() {
        val w = AlarmWizard.edit(saved)
        assertEquals(AlarmStep.EDIT, w.step)
        assertEquals(opened, w.draft)
        assertTrue(w.editing && w.busy)
        assertNull(w.dot)
        assertEquals(AlarmStep.LIST, w.back()!!.step)
    }

    @Test fun eachAnswerOfASavedAlarmIsChangedByItselfAndSavesAtOnce() {
        val page = AlarmWizard.edit(saved)
        for (question in listOf(AlarmStep.TIME, AlarmStep.SOUND, AlarmStep.REPEAT)) {
            val asked = page.ask(question)
            assertEquals(question, asked.step)
            assertTrue("$question saves", asked.saves)
            assertNull("no step dots while changing one answer", asked.dot)
            assertEquals(asked, asked.next())
        }
        val fresh = AlarmWizard.fresh()
        assertEquals("only a saved alarm has a page of its own", fresh, fresh.ask(AlarmStep.SOUND))
    }

    @Test fun backFromAChangeForgetsIt() {
        val changed = AlarmWizard.edit(saved).ask(AlarmStep.TIME).turnHour(3).turnMinute(10)
        assertNotEquals(opened, changed.draft)
        assertEquals(AlarmWizard.edit(saved), changed.back())
        assertEquals(AlarmWizard.edit(saved), AlarmWizard.edit(saved).ask(AlarmStep.SOUND).choose(AlarmSound.BUNNY).back())
    }

    @Test fun onlyASavedAlarmCanBeDeletedAndBackCancels() {
        assertEquals(AlarmStep.TIME, AlarmWizard.fresh().askDelete().step)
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

    @Test fun aTapOnAMinuteArrowHopsToTheNextFive() {
        fun from(minute: Int, dir: Int) = AlarmWizard.fresh().turnMinute(minute).hopMinute(dir).draft.minute
        assertEquals(5, from(0, 1))
        assertEquals(55, from(0, -1))
        assertEquals(15, from(12, 1))
        assertEquals(10, from(12, -1))
        assertEquals(0, from(58, 1))
        assertEquals(55, from(58, -1))
        var w = AlarmWizard.fresh()
        repeat(6) { w = w.hopMinute(1) }
        assertEquals("half past is six taps", 30, w.draft.minute)
        assertEquals(7, w.draft.hour)
    }

    @Test fun theSoundsTurnOneAtATimeAndStopAtTheEnds() {
        var w = AlarmWizard.fresh()
        assertEquals(AlarmSound.entries.first(), w.draft.sound)
        assertNull(w.turnSound(-1))
        val seen = mutableListOf(w.draft.sound)
        while (true) { w = w.turnSound(1) ?: break; seen += w.draft.sound }
        assertEquals(AlarmSound.entries, seen)
        assertEquals(AlarmSound.entries[AlarmSound.entries.size - 2], w.turnSound(-1)!!.draft.sound)
    }

    @Test fun repeatTurnsThroughTheReadyMadeAnswersToPickDays() {
        var w = AlarmWizard.fresh().next().next()
        assertEquals(AlarmStep.REPEAT, w.step)
        assertEquals(0, w.repeatPage)
        assertNull(w.turnRepeat(-1))
        for (repeat in AlarmRepeat.entries.drop(1)) {
            w = w.turnRepeat(1)!!
            assertEquals(repeat.days, w.draft.days)
            assertTrue(w.saves)
        }
        w = w.turnRepeat(1)!!
        assertTrue("Pick days", w.custom)
        assertEquals(AlarmRepeat.entries.size, w.repeatPage)
        assertEquals("the days it arrived with are the start", AlarmRepeat.entries.last().days, w.draft.days)
        assertNull(w.turnRepeat(1))
        assertFalse("Pick days opens the days, it does not save", w.saves)
        val days = w.next()
        assertEquals(AlarmStep.DAYS, days.step)
        assertTrue(days.saves)
        assertEquals(2, days.dot)
        assertEquals(w, days.back())
        assertFalse(w.turnRepeat(-1)!!.custom)
    }

    @Test fun repeatOpensOnPickDaysForDaysThatAreNoReadyMadeAnswer() {
        val odd = saved.copy(days = setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY))
        assertTrue(AlarmWizard.edit(odd).ask(AlarmStep.REPEAT).custom)
        assertFalse(AlarmWizard.edit(saved).ask(AlarmStep.REPEAT).custom)
        assertTrue(AlarmWizard(AlarmStep.SOUND, odd).next().custom)
    }

    @Test fun pickedDaysThatMatchAReadyMadeAnswerAreThatAnswer() {
        val w = AlarmWizard.fresh().toggle(DayOfWeek.SUNDAY).toggle(DayOfWeek.SATURDAY)
        assertEquals(AlarmRepeat.WEEKENDS, AlarmRepeat.of(w.draft.days))
        assertNull(AlarmRepeat.of(w.toggle(DayOfWeek.SUNDAY).draft.days))
    }

    @Test fun onlyTheListLetsTheCrownMoveOn() {
        val fresh = AlarmWizard.fresh()
        assertFalse(fresh.list().busy)
        for (w in listOf(fresh, fresh.next(), fresh.next().next(), fresh.saved(), AlarmWizard.edit(saved), AlarmWizard.edit(saved).askDelete())) assertTrue(w.busy)
    }

    @Test fun survivesBeingPackedAway() {
        for (w in listOf(AlarmWizard.fresh().list(), AlarmWizard.fresh().next().next().turnRepeat(4)!!,
            AlarmWizard.edit(saved).ask(AlarmStep.TIME).turnHour(5), AlarmWizard.edit(saved).askDelete())) {
            assertEquals(w, AlarmWizard.unpack(w.pack()))
        }
    }
}
