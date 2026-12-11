package com.bunnyos

import java.time.LocalDate

internal data class Affirmation(val words: String, val glance: String)

internal object Affirmations {
    private val notes = listOf(
        Affirmation("I can go at my own pace.", "My own pace"),
        Affirmation("I can be brave and still feel scared.", "Brave and scared"),
        Affirmation("I get to take up space.", "I belong here"),
        Affirmation("I can ask for a little help.", "I can ask for help"),
        Affirmation("I can start with one small step.", "One small step"),
        Affirmation("I can rest when I need to.", "I can rest"),
        Affirmation("I can try again when I’m ready.", "I can try again"),
        Affirmation("I’m allowed to change my mind.", "I can change my mind"),
        Affirmation("I can feel two things at once.", "Room for feelings"),
        Affirmation("I’m still me on a hard day.", "I’m still me"),
        Affirmation("I can be new at something.", "I can be a beginner"),
        Affirmation("I can be proud of a small thing.", "Small things count"),
        Affirmation("I can be kind to myself today.", "Kind to myself"),
        Affirmation("I can tell someone how I feel.", "My feelings matter"),
        Affirmation("I get to be a little silly.", "I can be silly"),
        Affirmation("I’m growing at my own speed.", "Growing in my time")
    )

    val size: Int get() = notes.size

    fun forDay(date: LocalDate, offset: Int = 0): Affirmation {
        val day = Math.floorMod(date.toEpochDay(), size.toLong()).toInt()
        return notes[(day + offset) % size]
    }
}
