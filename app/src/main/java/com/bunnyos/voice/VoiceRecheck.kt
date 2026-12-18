package com.bunnyos.voice

/** When the watch asks BunnyTalk again whether a parent has switched Friend voice on. Pure, so it is unit tested. */
internal object VoiceRecheck {
    /** While a Friend page is showing, at most one background check this often. */
    const val PERIOD_MS = 5 * 60_000L

    /** Coming back to the app checks again, unless one just ran. */
    const val RESUME_GAP_MS = 20_000L

    /** How long a press waits for the answer before it shows the off line. */
    const val WAIT_MS = 4_000L

    /** A press while voice is off and the watch is paired may be stale: ask before saying no. */
    fun checkOnPress(enabled: Boolean, paired: Boolean) = !enabled && paired

    /** Whether a background check is due; [last] is 0 when none has run yet. */
    fun due(now: Long, last: Long, gapMs: Long) = last == 0L || now - last >= gapMs

    /** Network failures (no network, DNS, timeout, refused), as opposed to an answer from BunnyTalk means we could not ask. */
    fun isUnreachable(e: Throwable) = e is java.io.IOException

    /** The line for a watch that cannot talk while paired: a failed check says nothing about the parent's switch. */
    fun offLine(unreachable: Boolean) =
        if (unreachable) VoiceSettings.NO_CONNECTION_LINE else VoiceSettings.OFF_LINE

    enum class Answer { PAIRING_LOST, OFF, KEEP }

    /** What a refused `GET voice` means: 401 is a credential BunnyTalk no longer knows (pair again), 403/404 is off, anything else keeps the last answer. */
    fun answer(status: Int) = when (status) {
        401 -> Answer.PAIRING_LOST
        403, 404 -> Answer.OFF
        else -> Answer.KEEP
    }
}
