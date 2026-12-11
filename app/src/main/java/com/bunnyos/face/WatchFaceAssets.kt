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
 * then `adb exec-out run-as com.bunnyos tar c files/wff` and `tools/wff_assets.py`.
 */
object WatchFaceAssets {
    const val SIZE = 450
    /** Eyes mode layout, mirrored in watchface.xml: the eyes layer square and the time row. */
    const val EYES_X = 45
    const val EYES_Y = -6
    const val EYES_SIZE = 360
    const val TIME_Y = 262
    const val TIME_SIZE = 84
    private const val AMBIENT_STROKE = 0.02f

    /** Bounding boxes of the two eyes in a face render: lit columns split at the gap between them. */
    private fun eyeBoxes(bmp: Bitmap): List<android.graphics.RectF> {
        val w = bmp.width; val h = bmp.height
        val px = IntArray(w * h).also { bmp.getPixels(it, 0, w, 0, 0, w, h) }
        fun lit(c: Int) = ((c shr 16 and 255) + (c shr 8 and 255) + (c and 255)) > 150
        val cols = BooleanArray(w) { x -> (0 until h).any { y -> lit(px[y * w + x]) } }
        val runs = mutableListOf<IntRange>()
        var start = -1
        for (x in 0..w) {
            val on = x < w && cols[x]
            if (on && start < 0) start = x
            if (!on && start >= 0) { runs += start until x; start = -1 }
        }
        return runs.sortedByDescending { it.last - it.first }.take(2).sortedBy { it.first }.map { run ->
            var top = h; var bottom = 0
            for (x in run) for (y in 0 until h) if (lit(px[y * w + x])) { if (y < top) top = y; if (y > bottom) bottom = y }
            android.graphics.RectF(run.first.toFloat(), top.toFloat(), (run.last + 1).toFloat(), (bottom + 1).toFloat())
        }
    }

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
            // the same cell in cream, for the time under the eyes on black
            bmp.eraseColor(android.graphics.Color.TRANSPARENT)
            dial.drawDigitalGlyph(Canvas(bmp), s, ch, cellW / 2f, cellH / 2f, cream = true)
            FileOutputStream(File(dir, "${name.replace("font_", "cream_")}.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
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

        // eyes: the face page's own creature, neutral and looking ahead, for the "eyes" mode
        val eyes = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val brain = FaceBrain(seed = 3L).apply { puppet = true; autonomous = false; hour = 11f }
        brain.snap(Expression.NEUTRAL)
        repeat(60) { brain.update(1f / 60f) }
        FaceRenderer().draw(Canvas(eyes), s, brain)
        FileOutputStream(File(dir, "eyes.png")).use { eyes.compress(Bitmap.CompressFormat.PNG, 100, it) }

        // ambient eyes: closed, sleeping lids where the eyes are, as thin grey curves
        val boxes = eyeBoxes(eyes)
        eyes.recycle()
        layer("amb_eyes") { c ->
            val lid = android.graphics.Path()
            for (b in boxes) {
                val w = b.width(); val y = b.centerY() + b.height() * 0.08f
                lid.reset()
                lid.moveTo(b.left + w * 0.12f, y)
                lid.quadTo(b.centerX(), y + b.height() * 0.22f, b.right - w * 0.12f, y)
                c.drawPath(lid, outline)
            }
        }
        File(dir, "eyes.txt").writeText(boxes.joinToString("\n") { "${it.left} ${it.top} ${it.right} ${it.bottom}" })

        // preview: the eyes face (the default) at ten past ten, laid out as watchface.xml does
        layer("preview") { c ->
            c.drawColor(android.graphics.Color.BLACK)
            val src = android.graphics.BitmapFactory.decodeFile(File(dir, "eyes.png").path)
            val e = EYES_SIZE.toFloat()
            c.drawBitmap(src, null, android.graphics.RectF(EYES_X.toFloat(), EYES_Y.toFloat(), EYES_X + e, EYES_Y + e),
                android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
            src.recycle()
            val sc = TIME_SIZE / 133f
            val glyphs = "10:08".map { ch ->
                android.graphics.BitmapFactory.decodeFile(File(dir, if (ch == ':') "cream_colon.png" else "cream_$ch.png").path)
            }
            var x = r - glyphs.sumOf { it.width } * sc / 2f
            for (g in glyphs) {
                val gw = g.width * sc
                c.drawBitmap(g, null, android.graphics.RectF(x, TIME_Y.toFloat(), x + gw, TIME_Y + TIME_SIZE.toFloat()),
                    android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                g.recycle(); x += gw
            }
        }
        File(dir, "DONE").writeText("ok")
        Log.i("bunnyOS.wff", "watch face assets exported")
    }
}
