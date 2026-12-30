package com.bunnyos.calc

import kotlin.math.abs

internal enum class Op(val sign: Char, val spoken: String) {
    ADD('+', "plus"),
    SUBTRACT('\u2212', "minus"),
    MULTIPLY('\u00D7', "times"),
    DIVIDE('\u00F7', "divided by"),
}

/** What an answer turned out to be. */
internal sealed interface Answer {
    /** A whole number; a division that does not come out even keeps what is [left] over. */
    data class Number(val value: Long, val left: Long = 0) : Answer
    data object DivideByZero : Answer
    data object TooBig : Answer
}

/**
 * A calculator for a small child: whole numbers, one sum at a time.
 *
 * @param entry the digits being typed, empty before the first one
 * @param held the first number, once a sign has been chosen
 * @param answer what the last sum came to, shown until the next key
 */
internal data class Calculator(
    val entry: String = "",
    val held: Long? = null,
    val op: Op? = null,
    val answer: Answer? = null,
) {
    fun digit(d: Int): Calculator {
        require(d in 0..9)
        // a digit after an answer starts a new sum
        val typed = if (answer != null) "" else entry
        val fresh = if (answer != null) Calculator() else this
        return when {
            typed == "0" -> fresh.copy(entry = d.toString())
            typed.length >= MAX_DIGITS -> fresh
            else -> fresh.copy(entry = typed + d)
        }
    }

    /** A sign after two numbers works the first sum out and carries on from its answer. */
    fun sign(next: Op): Calculator {
        val from = if (held != null && op != null && entry.isNotEmpty()) equal() else this
        val first = when (val a = from.answer) {
            is Answer.Number -> a.value
            // an oops stays on show until it is cleared or a new number is typed
            Answer.DivideByZero, Answer.TooBig -> return from
            null -> from.entry.toLongOrNull() ?: from.held ?: 0L
        }
        return Calculator(held = first, op = next)
    }

    fun equal(): Calculator {
        val a = held ?: return this
        val sign = op ?: return this
        val b = entry.toLongOrNull() ?: return this
        return Calculator(answer = work(a, sign, b))
    }

    /** What the display reads, one string a line: the whole sum as it is typed (7, 7×, 7×7), then its answer. */
    fun lines(): List<String> = when (val a = answer) {
        null -> typing()
        Answer.DivideByZero -> listOf("Oops!")
        Answer.TooBig -> listOf("Too big!")
        is Answer.Number -> {
            val whole = plain(a.value)
            val rest = "r ${a.left}"
            when {
                a.left == 0L -> listOf(whole)
                whole.length + 1 + rest.length <= LINE -> listOf("$whole $rest")
                else -> listOf(whole, rest)
            }
        }
    }

    private fun typing(): List<String> {
        val first = held?.let(::plain)
        val sign = op ?: return listOf(entry.ifEmpty { first ?: "0" })
        val left = (first ?: "0") + sign.sign
        // a long first number (an answer carried on) keeps the second on a line of its own
        return when {
            entry.isEmpty() -> listOf(left)
            left.length + entry.length <= LINE -> listOf(left + entry)
            else -> listOf(left, entry)
        }
    }

    /** The display as it is said aloud to a child who cannot see it. */
    fun spoken(): String = when (val a = answer) {
        null -> entry.ifEmpty { held?.toString() ?: "0" } + (op?.takeIf { entry.isEmpty() }?.let { " ${it.spoken}" } ?: "")
        Answer.DivideByZero -> "Oops! A number can not be divided by zero"
        Answer.TooBig -> "Wow! That number is too big"
        is Answer.Number -> if (a.left == 0L) "equals ${a.value}" else "equals ${a.value} remainder ${a.left}"
    }

    companion object {
        /** The longest number a child can type. */
        const val MAX_DIGITS = 4
        /** Answers past this are too long for the display. */
        const val LIMIT = 99_999_999L
        /** The most characters one line of the display holds at a size that is still easy to read. */
        const val LINE = 9

        fun work(a: Long, op: Op, b: Long): Answer {
            if (op == Op.DIVIDE && b == 0L) return Answer.DivideByZero
            val value = when (op) {
                Op.ADD -> a + b
                Op.SUBTRACT -> a - b
                Op.MULTIPLY -> a * b
                Op.DIVIDE -> a / b
            }
            if (abs(value) > LIMIT) return Answer.TooBig
            return Answer.Number(value, if (op == Op.DIVIDE) abs(a % b) else 0)
        }

        /** A real minus sign, as wide as the digits' own. */
        private fun plain(value: Long) = if (value < 0) "\u2212${-value}" else value.toString()
    }
}
