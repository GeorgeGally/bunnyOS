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
                assertEquals(MoonshotRun.QUESTIONS_PER_LEVEL, questions.size)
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
    fun fourCorrectAnswersWinAndUnlockAFasterComputer() {
        var run = MoonshotRun(seed = 18).start()
        for (level in MoonshotLevel.entries) {
            val questions = level.questions(run.seed)
            for ((index, question) in questions.withIndex()) {
                run = run.tick(200)
                val before = run.playerProgress
                val wrong = question.choices.indexOfFirst { it != question.answer }
                run = run.pick(index, wrong, question)
                assertEquals(before, run.playerProgress, 0f)
                assertEquals(1 shl wrong, run.missedChoices)

                val correct = question.choices.indexOf(question.answer)
                run = run.pick(index, correct, question)
                assertEquals(before + 0.25f, run.playerProgress, 0f)
                assertEquals(0, run.missedChoices)
                assertEquals(run, run.pick(index, correct, question))
            }
            assertEquals(RacePhase.WON, run.phase)
            val next = run.start()
            assertEquals(RacePhase.READY, next.phase)
            if (!run.finalLevel) {
                assertTrue(next.level.computerLapMillis < run.level.computerLapMillis)
                run = next.start()
            } else {
                assertEquals(0, next.levelIndex)
            }
        }
    }

    @Test
    fun computerKeepsMovingAndWinsWhenItsLapFinishesFirst() {
        val ready = MoonshotRun(seed = 5, levelIndex = 2)
        assertEquals(ready, ready.tick(1_000))
        var run = ready.start().tick(ready.level.computerLapMillis / 2)
        assertEquals(0.5f, run.computerProgress, 0f)
        assertEquals(0f, run.playerProgress, 0f)
        run = run.tick(ready.level.computerLapMillis)
        assertEquals(RacePhase.LOST, run.phase)
        assertEquals(1f, run.computerProgress, 0f)
        val question = run.level.questions(run.seed).first()
        assertEquals(run, run.pick(0, question.choices.indexOf(question.answer), question))
        val rematch = run.start()
        assertEquals(run.level, rematch.level)
        assertEquals(RacePhase.RACING, rematch.phase)
        assertEquals(0f, rematch.computerProgress, 0f)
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
}
