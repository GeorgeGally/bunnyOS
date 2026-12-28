package com.bunnyos.voice

/**
 * The Friend's hello when the child comes to her: "Hi, <name>!", with a name the parent typed in the Bunny app. The names are
 * read each time and never stored or logged here. By herself she greets once per visit: not again until [gapMs] have
 * passed, and not at night. A tap on her always gets a hello, names taking turns, only a few seconds apart ([tapGapMs]).
 * Only a greeting said to its end ([greeted]) counts.
 */
internal class Greeting(
    private val names: () -> List<String>,
    private val keep: Keep,
    private val now: () -> Long = System::currentTimeMillis,
    private val hour: () -> Int,
    private val gapMs: Long = GAP_MS,
    private val tapGapMs: Long = TAP_GAP_MS,
) {
    /** When she last greeted and how many times, so the words vary and a restart does not greet again. */
    interface Keep {
        var at: Long
        var count: Int
    }

    /** The line to say now, or null when there is no name or it is too soon. [tapped]: the child came to her, so the night does not matter. */
    fun next(tapped: Boolean = false): String? {
        if (!tapped && hour() !in DAY) return null
        if (keep.at != 0L && now() - keep.at in 0 until (if (tapped) tapGapMs else gapMs)) return null
        val all = names()
        if (all.isEmpty()) return null
        val n = keep.count
        return LINES[n % LINES.size].format(all[(n + n / LINES.size) % all.size])
    }

    fun greeted() {
        keep.at = now()
        keep.count++
    }

    companion object {
        const val GAP_MS = 4 * 60 * 60_000L
        /** A tap after a hello waits this long for the next, so quick taps do not chain greetings. */
        const val TAP_GAP_MS = 8_000L
        private val DAY = 6..20
        private val LINES = listOf("Hi, %s!", "Hello, %s! I missed you!", "Yay, %s is here! Hi!", "Hi, %s! There you are!")
    }
}
