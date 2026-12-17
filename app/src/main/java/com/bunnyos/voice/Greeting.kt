package com.bunnyos.voice

import java.security.MessageDigest

/**
 * What the Friend says when the child starts to hold her. The names come only from the parent's settings.
 * Lines rotate (name by name, then wording by wording) so the same words are not heard twice in a row, and a
 * greeting is given at most once per [cooldownMs] and never while a conversation is going on.
 */
internal class GreetingPlanner(
    private val names: () -> List<String>,
    private val clock: () -> Long,
    private val cooldownMs: Long = COOLDOWN_MS,
    start: Int = 0,
) {
    private var rotation = start
    private var greetedAt = NEVER
    private var activeAt = NEVER

    /** A turn of conversation just happened or is going on: no greeting for a while. */
    fun noteActivity() { activeAt = clock() }

    /** The line to say now, or null when it is too soon. Counts as greeted. */
    fun next(): String? {
        val now = clock()
        if (greetedAt != NEVER && now - greetedAt < cooldownMs) return null
        if (activeAt != NEVER && now - activeAt < cooldownMs) return null
        val all = lines(names())
        greetedAt = now
        return all[Math.floorMod(rotation++, all.size)]
    }

    companion object {
        const val COOLDOWN_MS = 30_000L
        private const val NEVER = Long.MIN_VALUE
        private val WORDINGS = listOf("Hi %s!", "Hello %s!", "Hey %s!")
        /** No name set: only a happy sound, nothing that could be a name. */
        val CHIRPS = listOf("Hee hee!", "Yay!", "Hi hi!")

        /** Every greeting these [names] can get: the wordings in turn, each across all names. */
        fun lines(names: List<String>): List<String> =
            if (names.isEmpty()) CHIRPS else WORDINGS.flatMap { w -> names.map { w.format(it) } }
    }
}

internal object GreetingAudio {
    /** A file key for one friend's one line; the line itself (which holds a name) is never part of a file name. */
    fun key(friend: String, text: String): String =
        MessageDigest.getInstance("SHA-256").digest("$friend|${text.trim()}".toByteArray()).take(16).joinToString("") { "%02x".format(it) }
}
