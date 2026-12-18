package com.bunnyos.face

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Log
import com.bunnyos.Accent
import com.bunnyos.faces.FaceChoice
import com.bunnyos.faces.FaceColours
import com.bunnyos.faces.WornFace
import java.io.File
import java.io.FileOutputStream
import kotlin.math.ceil

/**
 * Exports the clock's parts as PNG layers for the Watch Face Format face in `watchface/`.
 * Wear OS 6 only runs declarative (WFF) watch faces, so the system face is assembled from
 * these layers, drawn by the very same [ClockDial] code as the clock app.
 *
 * [previews] draws the chooser's pictures afterwards, from the finished face (`--ez facepreviews true`).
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
        val worn = Accent.base
        Accent.choose(context, Accent.DEFAULT)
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
        for ((name, part) in parts) layer(name) {
            dial.drawHandParts(it, s, 0f, 0f, 0f, 1f, part, shadowOffset = false)
            // the face tints this one, by multiplying, so it has to be white
            if (part == ClockDial.PART_SECOND) it.drawColor(android.graphics.Color.WHITE, android.graphics.PorterDuff.Mode.SRC_IN)
        }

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
        // the colon is the one glyph in the system colour, so there is one for each
        val cells = "0123456789".map { it to -1 } + FaceColours.all.indices.map { ':' to it }
        for ((ch, colour) in cells) {
            if (colour >= 0) Accent.choose(context, FaceColours.all[colour])
            val w = if (ch == ':') Glyphs.COLON_W + (2f * Glyphs.COLON_GAP - 1f) * gap else Glyphs.advance(ch) + gap
            val cellW = ceil(w * k).toInt()
            val bmp = Bitmap.createBitmap(cellW, cellH, Bitmap.Config.ARGB_8888)
            dial.drawDigitalGlyph(Canvas(bmp), s, ch, cellW / 2f, cellH / 2f)
            val name = if (ch == ':') "font_colon_$colour" else "font_$ch"
            FileOutputStream(File(dir, "$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            metrics.append("$ch $name $cellW $cellH\n")
        }
        Accent.choose(context, worn)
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
        for (line in metrics.lines().filter { it.isNotBlank() && !it.startsWith(":") || it.startsWith(": font_colon_0 ") }) {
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
            FileOutputStream(File(dir, "${name.replace("font_", "line_").removeSuffix("_0".takeIf { ch == ':' }.orEmpty())}.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
        }

        exportFriends(dir)

        // preview.png (the picker thumbnail) is a screenshot of the Friend face, kept by hand
        File(dir, "DONE").writeText("ok")
        Log.i("bunnyOS.wff", "watch face assets exported")
    }

    /** Every look in every system colour at 10:08, as the chooser shows them; Auto is four of them together. */
    fun previews(context: Context) {
        val dir = File(context.filesDir, "previews").apply { deleteRecursively(); mkdirs() }
        val side = 320
        fun save(bmp: Bitmap, face: FaceChoice, colour: Int) =
            FileOutputStream(File(dir, File(face.preview(colour)).name)).use { bmp.compress(Bitmap.CompressFormat.WEBP_LOSSY, 88, it) }
        for (colour in FaceColours.all.indices) {
            val drawn = (FaceChoice.entries - FaceChoice.AUTO).associateWith { face ->
                Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also {
                    WornFace.load(context, face, colour).draw(Canvas(it), side.toFloat(), 1f, 10, 8, 36, 0.5f)
                    save(it, face, colour)
                }
            }
            val auto = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(auto).apply { drawColor(android.graphics.Color.BLACK) }
            val small = side * 0.35f
            listOf(FaceChoice.FRIEND, FaceChoice.BLOCKS, FaceChoice.GRADIENT, FaceChoice.DIAL).forEachIndexed { i, face ->
                canvas.save()
                canvas.translate(side * (if (i % 2 == 0) 0.135f else 0.515f), side * (if (i < 2) 0.135f else 0.515f))
                canvas.clipPath(android.graphics.Path().apply { addCircle(small / 2f, small / 2f, small / 2f, android.graphics.Path.Direction.CW) })
                canvas.drawBitmap(drawn.getValue(face), null, android.graphics.RectF(0f, 0f, small, small), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                canvas.restore()
            }
            save(auto, FaceChoice.AUTO, colour)
        }
        File(dir, "DONE").writeText("ok")
        Log.i("bunnyOS.wff", "face previews exported")
    }

    const val FRIEND_SIDE = 256

    /**
     * Every Friend in every colour, standing and eyes closed, as lossy WebP with alpha, plus one dim grey
     * sleeping picture of each for ambient mode. Names: f_<animal>_<colour>_a / _s, amb_<animal>.
     */
    private fun exportFriends(dir: File) {
        fun save(bmp: Bitmap, name: String) {
            FileOutputStream(File(dir, "$name.webp")).use { bmp.compress(Bitmap.CompressFormat.WEBP_LOSSY, 82, it) }
        }
        // the Friend page's own backdrop, so the face matches the app
        val back = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        Canvas(back).drawRect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), android.graphics.Paint().apply {
            shader = android.graphics.RadialGradient(SIZE * .38f, SIZE * .32f, SIZE * .76f,
                0xfffff9eb.toInt(), 0xfff1d8d9.toInt(), android.graphics.Shader.TileMode.CLAMP)
        })
        save(back, "friend_backdrop")
        val gray = android.graphics.Paint().apply {
            colorFilter = android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix().apply {
                setSaturation(0f)
                postConcat(android.graphics.ColorMatrix(floatArrayOf(.42f, 0f, 0f, 0f, 0f, 0f, .42f, 0f, 0f, 0f, 0f, 0f, .42f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)))
            })
        }
        for (animal in com.bunnyos.friends.Animal.values()) {
            val id = animal.name.lowercase()
            FaceColours.all.forEachIndexed { i, colour ->
                for (asleep in booleanArrayOf(false, true)) {
                    val bmp = com.bunnyos.friends.friendStill(animal, colour, asleep, FRIEND_SIDE)
                    save(bmp, "f_${id}_${i}_${if (asleep) "s" else "a"}")
                    if (i == 0 && asleep) {
                        val out = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
                        Canvas(out).drawBitmap(bmp, 0f, 0f, gray)
                        save(out, "amb_$id")
                    }
                }
            }
        }
    }
}
