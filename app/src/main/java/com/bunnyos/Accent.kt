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
    /** The swatches of the picker, default first. */
    val choices = intArrayOf(
        DEFAULT,
        0xFFF2A81D.toInt(),
        0xFF2FAE5B.toInt(),
        0xFF14A6A6.toInt(),
        0xFF2E7DE6.toInt(),
        0xFF8E5BE8.toInt(),
        0xFFEE4C8B.toInt(),
        0xFFD6343A.toInt(),
    )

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

    private fun tints(): AccentTints {
        val b = state.intValue
        val c = cache
        if (c.base == b) return c
        return tints(b).also { cache = it }
    }

    /** Loads the saved choice once at start-up (safe to call again from any entry point). */
    fun load(context: Context) {
        val saved = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY, DEFAULT)
        if (saved != state.intValue) state.intValue = saved
    }

    /** Applies and saves a new accent; the app repaints with it at once. */
    fun choose(context: Context, color: Int) {
        state.intValue = color
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY, color).apply()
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
            glint = fromHsl(h, max(s, 0.5f), 0.80f),
        )
    }

    private fun toHsl(c: Int): Triple<Float, Float, Float> {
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

    private fun fromHsl(h0: Float, s: Float, l0: Float): Int {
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
