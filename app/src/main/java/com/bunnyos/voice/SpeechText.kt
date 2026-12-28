package com.bunnyos.voice

import java.text.Normalizer
import java.util.Locale

/** Turns what the recogniser heard into plain lowercase words that phrase tables can match exactly. */
internal object SpeechText {
    private val NUMBER_WORDS: Map<String, Int> = mapOf(
        "zero" to 0, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7,
        "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13,
        "fourteen" to 14, "fifteen" to 15, "sixteen" to 16, "seventeen" to 17, "eighteen" to 18,
        "nineteen" to 19, "twenty" to 20, "thirty" to 30, "forty" to 40, "fourty" to 40, "fifty" to 50,
        "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90,
    )
    private val CONTRACTIONS: Map<String, List<String>> = mapOf(
        "whats" to listOf("what", "is"), "hows" to listOf("how", "is"), "whos" to listOf("who", "is"),
        "wheres" to listOf("where", "is"), "thats" to listOf("that", "is"), "im" to listOf("i", "am"),
        "youre" to listOf("you", "are"), "dont" to listOf("do", "not"), "lets" to listOf("let", "us"),
        "gonna" to listOf("going", "to"), "wanna" to listOf("want", "to"), "gotta" to listOf("got", "to"),
        "cant" to listOf("can", "not"),
    )

    /** Hesitations and softeners that never change the meaning, dropped wherever they appear. */
    private val DROP = setOf(
        "um", "uh", "uhm", "umm", "er", "erm", "hmm", "hm", "ah", "ahh", "oh", "mm", "please", "pls", "plz",
        "just", "really", "now", "then", "so", "well", "kindly", "actually", "again", "today", "right",
    )
    private val DROP_PHRASES: List<List<String>> = listOf(
        listOf("i", "would", "like", "you", "to"), listOf("i", "want", "you", "to"),
        listOf("can", "you"), listOf("could", "you"), listOf("would", "you"), listOf("will", "you"),
        listOf("for", "me", "please"), listOf("for", "me"),
    ).sortedByDescending { it.size }

    /** Said before the request ("hey bunny, ...") or after it; only dropped when something else remains. */
    private val WAKE = setOf("hey", "hi", "hello", "hiya", "ok", "okay", "yo")
    private val ADDRESS = setOf(
        "bunny", "cat", "kitty", "bear", "wolf", "cub", "calico", "pear", "sprout", "fox", "friend", "buddy", "pal",
    )
    private val OWNED = setOf("my", "the", "your")
    private const val MAX_WORDS = 14

    private val ACCENTS = Regex("\\p{M}+")

    /** Lowercase words, accents off, with contractions opened, digits split from letters and number words as digits. */
    fun words(raw: String): List<String> {
        val flat = Normalizer.normalize(raw.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(ACCENTS, "").replace("&", " and ").replace('\u2019', '\'').replace("'", "")
            .replace(Regex("(?<=\\d)(?=[a-z])|(?<=[a-z])(?=\\d)"), " ")
            .replace(Regex("[^a-z0-9]+"), " ").trim()
        if (flat.isEmpty()) return emptyList()
        val opened = flat.split(' ').flatMap { CONTRACTIONS[it] ?: listOf(it) }
        return meridiem(numbers(opened))
    }

    /** "twenty five" -> "25", "seven oh five" -> "7", "05", "a hundred" is left alone. */
    private fun numbers(words: List<String>): List<String> {
        val out = ArrayList<String>()
        var i = 0
        while (i < words.size) {
            val first = NUMBER_WORDS[words[i]]
            if (first == null) {
                out += words[i++]
                continue
            }
            i++
            var value = first
            val next = if (i < words.size) NUMBER_WORDS[words[i]] else null
            if (first in 20..90 && first % 10 == 0 && next != null && next in 1..9) {
                value += next
                i++
            } else if (first in 1..9 && i < words.size && words[i] == "hundred") {
                i++
                value = first * 100
                if (i < words.size && words[i] == "and") i++
                val tens = if (i < words.size) NUMBER_WORDS[words[i]] else null
                if (tens != null && tens >= 20 && tens % 10 == 0) {
                    value += tens
                    i++
                    val unit = if (i < words.size) NUMBER_WORDS[words[i]] else null
                    if (unit != null && unit in 1..9) {
                        value += unit
                        i++
                    }
                } else if (tens != null && tens in 1..19) {
                    value += tens
                    i++
                }
            }
            out += value.toString()
            // "seven oh five" is five past seven.
            if (value in 0..24 && i + 1 < words.size && words[i] == "oh") {
                val minute = NUMBER_WORDS[words[i + 1]] ?: words[i + 1].toIntOrNull()
                if (minute != null && minute in 1..9) {
                    out += "0$minute"
                    i += 2
                }
            }
        }
        return out
    }

    /** "7 p m" -> "7 pm". */
    private fun meridiem(words: List<String>): List<String> {
        val out = ArrayList<String>()
        var i = 0
        while (i < words.size) {
            val w = words[i]
            val numberBefore = out.lastOrNull()?.all { it.isDigit() } == true
            if (numberBefore && (w == "a" || w == "p") && i + 1 < words.size && words[i + 1] == "m") {
                out += w + "m"
                i += 2
            } else out += words[i++]
        }
        return out
    }

    /** The words a phrase table is matched against: noise, softeners and the friend's name removed. */
    fun clean(raw: String): List<String> = clean(words(raw))

    /** Like [clean], but a friend's name at the end stays: it may be the end of a song title. */
    fun withNames(raw: String): List<String> =
        removePhrases(words(raw).filterNot { it in DROP }).let { w -> if (w.firstOrNull() in WAKE) w.drop(1) else w }
            .let { w -> if (w.size > 1 && w.first() in ADDRESS) w.drop(1) else w }

    fun clean(words: List<String>): List<String> {
        var kept = removePhrases(words.filterNot { it in DROP })
        val stripped = ArrayList(kept)
        while (stripped.isNotEmpty() && (stripped.first() in WAKE || stripped.first() in ADDRESS)) stripped.removeAt(0)
        // "my friend", "the friend": a name after one of these is the thing asked for, not who is being spoken to
        while (stripped.isNotEmpty() && stripped.last() in ADDRESS && stripped.getOrNull(stripped.lastIndex - 1) !in OWNED) stripped.removeAt(stripped.lastIndex)
        if (stripped.isEmpty()) {
            // "hello bunny": the greeting is the whole request.
            val noName = kept.filterNot { it in ADDRESS }
            kept = if (noName.isNotEmpty()) noName else kept
        } else kept = stripped
        return kept.fold(ArrayList<String>()) { acc, w ->
            // a stutter is said once, but "ten ten" is a time
            if (acc.lastOrNull() != w || w.length == 2 && w.all { it.isDigit() }) acc.add(w)
            acc
        }
    }

    private fun removePhrases(words: List<String>): List<String> {
        val out = ArrayList<String>()
        var i = 0
        outer@ while (i < words.size) {
            for (p in DROP_PHRASES) {
                if (i + p.size <= words.size && words.subList(i, i + p.size) == p) {
                    i += p.size
                    continue@outer
                }
            }
            out += words[i++]
        }
        return out
    }

    fun tooLong(words: List<String>) = words.size > MAX_WORDS
}
