package com.bunnyos.voice

/** When the natural gateway voice is used and when the watch's own offline voice takes over. */
internal object CloudVoicePolicy {
    /** No audio this soon after asking: that sentence is said with the offline voice. */
    const val FIRST_AUDIO_MS = 2_000L

    /** Audio is arriving, but too slowly to play without gaps: this long after its first piece the offline voice says it. */
    const val GATHER_MS = 4_000L

    /** A sentence that is only started once all of it is here gets a little longer. */
    const val WHOLE_MS = 3_000L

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

/**
 * Watches one sentence being played while it is still arriving, from the player's position ([look]'s head) and how much it
 * was given (written), both in frames.
 */
internal class PlayWatch(private val starveMs: Long = 1_500L, private val stallMs: Long = 3_000L) {
    enum class Now {
        PLAYING,
        /** All of it was heard. */
        FINISHED,
        /** Everything that arrived was heard and no more is coming: the network has gone quiet in the middle of the sentence. */
        STARVED,
        /** Sound is waiting but the output never drains (a stuck audio sink). */
        STALLED,
    }

    private var head = -1L
    private var dry = false
    private var movedAt = 0L

    fun look(now: Long, head: Long, written: Long, done: Boolean): Now {
        val dry = head >= written
        if (done && dry) return Now.FINISHED
        if (head != this.head || dry != this.dry) { this.head = head; this.dry = dry; movedAt = now }
        val still = now - movedAt
        return when {
            dry && still > starveMs -> Now.STARVED
            // a player that ran dry can stop a few frames short of the end
            !dry && still > stallMs -> if (done) Now.STALLED else Now.STARVED
            else -> Now.PLAYING
        }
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

/**
 * Lets the prefetch of a Friend's lines run once: after a complete round never again while the app lives, after a broken
 * one not before [retryMs]. One round at a time.
 */
internal class PrefetchGate(private val retryMs: Long = 10 * 60_000L) {
    private val done = HashSet<String>()
    private var running = false
    private var retryAt = Long.MIN_VALUE

    @Synchronized fun begin(friend: String, now: Long): Boolean {
        if (running || friend in done || now < retryAt) return false
        running = true
        return true
    }

    @Synchronized fun end(friend: String, complete: Boolean, now: Long) {
        running = false
        if (complete) done += friend else retryAt = now + retryMs
    }
}

internal object PhraseAudio {
    /** Kept lines are fetched again after this, in case the Friend's voice has changed. */
    const val STALE_MS = 30L * 24 * 60 * 60_000

    /** Change this when the Friends' voices change, so lines kept in the old voice are dropped at once. */
    private const val VOICES = "4"

    /** A file key for one friend's one line. */
    fun key(friend: String, text: String): String =
        java.security.MessageDigest.getInstance("SHA-256").digest("$VOICES|$friend|${text.trim()}".toByteArray()).take(16).joinToString("") { "%02x".format(it) }
}

/**
 * Mono 16-bit little-endian PCM without the quiet before and after the voice. Text-to-speech pads a clip with silence at
 * both ends: "Hi!" came back as 1.4 s of which well under half is her voice, and a kept line should start the moment it is played.
 */
internal object PcmEdges {
    /** A sample louder than this (of 32767) is voice; the padding is digital silence or close to it. */
    const val LOUD = 600
    const val LEAD_MS = 20
    const val TAIL_MS = 80

    fun trim(pcm: ByteArray, rate: Int): ByteArray {
        val n = pcm.size / 2
        fun at(i: Int) = kotlin.math.abs(((pcm[2 * i + 1].toInt() shl 8) or (pcm[2 * i].toInt() and 0xff)).toShort().toInt())
        var first = 0
        while (first < n && at(first) <= LOUD) first++
        if (first == n) return pcm
        var last = n - 1
        while (last > first && at(last) <= LOUD) last--
        val from = maxOf(0, first - rate * LEAD_MS / 1000)
        val to = minOf(n, last + 1 + rate * TAIL_MS / 1000)
        return if (from == 0 && to == n) pcm else pcm.copyOfRange(2 * from, 2 * to)
    }
}

/** The few authored lines that must play with no wait, fetched ahead. Anything else is fetched when it is said. */
internal object CloudPrefetch {
    fun lines(animal: com.bunnyos.friends.Animal): List<String> {
        val flavour = RouterContent.FLAVOUR[animal.name] ?: RouterContent.GENERIC
        return listOf(VoiceSession.HI, VoiceSession.SAY_AGAIN, VoiceSession.COME_CLOSER, VoiceSession.DID_NOT_HEAR, flavour.hello, flavour.bye, SongRequests.HERE, SongRequests.NOT_FOUND)
    }
}
