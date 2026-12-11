// Ported from codex/alarms (app/src/main/java/com/bunnyos/games/Moonshot.kt); the rules are unchanged.
package com.bunnyos.game

import kotlin.random.Random

internal data class MoonshotRun(
    val seed: Int = Random.nextInt(),
    val levelIndex: Int = 0,
    val questionIndex: Int = 0,
    val elapsedMillis: Long = 0,
    val missedChoices: Int = 0,
    val phase: RacePhase = RacePhase.READY
) {
    val level get() = MoonshotLevel.entries[levelIndex]
    val playerProgress get() = questionIndex.toFloat() / QUESTIONS_PER_LEVEL
    val computerProgress get() = elapsedMillis.toFloat() / level.computerLapMillis
    val finalLevel get() = levelIndex == MoonshotLevel.entries.lastIndex

    fun start(): MoonshotRun = when (phase) {
        RacePhase.READY -> copy(phase = RacePhase.RACING)
        RacePhase.LOST -> MoonshotRun(Random.nextInt(), levelIndex, phase = RacePhase.RACING)
        RacePhase.WON -> if (finalLevel) {
            MoonshotRun()
        } else {
            MoonshotRun(seed, levelIndex + 1)
        }
        RacePhase.RACING -> this
    }

    fun tick(deltaMillis: Long): MoonshotRun {
        if (phase != RacePhase.RACING || deltaMillis <= 0) return this
        val elapsed = (elapsedMillis + deltaMillis).coerceAtMost(level.computerLapMillis)
        return copy(elapsedMillis = elapsed, phase = if (elapsed == level.computerLapMillis) RacePhase.LOST else phase)
    }

    fun pick(questionNumber: Int, choice: Int, question: MoonshotQuestion): MoonshotRun {
        if (phase != RacePhase.RACING || questionNumber != questionIndex || choice !in question.choices.indices) return this
        if (question.choices[choice] != question.answer) {
            return copy(missedChoices = missedChoices or (1 shl choice))
        }
        val next = questionIndex + 1
        return copy(questionIndex = next, missedChoices = 0, phase = if (next == QUESTIONS_PER_LEVEL) RacePhase.WON else phase)
    }

    companion object {
        const val QUESTIONS_PER_LEVEL = 4
    }
}

internal enum class RacePhase { READY, RACING, WON, LOST }

internal enum class MoonshotLevel(val title: String, val computerLapMillis: Long) {
    ADD("Addition", 48_000),
    SUBTRACT("Subtraction", 44_000),
    MULTIPLY("Multiplication", 40_000),
    FRACTIONS("Fractions", 36_000),
    MIXED("Mixed practice", 32_000),
    CHALLENGE("Final approach", 28_000);

    fun questions(seed: Int): List<MoonshotQuestion> {
        val random = Random(seed xor (ordinal shl 16))
        val operations = when (this) {
            ADD -> List(MoonshotRun.QUESTIONS_PER_LEVEL) { Operation.ADD }
            SUBTRACT -> List(MoonshotRun.QUESTIONS_PER_LEVEL) { Operation.SUBTRACT }
            MULTIPLY -> List(MoonshotRun.QUESTIONS_PER_LEVEL) { Operation.MULTIPLY }
            FRACTIONS -> List(MoonshotRun.QUESTIONS_PER_LEVEL) { Operation.SHADED }
            MIXED -> listOf(Operation.ADD, Operation.SUBTRACT, Operation.MULTIPLY, Operation.FRACTION_OF)
            CHALLENGE -> listOf(Operation.ADD, Operation.SUBTRACT, Operation.MULTIPLY, Operation.ADD_FRACTIONS)
        }
        val used = mutableSetOf<MoonshotPrompt>()
        return operations.shuffled(random).map { operation ->
            generateSequence { operation.question(this, random) }.first { used.add(it.prompt) }
        }
    }
}

internal sealed interface MoonshotPrompt {
    data class Equation(val left: Int, val sign: String, val right: Int) : MoonshotPrompt
    data class Shaded(val shaded: Int, val total: Int) : MoonshotPrompt
    data class FractionOf(val numerator: Int, val denominator: Int, val total: Int) : MoonshotPrompt
    data class FractionSum(val left: Int, val right: Int, val denominator: Int) : MoonshotPrompt
}

internal data class MoonshotQuestion(val prompt: MoonshotPrompt, val answer: String, val choices: List<String>)

private enum class Operation {
    ADD, SUBTRACT, MULTIPLY, SHADED, FRACTION_OF, ADD_FRACTIONS;

    fun question(level: MoonshotLevel, random: Random): MoonshotQuestion = when (this) {
        ADD -> {
            val range = when (level) {
                MoonshotLevel.MIXED -> 8..29
                MoonshotLevel.CHALLENGE -> 24..79
                else -> 1..5
            }
            val left = range.random(random)
            val right = range.random(random)
            numbers(MoonshotPrompt.Equation(left, "+", right), left + right, random)
        }
        SUBTRACT -> {
            val left = when (level) {
                MoonshotLevel.MIXED -> (23..59).random(random)
                MoonshotLevel.CHALLENGE -> (50..99).random(random)
                else -> (5..15).random(random)
            }
            val right = (1..left).random(random)
            numbers(MoonshotPrompt.Equation(left, "−", right), left - right, random)
        }
        MULTIPLY -> {
            val range = when (level) {
                MoonshotLevel.MIXED -> 3..8
                MoonshotLevel.CHALLENGE -> 6..12
                else -> 2..5
            }
            val left = range.random(random)
            val right = range.random(random)
            val product = left * right
            MoonshotQuestion(
                MoonshotPrompt.Equation(left, "×", right), product.toString(),
                listOf(product - left, product, product + left).shuffled(random).map(Int::toString)
            )
        }
        SHADED -> {
            val denominator = (3..8).random(random)
            val shaded = (1 until denominator).random(random)
            val otherNumerator = (1..denominator).filter { it != shaded }.random(random)
            val answer = "$shaded/$denominator"
            MoonshotQuestion(
                MoonshotPrompt.Shaded(shaded, denominator), answer,
                listOf(answer, "$otherNumerator/$denominator", "$shaded/${denominator + 1}").shuffled(random)
            )
        }
        FRACTION_OF -> {
            val denominator = (3..6).random(random)
            val numerator = (1 until denominator).random(random)
            val group = (2..5).random(random)
            numbers(MoonshotPrompt.FractionOf(numerator, denominator, denominator * group), numerator * group, random)
        }
        ADD_FRACTIONS -> {
            val denominator = (5..9).random(random)
            val left = (1..denominator - 2).random(random)
            val right = (1 until denominator - left).random(random)
            fractions(MoonshotPrompt.FractionSum(left, right, denominator), left + right, denominator, random)
        }
    }

    private fun numbers(prompt: MoonshotPrompt, answer: Int, random: Random): MoonshotQuestion {
        val nearby = ((answer - 5).coerceAtLeast(0)..answer + 5).filter { it != answer }
        return MoonshotQuestion(prompt, answer.toString(), choices(answer, nearby, random).map(Int::toString))
    }

    private fun fractions(prompt: MoonshotPrompt, numerator: Int, denominator: Int, random: Random): MoonshotQuestion {
        val otherNumerators = (1..denominator).filter { it != numerator }
        return MoonshotQuestion(
            prompt, "$numerator/$denominator",
            choices(numerator, otherNumerators, random).map { "$it/$denominator" }
        )
    }

    private fun choices(answer: Int, distractors: List<Int>, random: Random): List<Int> =
        (distractors.shuffled(random).take(2) + answer).shuffled(random)
}
