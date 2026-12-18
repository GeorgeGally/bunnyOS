package com.bunnyos.voice

/**
 * Understands what a child says about music: "play a song", "play dinosaur stomp", "next song", "stop the music",
 * "turn it up". Pure rules over the words, with the titles on the watch passed in. Titles never leave the watch, so no
 * reply here names one (the natural voice is made by the gateway).
 */
internal object SongRequests {
    const val HERE = "Here is a song!"
    const val FOUND = "Here it comes!"
    const val OTHER = "I do not have that one. Here is another song!"

    private val PHRASES: Map<LocalEffect, List<String>> = mapOf(
        LocalEffect.Music(MusicCommand.NEXT) to listOf(
            "next", "next song", "next one", "next tune", "next track", "next music", "skip", "skip it", "skip song",
            "skip this one", "skip track", "play the next song", "play the next one", "play another song", "another song",
            "play another one", "different song", "a different song", "play a different song", "new song", "play a new song",
            "change the song", "change the music", "change song", "put on another song", "play something else",
            "go to the next song", "i want another song", "i want a different song", "i do not like this song",
        ),
        LocalEffect.Music(MusicCommand.PREVIOUS) to listOf(
            "previous", "previous song", "previous one", "previous track", "play the previous song", "last song",
            "play the last song", "go back a song", "go back one song", "go to the previous song", "go back to the last song",
            "the song before", "play the song before", "the one before", "play the one before",
        ),
        LocalEffect.Music(MusicCommand.PAUSE) to listOf(
            "pause", "pause it", "pause the music", "pause the song", "stop the music", "stop the song", "stop music",
            "stop playing", "stop playing music", "stop playing the song", "stop the tune", "stop singing", "turn off the music",
            "turn the music off", "turn off the song", "turn the song off", "switch off the music", "switch the music off",
            "music off", "no more music", "no more songs", "quiet the music", "end the song", "end the music",
        ),
        LocalEffect.Music(MusicCommand.RESUME) to listOf(
            "resume", "resume the music", "resume the song", "unpause", "unpause the music", "keep playing",
            "keep playing the music", "carry on playing", "continue the music", "continue the song", "continue playing",
            "play it", "music on", "turn the music on", "switch the music on", "turn the music back on", "turn music back on", "start the music back up",
        ),
        LocalEffect.Music(MusicCommand.LOUDER) to listOf(
            "louder", "volume up", "turn it up", "turn up", "turn up the volume", "turn the volume up", "turn up the music",
            "turn the music up", "make it louder", "make the music louder", "music louder", "play it louder", "a bit louder",
            "too quiet", "it is too quiet", "the music is too quiet", "i can not hear the music", "turn up the song",
        ),
        LocalEffect.Music(MusicCommand.QUIETER) to listOf(
            "quieter", "softer", "volume down", "turn it down", "turn down", "turn down the volume", "turn the volume down",
            "turn down the music", "turn the music down", "make it quieter", "make it softer", "make the music quieter",
            "make the music softer", "music quieter", "play it quieter", "a bit quieter", "too loud", "it is too loud",
            "the music is too loud", "turn down the song",
        ),
    )

    private fun key(tokens: List<String>) = PhraseTable.dropDeterminerWords(tokens).joinToString(" ")

    private val INDEX: Map<String, LocalEffect> = buildMap {
        for ((effect, phrases) in PHRASES) for (p in phrases) {
            val old = putIfAbsent(key(SpeechText.clean(p)), effect)
            check(old == null || old == effect) { "music phrase '$p' is in both $old and $effect" }
        }
    }

    private fun phrases(vararg p: String) = p.map { it.split(' ') }.sortedByDescending { it.size }

    private val LEADS = phrases("i want to", "i would like to", "i would like", "i want", "can i", "can we", "may i", "let us", "let me", "i need", "how about", "we want to", "we want")
    private val VERBS = phrases(
        "play me", "play us", "play", "put on", "put", "start playing", "start", "listen to", "hear", "sing me", "sing us", "sing",
        "turn on", "switch on", "have", "give me",
    )
    /** Verbs that name a song even when the word "song" is not said: "play dinosaur stomp". */
    private val TITLE_VERBS = setOf("play me", "play us", "play", "put on", "listen to", "hear", "sing me", "sing us", "sing", "start playing")
    private val TAILS = phrases("with me", "with us", "to me", "to us", "on watch", "from watch", "together", "on", "for us", "instead")
    private val NOUNS = setOf("song", "songs", "music", "tune", "tunes", "track", "radio")
    /** Words around a song that do not name one: "play a happy song", "play one of my songs". */
    private val PLAIN = setOf(
        "happy", "fun", "funny", "nice", "good", "favourite", "favorite", "silly", "cool", "best", "great", "pretty", "lovely", "little",
        "big", "dance", "dancing", "one", "1", "of", "me", "us", "more", "new", "kids", "called", "named", "name", "is", "it", "all", "with",
    )

    /** A child's request for music, or null when the words are about something else. [titles] are the songs on the watch. */
    fun understand(text: String, tokens: List<String>, titles: List<String>): RouteResult.Local? {
        INDEX[key(tokens)]?.let { return RouteResult.Local(reply(it), it) }
        val (verb, rest) = request(tokens) ?: return null
        if (rest.none { it in NOUNS }) {
            if (verb in TITLE_VERBS && rest == listOf("something")) return play(null, HERE)
            return null
        }
        if (verb == null && rest.size > 2 || "game" in rest || "games" in rest) return null
        val title = SongMatch.best(listOf(rest) + spoken(text), titles, sure = true)
        if (title != null) return play(title, FOUND)
        val named = rest.any { it !in NOUNS && it !in PLAIN }
        if (named && verb !in TITLE_VERBS) return null
        return play(null, if (named) OTHER else HERE)
    }

    /** "Play dinosaur stomp", with no "song" in it: only when a song on the watch has that title. */
    fun named(text: String, tokens: List<String>, titles: List<String>): RouteResult.Local? {
        val (verb, rest) = request(tokens) ?: return null
        if (verb !in TITLE_VERBS || rest.isEmpty()) return null
        return SongMatch.best(listOf(rest) + spoken(text), titles, sure = false)?.let { play(it, FOUND) }
    }

    /** The words after the verb with a friend's name left on, for a title that ends in one ("Dancing Bear"). */
    private fun spoken(text: String): List<List<String>> = listOfNotNull(request(SpeechText.withNames(text))?.second)

    private fun play(title: String?, line: String) = RouteResult.Local(line, LocalEffect.PlaySong(title))

    private fun reply(effect: LocalEffect): String = when ((effect as LocalEffect.Music).command) {
        MusicCommand.NEXT -> "Here is another one!"
        MusicCommand.PREVIOUS -> "Let us hear that one again!"
        MusicCommand.PAUSE -> "Okay, music off!"
        MusicCommand.RESUME -> "Yay, more music!"
        MusicCommand.LOUDER -> "A bit louder!"
        MusicCommand.QUIETER -> "A bit quieter!"
    }

    /** The verb, if one was said, and what it asks for. */
    private fun request(tokens: List<String>): Pair<String?, List<String>>? {
        var t = PhraseTable.dropDeterminerWords(tokens)
        LEADS.firstOrNull { starts(t, it) }?.let { t = t.drop(it.size) }
        val verb = VERBS.firstOrNull { starts(t, it) }
        if (verb != null) t = t.drop(verb.size)
        while (true) { val tail = TAILS.firstOrNull { t.size > it.size && t.takeLast(it.size) == it } ?: break; t = t.dropLast(tail.size) }
        return if (t.isEmpty()) null else verb?.joinToString(" ") to t
    }

    private fun starts(t: List<String>, with: List<String>) = t.size >= with.size && t.subList(0, with.size) == with
}

/** Finds the song a child means from a title said roughly right. */
internal object SongMatch {
    /** Words too common to choose a song by. */
    private val SMALL = setOf(
        "with", "and", "of", "to", "in", "on", "it", "is", "i", "you", "we", "me", "us", "at", "for", "from", "by", "one", "be", "do", "not",
        "a", "an", "the", "my", "your", "some", "any", "that", "this", "song", "songs", "music", "tune", "track", "called", "named",
    )
    /** Words that may be left out of a title said by itself. */
    private val LIGHT = setOf("a", "an", "the", "my", "your", "some", "any", "that", "this", "song", "songs", "music", "tune", "track")
    private val LABELS = setOf("official", "video", "audio", "lyrics", "lyric", "hd")
    private const val SAME_WORD = 0.72
    private const val SAME_TITLE = 0.8

    /**
     * The title that best fits one of the ways the request can be read, or null. With [sure] the child said "song", so any
     * one telling word is enough; without it most of the title must be there, as "play outside" may not be about music.
     */
    fun best(said: List<List<String>>, titles: List<String>, sure: Boolean): String? {
        var best: String? = null
        var top = 0.0
        for (title in titles) {
            val name = SpeechText.words(title.replace(Regex("\\([^)]*\\)|\\[[^]]*]"), " ")).ifEmpty { SpeechText.words(title) }.filterNot { it in LABELS }
            val score = said.maxOfOrNull { score(it, name, sure) } ?: 0.0
            if (score > top) { top = score; best = title }
        }
        return best
    }

    private fun score(said: List<String>, name: List<String>, sure: Boolean): Double {
        val a = telling(said, sure)
        val b = telling(name, sure)
        if (a.isEmpty() || b.isEmpty()) return 0.0
        // the recogniser may split or join words, so the letters are compared as a whole too
        val whole = alike(a.joinToString(""), b.joinToString(""))
        if (whole >= SAME_TITLE) return 1.0 + whole
        val heard = a.count { w -> b.any { alike(w, it) >= SAME_WORD } }.toDouble() / a.size
        val covered = b.count { w -> a.any { alike(w, it) >= SAME_WORD } }.toDouble() / b.size
        if (!sure && a.none { w -> w !in SMALL && b.any { alike(w, it) >= SAME_WORD } }) return 0.0
        if (heard < 0.6 || covered < (if (sure) 0.2 else 0.6)) return 0.0
        return (heard + covered) / 2
    }

    private fun telling(words: List<String>, sure: Boolean): List<String> {
        val most = words.filterNot { it in LIGHT }
        return if (sure) words.filterNot { it in SMALL }.ifEmpty { most } else most
    }

    /** 1 for the same letters, 0 for nothing in common. Short words must match exactly, or "cat" would be "hat". */
    internal fun alike(a: String, b: String): Double {
        if (a == b) return 1.0
        val longest = maxOf(a.length, b.length)
        if (minOf(a.length, b.length) < 4) return if (a + "s" == b || b + "s" == a) 0.9 else 0.0
        var row = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val next = IntArray(b.length + 1)
            next[0] = i
            for (j in 1..b.length) next[j] = minOf(next[j - 1] + 1, row[j] + 1, row[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            row = next
        }
        return 1.0 - row[b.length].toDouble() / longest
    }
}
