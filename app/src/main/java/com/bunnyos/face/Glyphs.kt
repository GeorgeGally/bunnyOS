package com.bunnyos.face

import android.graphics.Path
import android.graphics.RectF

/**
 * Monoline numerals in the compass letter family: segments, arcs and rings stroked with round
 * caps and joins. Each glyph lives in a 6 × 10 box (y down). The same paths are drawn on the
 * dial and fat and inflated on the Numbers watch face. Readouts that tick (seconds, stopwatch, timer)
 * use tabular figures: every digit gets the same slot, so nothing shifts when a 1 comes or goes.
 */
object Glyphs {
    private const val SEG = 0
    private const val ARC = 1
    private const val RING = 2
    private const val RBOX = 3

    private class G(val advance: Float, val shift: Float, val prims: Array<FloatArray>)

    private fun seg(ax: Float, ay: Float, bx: Float, by: Float) = floatArrayOf(SEG.toFloat(), ax, ay, bx, by)
    /** Arc from a0 to a1, radians, y-down screen angles (clockwise). */
    private fun arc(cx: Float, cy: Float, r: Float, a0: Float, a1: Float) = floatArrayOf(ARC.toFloat(), cx, cy, r, a0, a1)
    private fun ring(cx: Float, cy: Float, r: Float) = floatArrayOf(RING.toFloat(), cx, cy, r)
    private fun rbox(cx: Float, cy: Float, hw: Float, hh: Float, r: Float) = floatArrayOf(RBOX.toFloat(), cx, cy, hw, hh, r)

    private val digits = arrayOf(
        G(6f, 0f, arrayOf(rbox(3f, 5f, 3f, 5f, 3f))),
        G(3.4f, -1.2f, arrayOf(seg(1.2f, 2.2f, 3.6f, 0f), seg(3.6f, 0f, 3.6f, 10f))),
        G(6f, 0f, arrayOf(arc(3f, 3f, 3f, -3.1f, 0.62f), seg(5.45f, 4.75f, 0f, 10f), seg(0f, 10f, 6f, 10f))),
        G(6f, 0f, arrayOf(arc(3f, 2.6f, 2.6f, -2.8f, 1.5708f), arc(3f, 7.35f, 2.65f, -1.5708f, 2.8f))),
        G(6f, 0f, arrayOf(seg(4.5f, 10f, 4.5f, 0f), seg(4.5f, 0f, 0f, 6.9f), seg(0f, 6.9f, 6f, 6.9f))),
        G(6f, 0f, arrayOf(seg(5.6f, 0f, 0.9f, 0f), seg(0.9f, 0f, 0.6f, 4.5f), arc(3f, 6.85f, 3.15f, -2.3f, 2.6f))),
        G(6f, 0f, arrayOf(ring(3f, 7f, 3f), seg(5.0f, 0f, 0.45f, 5.6f))),
        G(6f, 0f, arrayOf(seg(0f, 0f, 6f, 0f), seg(6f, 0f, 1.9f, 10f))),
        G(6f, 0f, arrayOf(ring(3f, 2.55f, 2.55f), ring(3f, 7.3f, 2.7f))),
        G(6f, 0f, arrayOf(ring(3f, 3f, 3f), seg(5.55f, 4.4f, 1.0f, 10f))),
    )

    /** Compass letters and the decimal point, for coordinates; same strokes as the digits. */
    private val extras = mapOf(
        'N' to G(6f, 0f, arrayOf(seg(0f, 10f, 0f, 0f), seg(0f, 0f, 6f, 10f), seg(6f, 10f, 6f, 0f))),
        'E' to G(5.4f, 0f, arrayOf(seg(5.4f, 0f, 0f, 0f), seg(0f, 0f, 0f, 10f), seg(0f, 10f, 5.4f, 10f), seg(0f, 5f, 4.4f, 5f))),
        'W' to G(7.4f, 0f, arrayOf(seg(0f, 0f, 1.8f, 10f), seg(1.8f, 10f, 3.7f, 3.4f), seg(3.7f, 3.4f, 5.6f, 10f), seg(5.6f, 10f, 7.4f, 0f))),
        'S' to G(6f, 0f, arrayOf(arc(3f, 2.6f, 2.6f, -0.45f, -4.712f), arc(3f, 7.4f, 2.6f, -1.5708f, 2.69f))),
        '.' to G(1.2f, 0f, arrayOf(seg(0.6f, 10f, 0.6f, 10f))),
        'k' to G(4.8f, 0f, arrayOf(seg(0f, 0f, 0f, 10f), seg(4.6f, 4f, 0f, 7.6f), seg(1.6f, 6.4f, 4.8f, 10f))),
        // arithmetic for the games: + − × = ? / and "of", in the same strokes
        '+' to G(5f, 0f, arrayOf(seg(2.5f, 2.5f, 2.5f, 7.5f), seg(0f, 5f, 5f, 5f))),
        '-' to G(5f, 0f, arrayOf(seg(0f, 5f, 5f, 5f))),
        '−' to G(5f, 0f, arrayOf(seg(0f, 5f, 5f, 5f))),
        '×' to G(4.6f, 0f, arrayOf(seg(0.3f, 2.9f, 4.3f, 6.9f), seg(4.3f, 2.9f, 0.3f, 6.9f))),
        '=' to G(5f, 0f, arrayOf(seg(0f, 3.6f, 5f, 3.6f), seg(0f, 6.4f, 5f, 6.4f))),
        '?' to G(5f, 0f, arrayOf(arc(2.5f, 2.6f, 2.5f, 3.1416f, 7.4832f), seg(3.4f, 4.93f, 2.5f, 6.8f), seg(2.5f, 10f, 2.5f, 10f))),
        '/' to G(4.4f, 0f, arrayOf(seg(4.4f, 0f, 0f, 10f))),
        'o' to G(5f, 0f, arrayOf(ring(2.5f, 7.5f, 2.5f))),
        'f' to G(3.6f, 0f, arrayOf(seg(1.2f, 10f, 1.2f, 2.4f), arc(3.2f, 2.4f, 2f, 3.1416f, 4.712f), seg(0f, 4.6f, 3.2f, 4.6f))),
        ' ' to G(2.4f, 0f, arrayOf()),
        'm' to G(7f, 0f, arrayOf(
            seg(0f, 4f, 0f, 10f), arc(1.75f, 5.75f, 1.75f, 3.1416f, 6.2832f), seg(3.5f, 5.75f, 3.5f, 10f),
            arc(5.25f, 5.75f, 1.75f, 3.1416f, 6.2832f), seg(7f, 5.75f, 7f, 10f),
        )),
    )

    private fun glyph(ch: Char): G = extras[ch] ?: digits[ch - '0']

    const val COLON_W = 1.2f

    /** Advance width of a digit in glyph units. */
    fun advance(ch: Char): Float = glyph(ch).advance

    /** Slot width of every digit when figures are tabular. */
    const val TAB_W = 6f

    /** Where a digit's ink starts in its slot: tabular figures centre the narrow 1 in a full slot. */
    private fun inkShift(ch: Char, tabular: Boolean): Float =
        if (tabular && ch == '1') 0.6f else glyph(ch).shift

    private fun adv(ch: Char, tabular: Boolean) = if (tabular && ch.isDigit()) TAB_W else glyph(ch).advance
    private val oval = RectF()

    /** Space between characters; a colon gets more air so its dots never touch the digits. */
    private fun gapAfter(text: String, i: Int, gap: Float, colonGap: Float) =
        if (text[i] == ':' || text.getOrNull(i + 1) == ':') gap * colonGap else gap

    /** Extra air either side of a colon, as a multiple of the normal gap. */
    const val COLON_GAP = 1.7f

    /** Width in glyph units of a string of digits and ':' with `gap` between characters. */
    fun width(text: String, gap: Float, tabular: Boolean = false, colonGap: Float = COLON_GAP): Float {
        var w = 0f
        text.forEachIndexed { i, ch ->
            w += if (ch == ':') COLON_W else adv(ch, tabular)
            if (i < text.length - 1) w += gapAfter(text, i, gap, colonGap)
        }
        return w
    }

    /**
     * Build the stroke path of `text` centred at (cx, cy) with glyph height `h` (pixels).
     * Colons are left out; each one's centre is written to `colonOut` as (x, yTop, yBottom),
     * three floats per colon for as many as fit. Unused slots are set to NaN.
     */
    fun path(out: Path, text: String, cx: Float, cy: Float, h: Float, gap: Float, colonOut: FloatArray? = null, tabular: Boolean = false, colonGap: Float = COLON_GAP) {
        out.reset()
        val k = h / 10f
        var x = cx - width(text, gap, tabular, colonGap) * k / 2f
        val top = cy - h / 2f
        colonOut?.fill(Float.NaN)
        var slot = 0
        text.forEachIndexed { i, ch ->
            if (ch == ':') {
                colonOut?.let { if (slot + 2 < it.size) { it[slot] = x + COLON_W * k / 2f; it[slot + 1] = top + 3.0f * k; it[slot + 2] = top + 7.4f * k; slot += 3 } }
                x += COLON_W * k
            } else {
                val g = glyph(ch)
                val gx = x + inkShift(ch, tabular) * k
                for (p in g.prims) {
                    when (p[0].toInt()) {
                        SEG -> { out.moveTo(gx + p[1] * k, top + p[2] * k); out.lineTo(gx + p[3] * k, top + p[4] * k) }
                        ARC -> {
                            val cxp = gx + p[1] * k; val cyp = top + p[2] * k; val r = p[3] * k
                            oval.set(cxp - r, cyp - r, cxp + r, cyp + r)
                            out.arcTo(oval, Math.toDegrees(p[4].toDouble()).toFloat(), Math.toDegrees((p[5] - p[4]).toDouble()).toFloat(), true)
                        }
                        RING -> out.addCircle(gx + p[1] * k, top + p[2] * k, p[3] * k, Path.Direction.CW)
                        else -> {
                            oval.set(gx + (p[1] - p[3]) * k, top + (p[2] - p[4]) * k, gx + (p[1] + p[3]) * k, top + (p[2] + p[4]) * k)
                            out.addRoundRect(oval, p[5] * k, p[5] * k, Path.Direction.CW)
                        }
                    }
                }
                x += adv(ch, tabular) * k
            }
            if (i < text.length - 1) x += gapAfter(text, i, gap, colonGap) * k
        }
    }
}
