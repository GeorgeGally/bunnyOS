package com.bunnyos.voice

/** Cuts a long reply (a bedtime story) into pieces of whole sentences, so each is fetched and played in turn and none is cut off. */
internal object SpokenText {
    /** What the gateway says in one go. A reply this short is one piece. */
    const val WHOLE = 240
    /** About thirteen seconds of slow speech, well inside the player's buffer. */
    const val PIECE = 170

    private val sentenceEnd = Regex("(?<=[.!?]|[.!?][\"'\u201d\u2019])\\s+")

    fun pieces(text: String): List<String> {
        val clean = text.trim()
        if (clean.length <= WHOLE) return listOf(clean)
        val out = ArrayList<String>()
        for (part in clean.split(sentenceEnd).flatMap(::fit)) {
            val last = out.lastOrNull()
            if (last != null && last.length + 1 + part.length <= PIECE) out[out.lastIndex] = "$last $part" else out += part
        }
        return out
    }

    /** A sentence too long for one piece breaks after a comma, or else between words. */
    private fun fit(sentence: String): List<String> {
        val out = ArrayList<String>()
        var rest = sentence.trim()
        while (rest.length > PIECE) {
            val comma = rest.lastIndexOf(", ", PIECE - 1)
            val at = if (comma > PIECE / 3) comma + 1 else rest.lastIndexOf(' ', PIECE).takeIf { it > 0 } ?: PIECE
            out += rest.substring(0, at).trim()
            rest = rest.substring(at).trim()
        }
        if (rest.isNotEmpty()) out += rest
        return out
    }
}
