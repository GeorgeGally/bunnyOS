package com.bunnyos.voice

/**
 * What was just said between the child and the Friend, sent along with the next question so "what did I say?" makes sense.
 * It lives outside the page on purpose: the page, and its [VoiceSession], are thrown away every time the screen dims, which
 * on a watch is between almost any two questions. Memory only, and gone [keepMs] after the last word.
 *
 * [clock] must keep counting while the watch sleeps.
 */
internal class Conversation(private val clock: () -> Long = { System.nanoTime() / 1_000_000L }, private val keepMs: Long = KEEP_MS) {
    private val turns = ArrayDeque<Pair<String, String>>()
    private var lastAt = 0L

    @Synchronized fun recent(): List<Pair<String, String>> {
        if (clock() - lastAt >= keepMs) turns.clear()
        return turns.toList()
    }

    @Synchronized fun add(user: String, assistant: String) {
        recent()
        turns.addLast("user" to user)
        turns.addLast("assistant" to assistant.take(VoiceSession.MAX_TEXT))
        while (turns.size > VoiceSession.MAX_TURNS) turns.removeFirst()
        lastAt = clock()
    }

    companion object {
        /** Long enough to wander off and come back to the same chat, too short for yesterday's. */
        const val KEEP_MS = 10 * 60_000L
    }
}
