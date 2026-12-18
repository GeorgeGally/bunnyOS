package com.bunnyos.voice

import com.bunnyos.music.SongLibrary
import com.bunnyos.music.Track
import com.bunnyos.music.TrackList

/**
 * Understands what a child says about music: "play a song", "play dinosaur stomp", "play the dumplings", "next song",
 * "stop the music", "turn it up". Pure rules over the words, with the songs on the watch passed in. Titles and artists
 * never leave the watch, so no reply here names one (the natural voice is made by the gateway).
 */
internal object SongRequests {
    /** Only said once the song is really playing: see [com.bunnyos.music.MusicWorld.play]. */
    const val HERE = "Here you go!"
    const val NOT_FOUND = "I cannot find that one, shall I play something else?"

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

    private val LEADS = phrases("i want to", "i would like to", "i would like", "i want", "can i", "can we", "may i", "let us", "let me", "i need", "how about", "we want to", "we want", "could i", "could we")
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
        "big", "dance", "dancing", "one", "1", "of", "me", "us", "more", "new", "kids", "called", "named", "name", "is", "it", "all", "with", "youtube",
    )
    /** Verbs that can only mean a song or a game, so a name nothing matches is worth an honest "I cannot find that one". */
    private val PLAY_VERBS = setOf("play me", "play us", "play", "start playing")
    /** Things a child plays that are not songs: left to the chat unless a song is called just that. */
    private val PLAYTIME = setOf(
        "game", "games", "outside", "inside", "hide", "seek", "tag", "ball", "football", "soccer", "basketball", "catch", "fetch", "pretend",
        "dead", "nice", "house", "doctor", "doctors", "school", "shop", "toy", "toys", "doll", "dolls", "block", "blocks", "lego", "cards",
        "chess", "spy", "paper", "scissors", "trick", "tricks", "joke", "story", "stories", "video", "videos", "movie", "film", "with", "about",
    )
    /** Said before a name without being part of it: "something by", "more of", "the band called". */
    private val ANYTHING = setOf("something", "anything", "everything", "stuff")
    private val MAKERS = setOf("band", "artist", "singer", "group")
    private val BEFORE = ANYTHING + MAKERS + setOf("of", "more", "called", "named", "album")

    /** The words that name a song or who made it; [by] when they can only be who made it. */
    private class Wanted(val words: List<String>, val by: Boolean)

    private fun wanted(rest: List<String>): Wanted {
        val by = rest.indexOfFirst { it == "by" || it == "from" }
        if (by in 0 until rest.lastIndex && rest.take(by).all { it in NOUNS || it in PLAIN || it in BEFORE }) return Wanted(rest.drop(by + 1), true)
        val name = rest.dropWhile { it in BEFORE }.ifEmpty { rest }
        return Wanted(name, rest.take(rest.size - name.size).any { it in MAKERS })
    }

    private fun namesNothing(words: List<String>) = words.all { it in NOUNS || it in PLAIN || it in ANYTHING || it in SongMatch.SMALL }

    private fun find(text: String, rest: List<String>, songs: List<Track>, sure: Boolean, part: Boolean): Track? {
        val w = wanted(rest)
        return SongMatch.best(listOf(rest, w.words) + spoken(text).map { wanted(it).words }, songs, sure, part, w.by)
    }

    /** A child's request for music, or null when the words are about something else. [songs] are the ones on the watch. */
    fun understand(text: String, tokens: List<String>, songs: List<Track>): RouteResult.Local? {
        INDEX[key(tokens)]?.let { return RouteResult.Local(reply(it), it) }
        val (verb, rest) = request(tokens) ?: return null
        if (rest.none { it in NOUNS }) {
            if (verb in TITLE_VERBS && rest == listOf("something")) return play(null)
            return null
        }
        if (verb == null && (rest.size > 2 || PhraseTable.opens(rest)) || "game" in rest || "games" in rest) return null
        find(text, rest, songs, sure = true, part = true)?.let { return play(it) }
        if (namesNothing(rest)) return play(null)
        return if (verb in TITLE_VERBS) notFound() else null
    }

    /**
     * "Play dinosaur stomp" or "play the dumplings", with no "song" in it: a song on the watch with that title, artist,
     * album or file name. A name that nothing matches gets an honest answer, unless it may be a game.
     */
    fun named(text: String, tokens: List<String>, songs: List<Track>): RouteResult.Local? {
        val (verb, rest) = request(tokens) ?: return null
        if (verb !in TITLE_VERBS || rest.isEmpty()) return null
        val playtime = tokens.any { it in PLAYTIME }
        val telling = !namesNothing(rest)
        find(text, rest, songs, sure = false, part = telling && !playtime && (verb in PLAY_VERBS || verb == "put on"))?.let { return play(it) }
        return if (telling && !playtime && verb in PLAY_VERBS) notFound() else null
    }

    /** The words may name a song, so the songs must have been read before they are looked through. */
    fun mayName(text: String): Boolean = request(SpeechText.clean(text))?.first in TITLE_VERBS

    /** What the chat understood to be a request for music: [query] is what was asked for, or blank for any song. */
    fun asked(query: String, songs: List<Track>): RouteResult.Local {
        val tokens = SpeechText.clean(query)
        val rest = request(tokens)?.second ?: return play(null)
        if (namesNothing(rest)) return play(null)
        return find(query, rest, songs, sure = rest.any { it in NOUNS }, part = true)?.let { play(it) } ?: notFound()
    }

    /** The words after the verb with a friend's name left on, for a title that ends in one ("Dancing Bear"). */
    private fun spoken(text: String): List<List<String>> = listOfNotNull(request(SpeechText.withNames(text))?.second)

    private fun play(song: Track?) = RouteResult.Local(HERE, LocalEffect.PlaySong(song?.id))

    private fun notFound() = RouteResult.Local(NOT_FOUND, null)

    private val YES = setOf("yes", "yeah", "yep", "yup", "yes ok", "yes okay", "ok", "okay", "sure", "yay", "go on", "yes you can", "yes do it", "do it", "yes play something", "yes play a song", "yes something else", "something else")
    private val NO = setOf("no", "nope", "nah", "no thanks", "no thank you")

    /** The answer to "shall I play something else?", or null when the child talks about something new. */
    fun answer(text: String): RouteResult.Local? = when (SpeechText.words(text).joinToString(" ").removePrefix("please ").removeSuffix(" please")) {
        in YES, "please" -> play(null)
        in NO -> RouteResult.Local("Okay!", null)
        else -> null
    }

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

/** Finds the song a child means from a title, an artist, an album or a file name said roughly right. */
internal object SongMatch {
    /** Words too common to choose a song by. */
    val SMALL = setOf(
        "with", "and", "of", "to", "in", "on", "it", "is", "i", "you", "we", "me", "us", "at", "for", "from", "by", "one", "be", "do", "not",
        "a", "an", "the", "my", "your", "some", "any", "that", "this", "song", "songs", "music", "tune", "track", "called", "named",
    )
    /** Words that may be left out of a name said by itself. */
    private val LIGHT = setOf("a", "an", "the", "my", "your", "some", "any", "that", "this", "song", "songs", "music", "tune", "track", "by")
    private val LABELS = setOf("official", "video", "audio", "lyrics", "lyric", "hd")
    private val BRACKETS = Regex("\\([^)]*\\)|\\[[^]]*]")
    private val BETWEEN_ARTISTS = Regex("[,;/&+]|\\b(?:feat|ft|featuring|with|and|vs)\\b\\.?", RegexOption.IGNORE_CASE)
    /** What taggers write when they do not know: never a reason to call two songs the same artist's. */
    private val NOBODY = setOf("various", "various artists", "unknown", "unknown artist")
    private const val SAME_WORD = 0.72
    private const val SAME_NAME = 0.8

    private enum class Kind(val bonus: Double) { TITLE(0.3), ARTIST(0.2), ALBUM(0.1), FILE(0.0), TOGETHER(0.0) }
    private class Name(val kind: Kind, val words: List<String>)

    private fun names(t: Track): List<Name> {
        val full = SpeechText.words(t.title)
        val title = SpeechText.words(t.title.replace(BRACKETS, " ")).ifEmpty { full }.filterNot { it in LABELS }
        val out = mutableListOf(Name(Kind.TITLE, title), Name(Kind.TITLE, full), Name(Kind.ALBUM, SpeechText.words(t.album)))
        artists(t.artist).mapTo(out) { Name(Kind.ARTIST, it) }
        out += Name(Kind.TOGETHER, title + SpeechText.words(t.artist))
        // a parent's songs are stored under an id, which is not a name
        if (TrackList.isAudio(t.id) && SongLibrary.idOf(t.id) == null) out += Name(Kind.FILE, SpeechText.words(t.id.substringBeforeLast('.')))
        return out.filter { it.words.isNotEmpty() }
    }

    /** Everyone an artist tag names, all together first: "The Dumplings feat. Zed" is also the Dumplings and Zed. */
    private fun artists(tag: String): List<List<String>> =
        (listOf(tag) + tag.split(BETWEEN_ARTISTS)).map { SpeechText.words(it) }.filter { it.isNotEmpty() && it.joinToString(" ") !in NOBODY }.distinct()

    fun sameArtist(a: String, b: String): Boolean {
        fun keys(tag: String) = artists(tag).map { w -> w.filterNot { it == "the" }.ifEmpty { w }.joinToString("") }
        return keys(a).any { it in keys(b) }
    }

    /**
     * The song that best fits one of the ways the request can be read, or null. With [sure] the child said "song", so any
     * one telling word is enough; without it most of the name must be there, as "play outside" may not be about music.
     * With [part] a run of words from a name is enough too. With [by] the child named who made it, not a title.
     */
    fun best(said: List<List<String>>, songs: List<Track>, sure: Boolean, part: Boolean = false, by: Boolean = false): Track? {
        var best: Track? = null
        var top = 0.0
        for (song in songs) for (name in names(song)) {
            // an artist is sometimes written into the title, but a title that only resembles one is not it
            val loose = !by || name.kind == Kind.ARTIST
            val score = (said.maxOfOrNull { score(it, name.words, sure, part, loose) } ?: 0.0)
            val rank = if (score <= 0.0) 0.0 else score + name.kind.bonus + if (by && name.kind == Kind.ARTIST) 20.0 else 0.0
            if (rank > top) { top = rank; best = song }
        }
        return best
    }

    /** 8 to 10 for the whole name, 5 to 6 for a part of it, up to 4 for enough of its words, 0 for a different one. */
    private fun score(said: List<String>, name: List<String>, sure: Boolean, part: Boolean, loose: Boolean): Double {
        val a = telling(said, sure)
        val b = telling(name, sure)
        if (a.isEmpty() || b.isEmpty()) return 0.0
        // the recogniser may split or join words, so the letters are compared as a whole too
        val whole = maxOf(alike(a.joinToString(""), b.joinToString("")), alike(bare(said), bare(name)))
        if (whole >= SAME_NAME) return whole * 10
        if (part && a.any { it !in SMALL }) {
            val run = run(a.joinToString(""), name.filterNot { it in LIGHT }, a.size + 2)
            if (run >= SAME_NAME) return 5 + run
        }
        if (!loose) return 0.0
        val heard = a.count { w -> b.any { alike(w, it) >= SAME_WORD } }.toDouble() / a.size
        val covered = b.count { w -> a.any { alike(w, it) >= SAME_WORD } }.toDouble() / b.size
        if (!sure && a.none { w -> w !in SMALL && b.any { alike(w, it) >= SAME_WORD } }) return 0.0
        if (heard < 0.6 || covered < (if (sure) 0.2 else 0.6)) return 0.0
        return (heard + covered) * 2
    }

    private fun bare(words: List<String>) = words.filterNot { it == "the" }.joinToString("")

    /** How well [letters] fit the likest run of neighbouring words, up to [longest] of them. */
    private fun run(letters: String, name: List<String>, longest: Int): Double {
        if (letters.length < 3) return 0.0
        var top = 0.0
        for (i in name.indices) {
            var joined = ""
            for (j in i until minOf(name.size, i + longest)) { joined += name[j]; top = maxOf(top, alike(letters, joined)) }
        }
        return top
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
