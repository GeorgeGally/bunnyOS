package com.bunnyos.voice

/**
 * What was just said between the child and the Friend, sent along with the next question so "what did I say?" makes sense.
 * It lives outside the page on purpose: the page, and its [VoiceSession], are thrown away every time the screen dims, which
 * on a watch is between almost any two questions. Memory only, and gone [keepMs] after the last word.
 *
 * The child's words are kept the moment they are sent, so a lost connection or a screen that went dark before the answer
 * does not lose what was told.
 *
 * [clock] must keep counting while the watch sleeps.
 */
internal class Conversation(private val clock: () -> Long = { System.nanoTime() / 1_000_000L }, private val keepMs: Long = KEEP_MS) {
    private val turns = ArrayDeque<Pair<String, String>>()
    private var lastAt = 0L

    /** How many times in a row a voice was heard but no words. */
    var muddled = 0

    /** How many times listening broke. Kept here because the page goes with the screen, and the next line must still be a new one. */
    private var stuck = 0

    /** The next of [VoiceSession.EARS_STUCK], in turn. */
    fun stuckLine(): String = VoiceSession.EARS_STUCK[stuck++ % VoiceSession.EARS_STUCK.size]

    @Synchronized fun recent(): List<Pair<String, String>> {
        if (clock() - lastAt >= keepMs) turns.clear()
        return turns.toList()
    }

    /** The child said [text]. Returns the lines before it; the same words tried again count once. */
    @Synchronized fun heard(text: String): List<Pair<String, String>> {
        recent()
        if (turns.lastOrNull() == "user" to text) turns.removeLast()
        return turns.toList().also { add("user" to text) }
    }

    @Synchronized fun answered(text: String) = add("assistant" to text.take(VoiceSession.MAX_TEXT))

    private fun add(line: Pair<String, String>) {
        turns.addLast(line)
        while (turns.size > VoiceSession.MAX_TURNS) turns.removeFirst()
        lastAt = clock()
    }

    companion object {
        /** Long enough to wander off and come back to the same chat, too short for yesterday's. */
        const val KEEP_MS = 10 * 60_000L
    }
}
