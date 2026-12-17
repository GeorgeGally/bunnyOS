package com.bunnyos.friends.face

import java.text.Normalizer

/** Channels of a mouth shape. Widths are relative to the resting smile, heights are in model units. */
internal object Mouth {
    const val WIDTH = 0
    /** Gap between the lips. */
    const val OPEN = 1
    /** How far the corners are pulled up. */
    const val CORNER = 2
    /** Where the corners sit between the lips: 0 is a flat-topped grin, .5 an ellipse. */
    const val MID = 3
    /** How much of the character's own resting lip line is left. */
    const val NEUTRAL = 4
    /** Lips pushed forward. */
    const val PUCKER = 5
    const val TEETH = 6
    const val TONGUE = 7
    /** Muzzle stretch that makes room for an open mouth. */
    const val JAW = 8
    const val COUNT = 9

    /** The distance each channel covers between the most different shapes; limits are relative to it. */
    val range = FloatArray(COUNT) { c -> Viseme.entries.maxOf { it.shape[c] } - Viseme.entries.minOf { it.shape[c] } }

    /** out = a + (b - a) * k. [out] may be either input. */
    fun blend(a: FloatArray, b: FloatArray, k: Float, out: FloatArray) {
        for (c in 0 until COUNT) out[c] = a[c] + (b[c] - a[c]) * k
    }
}

/** The mouth shapes a friend can make. [REST] is each character's own smile. */
internal enum class Viseme(
    width: Float, open: Float, corner: Float, mid: Float, neutral: Float,
    pucker: Float, teeth: Float, tongue: Float, jaw: Float,
) {
    REST(1f, 0f, 0f, .5f, 1f, 0f, 0f, 0f, 0f),
    /** M, B, P. */
    CLOSED(.8f, 0f, 0f, .5f, .1f, 0f, 0f, 0f, 0f),
    A(1.2f, .235f, 0f, .42f, .2f, 0f, 0f, 1f, 1f),
    E(1.42f, .11f, .012f, .4f, .15f, 0f, 0f, 0f, .4f),
    I(1.05f, .048f, .03f, .35f, .3f, 0f, 0f, 0f, .15f),
    O(.68f, .175f, 0f, .5f, 0f, .6f, 0f, .85f, .75f),
    U(.42f, .08f, 0f, .5f, 0f, 1f, 0f, 0f, .3f),
    /** F, V: upper teeth over a narrow slit. */
    FV(1.05f, .062f, .008f, .25f, .1f, 0f, 1f, 0f, .15f),
    /** The happy open smile. */
    SMILE(1.45f, .17f, .04f, .08f, .1f, 0f, 0f, 1f, .7f);

    val shape = floatArrayOf(width, open, corner, mid, neutral, pucker, teeth, tongue, jaw)

    /** Lips must visibly meet for these, however short the sound is. */
    val closure get() = this == CLOSED || this == FV
}

/** One mouth shape of a word: how strongly it is made and how long it lasts next to its neighbours. */
internal data class Hit(val viseme: Viseme, val weight: Float = 1f, val beats: Float = 1f)

/** Turns spelling, or real phonemes when a voice supplies them, into mouth shapes. */
internal object VisemeMapper {
    private val a = Hit(Viseme.A, beats = 1.6f)
    private val e = Hit(Viseme.E, beats = 1.6f)
    private val i = Hit(Viseme.I, beats = 1.5f)
    private val o = Hit(Viseme.O, beats = 1.6f)
    private val u = Hit(Viseme.U, beats = 1.5f)
    private val schwa = Hit(Viseme.E, .6f, 1.1f)
    private val lips = Hit(Viseme.CLOSED, beats = .9f)
    private val teeth = Hit(Viseme.FV, beats = .9f)
    /** Tongue consonants barely move the lips. */
    private val tongue = Hit(Viseme.I, .7f, .7f)
    private val back = Hit(Viseme.E, .35f, .7f)
    private val hush = Hit(Viseme.U, .75f, .9f)
    private val glide = Hit(Viseme.U, .9f, .8f)
    private val r = Hit(Viseme.U, .6f, .7f)
    private val th = Hit(Viseme.FV, .6f, .8f)

    private val ay = listOf(e, i)
    private val eye = listOf(a, i)
    private val oh = listOf(o, u)
    private val ow = listOf(a, u)
    private val oy = listOf(o, i)

    /** Spellings, longest first when matching. Single letters are the fallback. */
    private val spelling: Map<String, List<Hit>> = buildMap {
        fun put(hits: List<Hit>, vararg keys: String) = keys.forEach { put(it, hits) }
        put(ay, "eigh", "ai", "ay", "ey")
        put(eye, "igh")
        put(listOf(hush, schwa, tongue), "tion", "sion")
        put(listOf(o), "ough", "augh", "au", "aw", "o", "or")
        put(listOf(i), "ee", "ea", "ei", "ie", "i", "y")
        put(listOf(u), "you", "oo", "ew", "ue", "ui", "u")
        put(ow, "ou", "ow")
        put(oh, "oa", "oe")
        put(oy, "oi", "oy")
        put(listOf(a), "a", "ar")
        put(listOf(e), "e")
        put(listOf(schwa, r), "er", "ir", "ur")
        put(listOf(lips), "b", "m", "p", "bb", "mm", "pp", "mb")
        put(listOf(teeth), "f", "v", "ff", "ph")
        put(listOf(th), "th")
        put(listOf(hush), "sh", "ch", "tch", "dge", "j")
        put(listOf(glide), "w", "wh", "qu")
        put(listOf(r), "r", "rr", "wr")
        put(listOf(tongue), "d", "t", "n", "s", "z", "l", "c", "x", "dd", "tt", "nn", "ss", "zz", "ll", "kn")
        put(listOf(back), "g", "k", "q", "h", "ck", "ng", "nk", "gg")
    }
    private val longest = spelling.keys.maxOf { it.length }

    private val digits = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine")
    private const val VOWELS = "aeiouy"

    /** Mouth shapes for one written word. A heuristic for English spelling; it ignores punctuation. */
    fun word(text: String): List<Hit> {
        val w = buildString {
            for (c in Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)) when {
                c in '0'..'9' -> append(digits[c - '0'])
                c.isLetter() -> append(c)
            }
        }
        when (w) {
            "" -> return emptyList()
            "i" -> return eye
            "one" -> return listOf(glide, a, tongue)
            "two" -> return listOf(tongue, u)
            "eye" -> return eye
        }
        val out = mutableListOf<Hit>()
        // "my", "fly": a closing y with no other vowel says "eye"
        val lastVowel = w.indexOfFirst { it in VOWELS }
        val sayEye = w.last() == 'y' && w.length > 1 && lastVowel == w.lastIndex
        // "me", "she": the closing e is said; "time", "home": it is silent and lengthens the vowel before
        val onlyE = w.last() == 'e' && lastVowel == w.lastIndex
        val silent = w.length > 2 && w.last() == 'e' && !onlyE && w[w.length - 2] !in VOWELS
        val end = if (silent) w.length - 1 else w.length
        val long = if (silent && w.length > 3 && w[w.length - 3] in VOWELS && w[w.length - 4] !in VOWELS ||
            silent && w.length == 3) w.length - 3 else -1
        var at = 0
        while (at < end) {
            if (at == long) {
                out += when (w[at]) { 'a' -> ay; 'i', 'y' -> eye; 'o' -> oh; 'u' -> listOf(u); else -> listOf(i) }
                at++
                continue
            }
            if (at == w.lastIndex && sayEye) { out += eye; break }
            if (at == w.lastIndex && onlyE && w != "the") { out += i; break }
            var n = minOf(longest, end - at)
            while (n > 0 && w.substring(at, at + n) !in spelling) n--
            // a letter from another alphabet still opens the mouth a little
            if (n == 0) { out += schwa; at++ } else { out += spelling.getValue(w.substring(at, at + n)); at += n }
        }
        return out
    }

    /** ARPAbet is upper case and IPA lower case, so one table serves both. */
    private val phonemes: Map<String, List<Hit>> = buildMap {
        fun put(hits: List<Hit>, keys: String) = keys.split(' ').forEach { put(it, hits) }
        put(listOf(a), "AA AE AH a ɑ æ ʌ ɐ ɑː")
        put(listOf(schwa), "AX ə")
        put(listOf(schwa, r), "ER AXR ɝ ɚ ɜ ɜː")
        put(listOf(e), "EH e ɛ")
        put(listOf(i), "IY IH IX i ɪ iː y")
        put(listOf(o), "AO ɔ ɒ o ɔː")
        put(listOf(u), "UW UH UX u ʊ uː")
        put(ay, "EY eɪ"); put(eye, "AY aɪ"); put(oh, "OW oʊ əʊ"); put(ow, "AW aʊ"); put(oy, "OY ɔɪ")
        put(listOf(lips), "B M P EM b m p")
        put(listOf(teeth), "F V f v")
        put(listOf(th), "TH DH θ ð")
        put(listOf(hush), "SH ZH CH JH ʃ ʒ tʃ dʒ")
        put(listOf(glide), "W WH w ʍ")
        put(listOf(r), "R r ɹ ɾ")
        put(listOf(tongue), "D T N S Z L Y DX EL EN d t n s z l j ɫ")
        put(listOf(back), "G K NG HH Q g ɡ k ŋ h ʔ x")
        put(listOf(Hit(Viseme.REST, beats = 2f)), "SIL SP PAU _ |")
    }

    /** One phoneme, ARPAbet ("AY1") or IPA ("ˈaɪ"). Unknown symbols give nothing. */
    fun phoneme(symbol: String): List<Hit> {
        val bare = symbol.trim().filter { it !in "ˈˌ͜͡." && !it.isDigit() }
        return phonemes[bare] ?: phonemes[bare.removeSuffix("ː")] ?: emptyList()
    }
}
