package com.bunnyos.voice

/** When the natural gateway voice is used and when the watch's own offline voice takes over. */
internal object CloudVoicePolicy {
    /** No audio this soon after asking: that sentence is said with the offline voice. */
    const val FIRST_AUDIO_MS = 2_000L

    fun usable(voiceOn: Boolean, hasToken: Boolean, online: Boolean, breakerOpen: Boolean) =
        voiceOn && hasToken && online && !breakerOpen
}

/** After [threshold] failures in a row the cloud voice rests for [coolMs], so a dead network does not add a wait to every sentence. */
internal class CloudBreaker(
    private val now: () -> Long,
    private val threshold: Int = 2,
    private val coolMs: Long = 60_000L,
) {
    private var failures = 0
    private var openUntil = 0L

    fun isOpen(): Boolean = now() < openUntil

    fun failed() {
        failures++
        if (failures >= threshold) { openUntil = now() + coolMs; failures = 0 }
    }

    fun worked() { failures = 0; openUntil = 0L }
}

/**
 * One sentence, one race: the cloud audio against the first-audio deadline. The first of audio,
 * failure or timeout decides; anything after is ignored (late audio is only worth caching).
 */
internal class FirstAudioRace {
    enum class Outcome { PLAY, FALLBACK }

    private var settled = false

    /** True while nothing has decided yet. */
    val open get() = !settled

    fun audio(): Outcome? = settle(Outcome.PLAY)
    fun failed(): Outcome? = settle(Outcome.FALLBACK)
    fun timeout(): Outcome? = settle(Outcome.FALLBACK)

    private fun settle(o: Outcome): Outcome? {
        if (settled) return null
        settled = true
        return o
    }
}

/** Repeated lines (jokes, greetings) are kept in memory as audio, oldest out first, capped in bytes. */
internal class AudioCache(private val capBytes: Int = 3 * 1024 * 1024) {
    private val map = LinkedHashMap<String, ByteArray>(16, 0.75f, true)
    private var size = 0

    fun key(friend: String, text: String) = "$friend|${text.trim()}"

    @Synchronized fun get(key: String): ByteArray? = map[key]

    @Synchronized fun put(key: String, audio: ByteArray) {
        if (audio.size > capBytes) return
        map.remove(key)?.let { size -= it.size }
        map[key] = audio
        size += audio.size
        val it = map.entries.iterator()
        while (size > capBytes && it.hasNext()) { val e = it.next(); size -= e.value.size; it.remove() }
    }

    @Synchronized fun bytes() = size
    @Synchronized fun count() = map.size
}

/** The short authored lines a Friend says most, fetched ahead so they play with no wait. */
internal object CloudPrefetch {
    fun lines(animal: com.bunnyos.friends.Animal): List<String> {
        val flavour = RouterContent.FLAVOUR[animal.name] ?: RouterContent.GENERIC
        // the "let me think" fillers first: they are the lines that must play with no wait
        return LocalVoice.lines(animal, LocalLine.THINKING) + listOf(flavour.hello, flavour.bye) + RouterContent.DID_NOT_HEAR +
            RouterContent.ACK + RouterContent.THANKS
    }
}
