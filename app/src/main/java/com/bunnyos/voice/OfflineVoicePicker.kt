package com.bunnyos.voice

/** What the picker needs to know about an installed engine voice; plain data so it can be tested off the watch. */
internal data class VoiceInfo(
    val name: String,
    val language: String,
    val country: String,
    val quality: Int,
    val network: Boolean,
    val notInstalled: Boolean,
)

/**
 * Chooses among the offline voices the watch has. The best-sounding come first: higher engine quality, neural
 * or "enhanced" names, American then British English; legacy, formant or "compact" voices (the flat robotic
 * ones) go last, and so do men's voices: a Friend is small and cute. Voices that need the network or are not installed are never used.
 */
internal object OfflineVoicePicker {
    private val GOOD = Regex("neural|enhanced|premium|studio|wavenet", RegexOption.IGNORE_CASE)
    private val ROBOTIC = Regex("legacy|espeak|flite|formant|compact|robot|pico", RegexOption.IGNORE_CASE)

    /** Google's English voices do not say whether they are a man's; these codes are. */
    private val MAN = Regex("-x-(?:iol|iom|tpd|gbb|gbd|rjs|aub|aud|end|ene)\\b|(?<!fe)male", RegexOption.IGNORE_CASE)

    fun score(v: VoiceInfo): Int {
        var s = v.quality
        if (GOOD.containsMatchIn(v.name)) s += 60
        if (ROBOTIC.containsMatchIn(v.name)) s -= 250
        if (MAN.containsMatchIn(v.name)) s -= 150
        if (v.name.endsWith("-local")) s += 5
        s += when (v.country.uppercase()) { "US" -> 20; "GB" -> 12; else -> 0 }
        return s
    }

    /** Offline English voices, best first; ties broken by name so a slot is always the same voice. */
    fun rank(all: List<VoiceInfo>): List<VoiceInfo> =
        all.filter { !it.network && !it.notInstalled && it.language.equals("en", ignoreCase = true) }
            .sortedWith(compareByDescending<VoiceInfo> { score(it) }.thenBy { it.name })

    /** The voices friends share out: only those close to the best, so no friend gets a clearly worse one. */
    fun pool(ranked: List<VoiceInfo>, within: Int = 60): List<VoiceInfo> {
        val best = ranked.firstOrNull()?.let(::score) ?: return emptyList()
        return ranked.filter { score(it) >= best - within }
    }

    fun pick(pool: List<VoiceInfo>, slot: Int): VoiceInfo? =
        if (pool.isEmpty()) null else pool[slot.coerceAtLeast(0) % pool.size]
}
