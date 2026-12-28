// Ported from codex/alarms (app/src/test/java/com/bunnyos/games/MoonshotTest.kt).
package com.bunnyos.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MoonshotTest {
    @Test
    fun generatedRoundsHaveOneCorrectChoiceAndNoRepeatedPrompts() {
        for (seed in -100..100) {
            for (level in MoonshotLevel.entries) {
                val questions = level.questions(seed)
                assertEquals(level.questionCount, questions.size)
                assertEquals(questions.size, questions.map { it.prompt }.distinct().size)
                for (question in questions) {
                    assertEquals(3, question.choices.distinct().size)
                    assertEquals(1, question.choices.count { isCorrect(question.prompt, it) })
                    assertTrue(isCorrect(question.prompt, question.answer))
                }
            }
        }
    }

    @Test
    fun sixCorrectAnswersPerLapWinAndUnlockAnExtraLapWithAFasterComputer() {
        var run = MoonshotRun(seed = 18).start()
        for (level in MoonshotLevel.entries) {
            val questions = level.questions(run.seed)
            assertEquals(level.lapCount * 6, questions.size)
            for ((index, question) in questions.withIndex()) {
                run = run.tick(200)
                val before = run.playerLaps
                val wrong = question.choices.indexOfFirst { it != question.answer }
                run = run.pick(index, wrong, question)
                assertEquals(before, run.playerLaps, 0f)
                assertEquals(1 shl wrong, run.missedChoices)

                val correct = question.choices.indexOf(question.answer)
                run = run.pick(index, correct, question)
                assertEquals(before + 1f / 6f, run.playerLaps, 0.000001f)
                assertEquals(0, run.missedChoices)
                assertEquals(run, run.pick(index, correct, question))
                assertEquals(RacePhase.RACING, run.phase)
                if (index < questions.lastIndex) assertEquals(run, run.finish())
            }
            run = run.finish()
            assertEquals(RacePhase.WON, run.phase)
            val next = run.start()
            assertEquals(RacePhase.READY, next.phase)
            if (!run.finalLevel) {
                assertTrue(next.level.computerLapMillis < run.level.computerLapMillis)
                assertEquals(run.level.lapCount + 1, next.level.lapCount)
                run = next.start()
            } else {
                assertEquals(0, next.levelIndex)
            }
        }
    }

    @Test
    fun computerKeepsMovingAndWinsWhenItsRaceTimeRunsOut() {
        val ready = MoonshotRun(seed = 5, levelIndex = 2)
        assertEquals(ready, ready.tick(1_000))
        var run = ready.start()
        assertEquals(0f, run.computerLaps, 0f)
        var previous = 0f
        while (run.phase == RacePhase.RACING) {
            run = run.tick(250)
            assertTrue(run.computerLaps >= previous)
            previous = run.computerLaps
        }
        assertEquals(RacePhase.LOST, run.phase)
        assertEquals(run.raceMillis, run.elapsedMillis)
        assertEquals(run.level.lapCount.toFloat(), run.computerLaps, 0.0001f)
        val question = run.level.questions(run.seed).first()
        assertEquals(run, run.pick(0, question.choices.indexOf(question.answer), question))
        val rematch = run.start()
        assertEquals(run.level, rematch.level)
        assertEquals(RacePhase.RACING, rematch.phase)
        assertEquals(0f, rematch.computerLaps, 0f)
    }

    @Test
    fun theComputerRaceTimeVariesBySeedButStaysNearTheLevelTime() {
        val times = (1..50).map { MoonshotRun(seed = it, levelIndex = 3).raceMillis }
        assertTrue(times.distinct().size > 40)
        val level = MoonshotLevel.FRACTIONS.computerRaceMillis
        for (time in times) assertTrue(time in (level * 0.84).toLong()..(level * 1.16).toLong())
    }

    @Test
    fun countdownShowsThreeTwoOneBeforeTheComputerMoves() {
        MoonshotWorld.debugStage("ready")
        try {
            assertTrue(moonshotControls().isEmpty())
            assertEquals(3, MoonshotWorld.countdownNumber)
            MoonshotWorld.update(1f)
            assertEquals(2, MoonshotWorld.countdownNumber)
            MoonshotWorld.update(1f)
            assertEquals(1, MoonshotWorld.countdownNumber)
            MoonshotWorld.update(0.75f)
            assertEquals(RacePhase.READY, MoonshotWorld.run.phase)
            assertEquals(0L, MoonshotWorld.run.elapsedMillis)
            assertEquals(null, MoonshotWorld.question())

            MoonshotWorld.update(0.3f)
            assertEquals(RacePhase.RACING, MoonshotWorld.run.phase)
            assertEquals(0L, MoonshotWorld.run.elapsedMillis)
            assertEquals(3, MoonshotWorld.question()?.choices?.size)
            MoonshotWorld.update(0.1f)
            assertEquals(100L, MoonshotWorld.run.elapsedMillis)

            MoonshotWorld.debugStage("won")
            MoonshotWorld.nextRound()
            assertEquals(MoonshotLevel.MULTIPLY, MoonshotWorld.run.level)
            assertTrue(moonshotControls().isEmpty())
            assertEquals(3, MoonshotWorld.countdownNumber)
            MoonshotWorld.update(3f)
            assertEquals(RacePhase.RACING, MoonshotWorld.run.phase)
            assertEquals(0L, MoonshotWorld.run.elapsedMillis)
        } finally {
            MoonshotWorld.debugStage("ready")
        }
    }

    @Test
    fun queuedAnswersKeepTheSameCruiseSpeedUntilTheLapMarker() {
        MoonshotWorld.debugStage("racing")
        try {
            val start = MoonshotWorld.playerPosition
            fun answerCorrectly() {
                val question = checkNotNull(MoonshotWorld.question())
                MoonshotWorld.pick(question.choices.indexOf(question.answer))
            }

            answerCorrectly()
            assertEquals(start, MoonshotWorld.playerPosition, 0f)
            MoonshotWorld.update(0.016f)
            assertTrue(MoonshotWorld.playerPosition in start..(start + 0.001f))
            repeat(124) { MoonshotWorld.update(0.016f) }
            val beforeSecondBoost = MoonshotWorld.playerPosition
            assertTrue(beforeSecondBoost in (start + 0.052f)..(start + 0.065f))
            MoonshotWorld.update(0.016f)
            val atCruise = MoonshotWorld.playerPosition
            val cruiseStep = atCruise - beforeSecondBoost
            answerCorrectly()
            assertEquals(RacePhase.RACING, MoonshotWorld.run.phase)
            assertEquals(3, moonshotControls().count { it.question != null })
            assertEquals(atCruise, MoonshotWorld.playerPosition, 0f)
            repeat(100) {
                val previous = MoonshotWorld.playerPosition
                MoonshotWorld.update(0.016f)
                assertEquals(cruiseStep, MoonshotWorld.playerPosition - previous, 0.000001f)
            }

            answerCorrectly()
            assertEquals(MoonshotWorld.run.level.questionCount + 1, MoonshotWorld.run.questionIndex)
            val previous = MoonshotWorld.playerPosition
            MoonshotWorld.update(0.016f)
            assertTrue(MoonshotWorld.playerPosition - previous > cruiseStep)

            val finish = MoonshotWorld.run.level.lapCount.toFloat()
            repeat(700) {
                val previous = MoonshotWorld.playerPosition
                MoonshotWorld.update(0.016f)
                assertTrue(MoonshotWorld.playerPosition in previous..finish)
            }
            assertEquals(finish, MoonshotWorld.playerPosition, 0f)
            assertEquals(RacePhase.WON, MoonshotWorld.run.phase)
            assertEquals(0f, MoonshotWorld.playerLean, 0f)
        } finally {
            MoonshotWorld.debugStage("ready")
        }
    }

    @Test
    fun onlyCorrectAnswersTriggerHopsAndQuickAnswersQueueAnother() {
        MoonshotWorld.debugStage("racing")
        try {
            val question = checkNotNull(MoonshotWorld.question())
            MoonshotWorld.pick(question.choices.indexOfFirst { it != question.answer })
            MoonshotWorld.update(MoonshotWorld.WRONG_PAUSE_SECONDS)
            assertEquals(0f, MoonshotWorld.playerHop, 0f)

            MoonshotWorld.pick(question.choices.indexOf(question.answer))
            MoonshotWorld.update(0.18f)
            assertEquals(1f, MoonshotWorld.playerHop, 0.00001f)
            val next = checkNotNull(MoonshotWorld.question())
            MoonshotWorld.pick(next.choices.indexOf(next.answer))
            assertEquals(1f, MoonshotWorld.playerHop, 0.00001f)
            MoonshotWorld.update(0.18f)
            assertEquals(0f, MoonshotWorld.playerHop, 0f)
            MoonshotWorld.update(0.18f)
            assertEquals(1f, MoonshotWorld.playerHop, 0.00001f)
            MoonshotWorld.update(0.18f)
            assertEquals(0f, MoonshotWorld.playerHop, 0f)
        } finally {
            MoonshotWorld.debugStage("ready")
        }
    }

    @Test
    fun tappingTheSameWrongAnswerWobblesItAgain() {
        MoonshotWorld.debugStage("racing")
        try {
            val question = checkNotNull(MoonshotWorld.question())
            val index = MoonshotWorld.run.questionIndex
            val wrong = question.choices.indexOfFirst { it != question.answer }
            val correct = question.choices.indexOf(question.answer)

            repeat(2) {
                MoonshotWorld.pick(wrong)
                assertEquals(1f, MoonshotWorld.wrongReactionFor(wrong), 0f)
                assertEquals(0f, MoonshotWorld.wrongReactionFor(correct), 0f)
                assertEquals(index, MoonshotWorld.run.questionIndex)
                MoonshotWorld.update(MoonshotWorld.WRONG_PAUSE_SECONDS)
                assertEquals(0f, MoonshotWorld.wrongReactionFor(wrong), 0f)
            }
        } finally {
            MoonshotWorld.debugStage("ready")
        }
    }

    @Test
    fun aWrongTapPausesTapsBrieflyThenTheRightAnswerCounts() {
        MoonshotWorld.debugStage("racing")
        try {
            val question = checkNotNull(MoonshotWorld.question())
            val index = MoonshotWorld.run.questionIndex
            val correct = question.choices.indexOf(question.answer)
            MoonshotWorld.pick(question.choices.indexOfFirst { it != question.answer })
            MoonshotWorld.pick(correct)
            assertEquals(index, MoonshotWorld.run.questionIndex)
            MoonshotWorld.update(MoonshotWorld.WRONG_PAUSE_SECONDS)
            MoonshotWorld.pick(correct)
            assertEquals(index + 1, MoonshotWorld.run.questionIndex)
        } finally {
            MoonshotWorld.debugStage("ready")
        }
    }

    private fun isCorrect(prompt: MoonshotPrompt, choice: String): Boolean = when (prompt) {
        is MoonshotPrompt.Equation -> choice.toInt() == when (prompt.sign) {
            "+" -> prompt.left + prompt.right
            "−" -> prompt.left - prompt.right
            "×" -> prompt.left * prompt.right
            else -> error("Unexpected operation: ${prompt.sign}")
        }
        is MoonshotPrompt.Shaded -> matchesFraction(choice, prompt.shaded, prompt.total)
        is MoonshotPrompt.FractionOf -> choice.toInt() * prompt.denominator == prompt.numerator * prompt.total
        is MoonshotPrompt.FractionSum -> matchesFraction(choice, prompt.left + prompt.right, prompt.denominator)
    }

    private fun matchesFraction(choice: String, numerator: Int, denominator: Int): Boolean {
        val (top, bottom) = choice.split('/').map(String::toInt)
        return top * denominator == bottom * numerator
    }

    @Test
    fun theMathsChampionSplashLeadsToTheRaceAndIsTheOnlyMathsGame() {
        assertEquals(GamesWorld.PAGES, Splash.entries.size)
        assertEquals(Splash.MATHS_CHAMPION, Splash.entries[GamesWorld.MATHS_CHAMPION])
        assertEquals(listOf("Maths Champion"), Splash.entries.map { it.title }.filter { "math" in it.lowercase() })

        MoonshotWorld.debugStage("ready")
        MoonshotWorld.leave()
        assertTrue(MoonshotWorld.atSplash)
        MoonshotWorld.begin()
        assertEquals(false, MoonshotWorld.atSplash)
        assertEquals(RacePhase.READY, MoonshotWorld.run.phase)
        MoonshotWorld.update(3f)
        assertEquals(RacePhase.RACING, MoonshotWorld.run.phase)
        MoonshotWorld.debugStage("ready")
    }

    /** The captain: "if you get it right, vibrate once, wrong longer vibrations". */
    @Test
    fun aRightAnswerBuzzesOnceShortAndAWrongOneLonger() {
        MoonshotWorld.debugStage("racing")
        try {
            val question = checkNotNull(MoonshotWorld.question())
            val wrong = question.choices.indexOfFirst { it != question.answer }
            assertEquals(Answer.WRONG, MoonshotWorld.pick(wrong))
            // taps during the pause after a wrong one are not taken, so they do not buzz
            assertEquals(null, MoonshotWorld.pick(question.choices.indexOf(question.answer)))
            repeat(60) { MoonshotWorld.update(0.016f) }
            val now = checkNotNull(MoonshotWorld.question())
            assertEquals(Answer.RIGHT, MoonshotWorld.pick(now.choices.indexOf(now.answer)))
        } finally {
            MoonshotWorld.debugStage("ready")
        }
        fun on(b: LongArray) = b.filterIndexed { i, _ -> i % 2 == 1 }
        assertEquals("one buzz when right", 1, on(Answer.RIGHT.buzz).size)
        assertTrue("short when right", on(Answer.RIGHT.buzz).sum() <= 60)
        assertTrue("clearly longer when wrong", on(Answer.WRONG.buzz).all { it >= 4 * on(Answer.RIGHT.buzz).sum() })
    }
}
