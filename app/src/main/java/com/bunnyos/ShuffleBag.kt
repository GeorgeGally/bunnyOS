package com.bunnyos

import kotlin.random.Random

/**
 * Every index once per round in a shuffled order, then a fresh shuffle. A new round never opens on
 * the index the last one ended on.
 */
internal class ShuffleBag private constructor(
    private val size: Int,
    private val random: Random,
    private var order: IntArray,
    private var pos: Int
) {
    val current: Int get() = order[pos]

    fun next() {
        if (pos + 1 < size) pos++ else reshuffle()
    }

    fun previous() {
        if (pos > 0) pos--
    }

    /** "3,0,2,1|1" — the round's order and where we are in it. */
    fun encode(): String = order.joinToString(",") + "|" + pos

    private fun reshuffle() {
        val last = order[size - 1]
        var fresh = (0 until size).shuffled(random).toIntArray()
        if (size > 1 && fresh[0] == last) {
            val swap = 1 + random.nextInt(size - 1)
            fresh[0] = fresh[swap].also { fresh[swap] = fresh[0] }
        }
        order = fresh
        pos = 0
    }

    companion object {
        fun create(size: Int, random: Random = Random.Default) =
            ShuffleBag(size, random, (0 until size).shuffled(random).toIntArray(), 0)

        /** The saved bag, or a new one if the text is missing or no longer fits the list. */
        fun decode(text: String?, size: Int, random: Random = Random.Default): ShuffleBag {
            val parts = text?.split("|")
            val order = parts?.getOrNull(0)?.split(",")?.mapNotNull { it.toIntOrNull() }?.toIntArray()
            val pos = parts?.getOrNull(1)?.toIntOrNull()
            val valid = order != null && pos != null && order.size == size && pos in 0 until size &&
                order.sorted() == (0 until size).toList()
            return if (valid) ShuffleBag(size, random, order!!, pos!!) else create(size, random)
        }
    }
}
