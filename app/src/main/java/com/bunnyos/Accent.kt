package com.bunnyos

import android.content.Context
import androidx.compose.runtime.mutableIntStateOf
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** One accent colour with the tints derived from it. Every value is opaque ARGB. */
class AccentTints(
    val base: Int,
    /** Lit facet of moulded parts. */
    val lit: Int,
    /** Shaded facet and cast shadows. */
    val shade: Int,
    /** A pressed button. */
    val pressed: Int,
    /** A pale wash of the hue, for soft surfaces. */
    val soft: Int,
    /** A pale glint on the accent's edge (text shadows). */
    val glint: Int,
)

/**
 * The one user-chosen accent colour. Everything that used to be hard-coded orange reads from
 * here; the value is Compose state, so any draw or composition that reads it repaints when the
 * accent changes. Saved in SharedPreferences.
 */
object Accent {
    const val DEFAULT = 0xFFFF5A1F.toInt()
    /** Pearly mint that the bunny wears as a rainbow sheen; Rose turns the cat's bib minty. */
    const val SORBET = 0xFF86E8CD.toInt()
    const val ROSE = 0xFFFF9EBF.toInt()
    const val CHERRY = 0xFFFF4D5E.toInt()
    /**
     * The colours of the picker, with the name each is known by. Rainbow order: red, orange, yellow, green, teal, blue,
     * purple, pink, then the neutrals; light to dark within each. The colour itself is saved, never its place here.
     */
    private val named = listOf(
        "Cherry" to CHERRY,
        "Vanilla" to 0xFFFFDBAD.toInt(),
        "Peach" to 0xFFFFB388.toInt(),
        "Orange" to DEFAULT,
        "Honey" to 0xFFFFD36C.toInt(),
        "Green" to 0xFF2FAE5B.toInt(),
        "Sorbet" to SORBET,
        "Sky" to 0xFF85CEFF.toInt(),
        "Blue" to 0xFF2E7DE6.toInt(),
        "Lilac" to 0xFFC3A3FA.toInt(),
        "Violet" to 0xFF8E5BE8.toInt(),
        "Rose" to ROSE,
    )
    val choices = named.map { it.second }.toIntArray()

    /** Colours that were once choices; a saved one snaps to the nearest choice that is left. */
    private val retired = listOf(
        "Amber" to 0xFFF2A81D.toInt(),
        "Teal" to 0xFF14A6A6.toInt(),
        "Pink" to 0xFFEE4C8B.toInt(),
        "Red" to 0xFFD6343A.toInt(),
        "Mint" to 0xFF7CDEC3.toInt(),
        "Coral" to 0xFFFF5946.toInt(),
        "Slate" to 0xFF749BBB.toInt(),
        "Cocoa" to 0xFFBE896E.toInt(),
    )

    /**
     * Retired choices that move to a given one rather than the nearest: Cocoa was a brown, and Cherry took its place;
     * Coral stays the Orange it was a twin of, though Cherry is now about as near.
     */
    private val replaced = mapOf(0xFFBE896E.toInt() to CHERRY, 0xFFFF5946.toInt() to DEFAULT)

    /** Furthest (CIELAB) a saved colour may be from a choice and still become it; else the default. */
    private const val NEAR = 45.0

    /** [color] if it is a choice, else the nearest choice, else [DEFAULT] when none is near. */
    fun snap(color: Int): Int {
        if (color in choices) return color
        replaced[color]?.let { return it }
        val best = choices.minByOrNull { distance(color, it) } ?: return DEFAULT
        return if (distance(color, best) <= NEAR) best else DEFAULT
    }

    internal fun distance(a: Int, b: Int): Double {
        val (l1, a1, b1) = lab(a); val (l2, a2, b2) = lab(b)
        return Math.sqrt((l1 - l2) * (l1 - l2) + (a1 - a2) * (a1 - a2) + (b1 - b2) * (b1 - b2))
    }

    private fun lab(c: Int): Triple<Double, Double, Double> {
        fun lin(v: Int): Double { val x = v / 255.0; return if (x <= 0.04045) x / 12.92 else Math.pow((x + 0.055) / 1.055, 2.4) }
        val r = lin((c shr 16) and 0xFF); val g = lin((c shr 8) and 0xFF); val b = lin(c and 0xFF)
        fun t(v: Double) = if (v > 0.008856) Math.cbrt(v) else 7.787 * v + 16.0 / 116.0
        val x = t((0.4124 * r + 0.3576 * g + 0.1805 * b) / 0.95047)
        val y = t(0.2126 * r + 0.7152 * g + 0.0722 * b)
        val z = t((0.0193 * r + 0.1192 * g + 0.9505 * b) / 1.08883)
        return Triple(116.0 * y - 16.0, 500.0 * (x - y), 200.0 * (y - z))
    }

    /** The name of a choice, or an empty string for a colour that is not one of them. */
    fun nameOf(color: Int): String = named.firstOrNull { it.second == color }?.first.orEmpty()

    private const val PREFS = "bunnyos_accent"
    private const val KEY = "accent"
    private val state = mutableIntStateOf(DEFAULT)
    private var cache = tints(DEFAULT)

    /** The chosen colour; reading it subscribes the reader to changes. */
    val base: Int get() = state.intValue
    val lit: Int get() = tints().lit
    val shade: Int get() = tints().shade
    val pressed: Int get() = tints().pressed
    val soft: Int get() = tints().soft
    val glint: Int get() = tints().glint

    /** White while it keeps a contrast of 3:1 with [background]; ink on lighter colours. */
    fun onColor(background: Int): Int =
        if (1.05 / (luminance(background) + 0.05) >= 3.0) 0xFFFFFFFF.toInt() else 0xFF1E1B19.toInt()

    /** Text and icons on the accent colour itself. */
    val onBase: Int get() = onColor(state.intValue)

    /** WCAG contrast ratio of two opaque colours, 1 to 21. */
    fun contrast(a: Int, b: Int): Double {
        val la = luminance(a); val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    private fun luminance(c: Int): Double {
        fun lin(v: Int): Double { val x = v / 255.0; return if (x <= 0.03928) x / 12.92 else Math.pow((x + 0.055) / 1.055, 2.4) }
        return 0.2126 * lin((c shr 16) and 0xFF) + 0.7152 * lin((c shr 8) and 0xFF) + 0.0722 * lin(c and 0xFF)
    }

    private fun tints(): AccentTints {
        val b = state.intValue
        val c = cache
        if (c.base == b) return c
        return tints(b).also { cache = it }
    }

    /** Loads the saved choice once at start-up (safe to call again from any entry point). */
    fun load(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val stored = if (prefs.contains(KEY)) prefs.getInt(KEY, DEFAULT) else migrated(context.applicationContext)
        val saved = snap(stored)
        if (saved != stored && prefs.contains(KEY)) prefs.edit().putInt(KEY, saved).apply()
        if (saved != state.intValue) state.intValue = saved
    }

    /** Friends used to have their own colour: the one the current Friend wore becomes the system colour. */
    private fun migrated(context: Context): Int {
        val friends = context.getSharedPreferences("bunnyos_friends", Context.MODE_PRIVATE)
        val color = fromFriendColour(friends.getString("current", null), friends.getString(friends.getString("current", null) + ".coat", null))
        if (color == null) return DEFAULT
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY, color).apply()
        return color
    }

    /** The system colour for a Friend's saved colour name (or, if none was saved, the animal's own). */
    fun fromFriendColour(animal: String?, saved: String?): Int? {
        val name = saved ?: when (animal) {
            "BUNNY", "HOPPER" -> "SORBET"; "CAT" -> "ROSE"; "BEAR" -> "SKY"; "WOLF" -> "SLATE"; "CUB" -> "VANILLA"
            "CALICO" -> "PEACH"; "PEAR", "FOX" -> "LILAC"; "SPROUT" -> "CORAL"
            else -> return null
        }
        val hex = (named + retired).firstOrNull { it.first.equals(name, ignoreCase = true) && it.second != DEFAULT }?.second
        return hex?.let { snap(it) }
    }

    /** Draws in [color] without saving it. The watch face export needs every colour, also those no longer offered. */
    internal fun paint(color: Int) { state.intValue = color }

    /** Applies and saves a new accent; the app repaints with it at once, and the watch face follows. */
    fun choose(context: Context, color: Int) {
        val c = snap(color)
        state.intValue = c
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY, c).apply()
        com.bunnyos.faces.FaceChoiceService.send(context)
    }

    /** Tints derived from the hue: lit and shaded facets, a pressed state and pale washes. */
    fun tints(base: Int): AccentTints {
        if (base == DEFAULT) return AccentTints(DEFAULT, 0xFFFF8A52.toInt(), 0xFFD23F0B.toInt(), 0xFFB93509.toInt(), 0xFFFFD9C7.toInt(), 0xFFFFC09A.toInt())
        val hsl = toHsl(base)
        val (h, s, l) = hsl
        return AccentTints(
            base = base,
            lit = fromHsl(h + 3f, s, l + 0.10f),
            shade = fromHsl(h, s * 0.9f, l - 0.13f),
            pressed = fromHsl(h, s * 0.9f, l - 0.19f),
            soft = fromHsl(h, max(s, 0.5f), 0.88f),
            // a grey has no hue to wash with, and a glint is never darker than a near-white base
            glint = fromHsl(h, if (s == 0f) 0f else max(s, 0.5f), if (l > 0.9f) l else 0.80f),
        )
    }

    internal fun toHsl(c: Int): Triple<Float, Float, Float> {
        val r = (c shr 16 and 255) / 255f; val g = (c shr 8 and 255) / 255f; val b = (c and 255) / 255f
        val mx = max(r, max(g, b)); val mn = min(r, min(g, b))
        val l = (mx + mn) / 2f
        val d = mx - mn
        if (d == 0f) return Triple(0f, 0f, l)
        val s = d / (1f - abs(2f * l - 1f))
        val h = when (mx) {
            r -> ((g - b) / d).mod(6f)
            g -> (b - r) / d + 2f
            else -> (r - g) / d + 4f
        } * 60f
        return Triple(h, s, l)
    }

    internal fun fromHsl(h0: Float, s: Float, l0: Float): Int {
        val h = h0.mod(360f); val l = l0.coerceIn(0f, 1f); val sat = s.coerceIn(0f, 1f)
        val c = (1f - abs(2f * l - 1f)) * sat
        val x = c * (1f - abs((h / 60f).mod(2f) - 1f))
        val m = l - c / 2f
        val (r, g, b) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        fun ch(v: Float) = ((v + m) * 255f).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
    }
}
