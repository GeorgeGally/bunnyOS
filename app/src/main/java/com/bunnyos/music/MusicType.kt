package com.bunnyos.music

import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.graphics.Typeface
import com.bunnyos.face.ClockPalette

/**
 * Fat, slightly inflated rounded type for music (Fredoka, SIL OFL, bundled in assets/fonts):
 * a cast shadow, a body lit from the top left and a soft light rim on the upper-left shoulders,
 * the same moulding as the clock's numerals.
 */
object MusicType {
    private var heavy: Typeface = Typeface.DEFAULT_BOLD
    private var loaded = false

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        heavy = runCatching {
            Typeface.Builder(context.assets, "fonts/Fredoka.ttf").setFontVariationSettings("'wght' 700, 'wdth' 100").build()
        }.getOrDefault(Typeface.DEFAULT_BOLD)
    }

    private val body = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mask = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    private val atopPaint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP) }
    private val out = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)

    private fun rimAlpha(tone: Tone) = when (tone) { Tone.INK -> 200; Tone.SOFT -> 0; Tone.WHITE -> 0 }
    private var blurFor = -1f
    private var blur: BlurMaskFilter? = null
    private var softBlur: BlurMaskFilter? = null

    enum class Tone { INK, SOFT, WHITE }

    /** How far the body sits down-right of the light rim, as a fraction of the size. */
    private const val RIM = 0.05f
    /** A gliding title: the space before it comes round again and its speed, as fractions of the size. */
    private const val GLIDE_GAP = 2.2f
    private const val GLIDE_SPEED = 1.1f

    fun width(text: String, size: Float): Float {
        body.typeface = heavy; body.textSize = size
        return body.measureText(text)
    }

    /** Trim `text` with an ellipsis so it fits `maxW`. */
    fun fit(text: String, size: Float, maxW: Float): String {
        if (width(text, size) <= maxW) return text
        var n = text.length
        while (n > 1 && width(text.substring(0, n).trimEnd() + "…", size) > maxW) n--
        return text.substring(0, n).trimEnd() + "…"
    }

    /** The height of a drawn numeral at [size], measured from the glyph outlines and not from the font's ascent and descent. */
    fun digitHeight(size: Float): Float {
        body.typeface = heavy; body.textSize = size
        val r = android.graphics.Rect()
        body.getTextBounds("0123456789", 0, 10, r)
        return r.height().toFloat()
    }

    /** The [cy] to hand [draw] so that the drawn numerals, not the font box, are centred on [glyphCentre]. */
    fun cyForGlyphCentre(glyphCentre: Float, size: Float): Float = glyphCentre - size * 0.36f + digitHeight(size) / 2f

    /** True while `text` drawn with `glide` would hold still: it fits `maxW`, or it is resting at its start. */
    fun glideResting(text: String, size: Float, maxW: Float, glide: Float): Boolean {
        val w = width(text, size)
        return w <= maxW || TitleGlide.resting(glide, w + size * GLIDE_GAP, size * GLIDE_SPEED)
    }

    /**
     * Draw `text` centred on (cx, cy). When wider than `maxW` and `glide` ≥ 0 it glides sideways
     * (glide = seconds since it appeared, see [TitleGlide]), with its ends fading into the plate.
     */
    fun draw(canvas: Canvas, text: String, cx: Float, cy: Float, size: Float, tone: Tone, alpha: Float, maxW: Float = Float.MAX_VALUE, glide: Float = -1f) {
        val a = (alpha.coerceIn(0f, 1f) * 255).toInt()
        if (a < 3 || text.isEmpty()) return
        if (blurFor != size) {
            blurFor = size
            blur = BlurMaskFilter(size * 0.045f, BlurMaskFilter.Blur.NORMAL)
            softBlur = BlurMaskFilter(size * 0.03f, BlurMaskFilter.Blur.NORMAL)
        }
        body.typeface = heavy; body.textSize = size; body.textAlign = Paint.Align.LEFT
        shadow.typeface = heavy; shadow.textSize = size
        rim.typeface = heavy; rim.textSize = size
        val w = body.measureText(text)
        val gliding = w > maxW && glide >= 0f
        val shown = if (w > maxW && !gliding) fit(text, size, maxW) else text
        val sw = body.measureText(shown)
        val base = cy + size * 0.36f
        val gap = size * GLIDE_GAP
        val travelled = if (gliding) TitleGlide.travelled(glide, sw + gap, size * GLIDE_SPEED) else 0f
        val offset = -travelled
        val x0 = if (gliding) cx - maxW / 2f + offset else cx - sw / 2f
        val left = if (gliding) cx - maxW / 2f else x0 - size
        val right = if (gliding) cx + maxW / 2f else x0 + sw + size

        val (lit, dark, rimColor) = when (tone) {
            Tone.INK -> Triple(0xFF57504A.toInt(), ClockPalette.INK, 0xFFB8B0A6.toInt())
            Tone.SOFT -> Triple(0xFF8E8478.toInt(), 0xFF776E63.toInt(), 0xFFE2DBD0.toInt())
            Tone.WHITE -> Triple(0xFFFFFFFF.toInt(), 0xFFFFEDE4.toInt(), 0xFFFFFFFF.toInt())
        }
        val top = cy - size * 1.2f
        val bottom = cy + size * 1.4f
        canvas.saveLayer(left, top, right, bottom, null)
        val copies = if (gliding) 2 else 1
        // cast shadow: tight and below, like the clock's numerals
        shadow.maskFilter = blur; shadow.color = 0xFF000000.toInt()
        shadow.alpha = when (tone) { Tone.WHITE -> 80; Tone.INK -> 64; Tone.SOFT -> 26 }
        for (k in 0 until copies) canvas.drawText(shown, x0 + k * (sw + gap) + size * 0.02f, base + size * 0.06f, shadow)
        // body: sharp, lit from the top left
        canvas.saveLayer(left, top, right, bottom, null)
        for (k in 0 until copies) {
            val xx = x0 + k * (sw + gap)
            body.shader = LinearGradient(xx, base - size * 0.75f, xx + sw * 0.2f, base + size * 0.1f, lit, dark, Shader.TileMode.CLAMP)
            canvas.drawText(shown, xx, base, body)
            body.shader = null
        }
        // gloss: a soft light crescent on the upper-left shoulder of every stroke, kept inside the body
        canvas.saveLayer(left, top, right, bottom, atopPaint)
        for (k in 0 until copies) {
            val xx = x0 + k * (sw + gap)
            rim.maskFilter = null; rim.xfermode = null; rim.color = rimColor; rim.alpha = rimAlpha(tone)
            canvas.drawText(shown, xx, base, rim)
            rim.maskFilter = softBlur; rim.xfermode = out; rim.alpha = 255
            canvas.drawText(shown, xx + size * RIM, base + size * RIM * 1.3f, rim)
            rim.xfermode = null; rim.maskFilter = null
        }
        canvas.restore()
        canvas.restore()
        if (gliding) {
            val leftFade = size * TitleGlide.LEFT_FADE
            val rightFade = size * TitleGlide.RIGHT_FADE
            // the left edge only softens while words are moving past it, so the title is whole and sharp at its start
            val leftAlpha = (255 * TitleGlide.leftEdge(travelled, sw + gap, leftFade)).toInt()
            mask.shader = LinearGradient(left, 0f, right, 0f,
                intArrayOf(leftAlpha shl 24, -0x1000000, -0x1000000, 0), floatArrayOf(0f, leftFade / maxW, 1f - rightFade / maxW, 1f), Shader.TileMode.CLAMP)
            canvas.drawRect(left, top, right, bottom, mask)
            mask.shader = null
        }
        // overall alpha
        if (a < 255) {
            mask.shader = null; mask.color = a shl 24
            canvas.drawRect(left, top, right, bottom, mask)
        }
        canvas.restore()
    }
}
