package com.bunnyos.face

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Log
import com.bunnyos.Accent
import com.bunnyos.faces.FaceChoice
import com.bunnyos.faces.FaceColours
import com.bunnyos.faces.FaceContrast
import com.bunnyos.faces.WornFace
import java.io.File
import java.io.FileOutputStream
import kotlin.math.ceil
import kotlin.math.roundToInt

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
    /** Scale of the digits on the Numbers face, where "12:00:00" spans about 1.5 radii; their gloss and shadow are drawn for it. */
    private const val NUMBERS_S = 0.6f

    fun export(context: Context) {
        val dir = File(context.filesDir, "wff").apply { deleteRecursively(); mkdirs() }
        val dial = ClockDial()
        val worn = Accent.base
        Accent.paint(Accent.DEFAULT)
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
        // every digit has the same width, so the time does not move as the seconds count; one set for each system colour,
        // as it reads on the cream dial, and one as it reads on the Friend's sign
        for ((colour, argb) in FaceColours.all) for (set in listOf("font", "sign")) {
            Accent.paint(if (set == "font") FaceContrast.onDial(argb) else FaceContrast.signInk(argb))
            for (ch in "0123456789:") {
                val w = if (ch == ':') Glyphs.COLON_W + (2f * Glyphs.COLON_GAP - 1f) * gap else Glyphs.TAB_W + gap
                val cellW = (w * k).roundToInt()
                val bmp = Bitmap.createBitmap(cellW, cellH, Bitmap.Config.ARGB_8888)
                dial.drawPuffyText(Canvas(bmp), s / NUMBERS_S, ch.toString(), cellW / 2f, cellH / 2f, NUMBERS_S, 1f, orange = true, vertical = true)
                val name = "${set}_${if (ch != ':') ch else if (set == "font") "colon" else "c"}_$colour"
                FileOutputStream(File(dir, "$name.webp")).use { bmp.compress(Bitmap.CompressFormat.WEBP_LOSSY, 92, it) }
                if (set == "font") metrics.append("$ch $name $cellW $cellH\n")
                bmp.recycle()
            }
        }
        Accent.paint(worn)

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
        for (ch in "0123456789:") {
            val w = if (ch == ':') Glyphs.COLON_W + (2f * Glyphs.COLON_GAP - 1f) * gap else Glyphs.advance(ch) + gap
            val cellW = ceil(w * k).toInt()
            val name = "line_${if (ch == ':') "colon" else ch}"
            metrics.append("$ch $name $cellW $cellH\n")
            val bmp = Bitmap.createBitmap(cellW, cellH, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val h = r * ClockDial.DIGIT_H
            val cx = cellW / 2f; val cy = cellH / 2f
            if (ch == ':') {
                val top = cy - h / 2f
                c.drawCircle(cx, top + 3.0f * h / 10f, r * AMBIENT_STROKE * 1.3f, dot)
                c.drawCircle(cx, top + 7.4f * h / 10f, r * AMBIENT_STROKE * 1.3f, dot)
            } else {
                Glyphs.path(glyph, ch.toString(), cx, cy, h, gap)
                c.drawPath(glyph, outline)
            }
            FileOutputStream(File(dir, "$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
        }

        File(dir, "font.txt").writeText(metrics.toString())

        exportFriends(dir)

        // preview.png (the picker thumbnail) is a screenshot of the Friend face, kept by hand
        File(dir, "DONE").writeText("ok")
        Log.i("bunnyOS.wff", "watch face assets exported")
    }

    /** Every look in every system colour at 10:08, as the chooser shows them; the Friend is the face's own first one. */
    fun previews(context: Context) {
        val dir = File(context.filesDir, "previews").apply { deleteRecursively(); mkdirs() }
        val side = 320
        fun save(bmp: Bitmap, face: FaceChoice, colour: Int) =
            FileOutputStream(File(dir, File(face.preview(colour)).name)).use { bmp.compress(Bitmap.CompressFormat.WEBP_LOSSY, 88, it) }
        for (colour in FaceColours.all.keys) {
            for (face in FaceChoice.entries) {
                val bmp = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
                WornFace.load(context, face, colour, "bunny").draw(Canvas(bmp), side.toFloat(), 1f, 10, 8, 36, 0.5f)
                save(bmp, face, colour)
                bmp.recycle()
            }
        }
        File(dir, "DONE").writeText("ok")
        Log.i("bunnyOS.wff", "face previews exported")
    }

    /** The Friend's frame is 416 of the face's 450 units; this is that at the density of a 384 px watch. */
    const val FRIEND_SIDE = 360

    /**
     * Every Friend in every colour as the face's layers (see [com.bunnyos.friends.SignFriend]), as lossy WebP with alpha,
     * plus one grey outline of each for ambient mode. Names: f_<animal>_<colour>_a (body), _b (closed eyes), _w (waving arm),
     * _l and _r (the mitts on the sign), amb_<animal>.
     */
    private fun exportFriends(dir: File) {
        fun save(layer: com.bunnyos.friends.Layer, name: String) {
            val bmp = Bitmap.createBitmap(layer.pixels, layer.width, layer.height, Bitmap.Config.ARGB_8888)
            FileOutputStream(File(dir, "$name.webp")).use { bmp.compress(Bitmap.CompressFormat.WEBP_LOSSY, 86, it) }
            bmp.recycle()
        }
        // the Friend page's own backdrop, so the face matches the app
        val back = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        Canvas(back).drawRect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), android.graphics.Paint().apply {
            shader = android.graphics.RadialGradient(SIZE * .38f, SIZE * .32f, SIZE * .76f,
                0xfffff9eb.toInt(), 0xfff1d8d9.toInt(), android.graphics.Shader.TileMode.CLAMP)
        })
        FileOutputStream(File(dir, "friend_backdrop.webp")).use { back.compress(Bitmap.CompressFormat.WEBP_LOSSY, 82, it) }
        for (animal in com.bunnyos.friends.Animal.values()) {
            val id = animal.name.lowercase()
            for ((i, colour) in FaceColours.all) {
                val friend = com.bunnyos.friends.SignPose.render(animal, colour, FRIEND_SIDE)
                save(friend.body, "f_${id}_${i}_a")
                save(friend.eyes, "f_${id}_${i}_b")
                save(friend.arm, "f_${id}_${i}_w")
                save(friend.pawLeft, "f_${id}_${i}_l")
                save(friend.pawRight, "f_${id}_${i}_r")
                if (i == 0) save(friend.outline, "amb_$id")
            }
        }
    }
}
