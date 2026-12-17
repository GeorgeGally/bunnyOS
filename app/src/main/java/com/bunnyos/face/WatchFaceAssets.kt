package com.bunnyos.face

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import kotlin.math.ceil

/**
 * Exports the clock's parts as PNG layers for the Watch Face Format face in `watchface/`.
 * Wear OS 6 only runs declarative (WFF) watch faces, so the system face is assembled from
 * these layers, drawn by the very same [ClockDial] code as the clock app.
 *
 * Debug builds: `adb shell am start -n com.bunnyos/.MainActivity --ez wffassets true`,
 * then `adb exec-out run-as com.bunnyos tar c files/wff`.
 */
object WatchFaceAssets {
    const val SIZE = 450
    private const val AMBIENT_STROKE = 0.02f

    fun export(context: Context) {
        val dir = File(context.filesDir, "wff").apply { deleteRecursively(); mkdirs() }
        val dial = ClockDial()
        val s = SIZE.toFloat()
        val r = s / 2f

        fun layer(name: String, draw: (Canvas) -> Unit) {
            val bmp = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
            draw(Canvas(bmp))
            FileOutputStream(File(dir, "$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
        }

        layer("dial_analog") { dial.drawDial(it, s, analog = 1f, night = 0f) }
        layer("dial_plain") { dial.drawDial(it, s, analog = 0f, night = 0f) }
        layer("night") {
            val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            p.color = 0xFF2A2440.toInt(); p.alpha = (255 * 0.16f).toInt()
            it.drawCircle(r, r, r * 0.86f, p)
        }
        val parts = mapOf(
            "hour" to ClockDial.PART_HOUR, "minute" to ClockDial.PART_MINUTE, "second" to ClockDial.PART_SECOND,
            "hour_shadow" to ClockDial.PART_HOUR_SHADOW, "minute_shadow" to ClockDial.PART_MINUTE_SHADOW,
            "second_shadow" to ClockDial.PART_SECOND_SHADOW, "rivet" to ClockDial.PART_RIVET,
        )
        for ((name, part) in parts) layer(name) { dial.drawHandParts(it, s, 0f, 0f, 0f, 1f, part, shadowOffset = false) }

        layer("amb_marks") { dial.drawAmbientParts(it, s, 0f, 0f, ClockDial.AMB_MARKS) }
        layer("amb_hour") { dial.drawAmbientParts(it, s, 0f, 0f, ClockDial.AMB_HOUR) }
        layer("amb_minute") { dial.drawAmbientParts(it, s, 0f, 0f, ClockDial.AMB_MINUTE) }
        layer("amb_pivot") { dial.drawAmbientParts(it, s, 0f, 0f, ClockDial.AMB_PIVOT) }

        // bitmap font: one cell per character, spacing baked in so the face lays them edge to edge
        val k = r * ClockDial.DIGIT_H / 10f
        val gap = ClockDial.DIGIT_GAP
        val pad = r * 0.13f
        val cellH = ceil(r * ClockDial.DIGIT_H + 2f * pad).toInt()
        val metrics = StringBuilder()
        for (ch in "0123456789:") {
            val w = if (ch == ':') Glyphs.COLON_W + (2f * Glyphs.COLON_GAP - 1f) * gap else Glyphs.advance(ch) + gap
            val cellW = ceil(w * k).toInt()
            val bmp = Bitmap.createBitmap(cellW, cellH, Bitmap.Config.ARGB_8888)
            dial.drawDigitalGlyph(Canvas(bmp), s, ch, cellW / 2f, cellH / 2f)
            val name = if (ch == ':') "font_colon" else "font_$ch"
            FileOutputStream(File(dir, "$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            metrics.append("$ch $name $cellW $cellH\n")
        }
        File(dir, "font.txt").writeText(metrics.toString())

        // ambient font: the same glyphs as thin grey outlines in the same cells, so few pixels light
        val outline = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE
            strokeCap = android.graphics.Paint.Cap.ROUND
            strokeJoin = android.graphics.Paint.Join.ROUND
            strokeWidth = r * AMBIENT_STROKE
            color = ClockPalette.AMBIENT
        }
        val dot = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = ClockPalette.AMBIENT }
        val glyph = android.graphics.Path()
        for (line in metrics.lines().filter { it.isNotBlank() }) {
            val (chs, name, cw, chh) = line.split(" ")
            val ch = chs[0]
            val bmp = Bitmap.createBitmap(cw.toInt(), chh.toInt(), Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val h = r * ClockDial.DIGIT_H
            val cx = cw.toFloat() / 2f; val cy = chh.toFloat() / 2f
            if (ch == ':') {
                val top = cy - h / 2f
                c.drawCircle(cx, top + 3.0f * h / 10f, r * AMBIENT_STROKE * 1.3f, dot)
                c.drawCircle(cx, top + 7.4f * h / 10f, r * AMBIENT_STROKE * 1.3f, dot)
            } else {
                Glyphs.path(glyph, ch.toString(), cx, cy, h, gap)
                c.drawPath(glyph, outline)
            }
            FileOutputStream(File(dir, "${name.replace("font_", "line_")}.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
        }

        // preview: the analog face at ten past ten
        layer("preview") { c -> ClockScene().apply { snap(10, 8, 32, false) }.draw(c, s) }
        File(dir, "DONE").writeText("ok")
        Log.i("bunnyOS.wff", "watch face assets exported")
    }
}
