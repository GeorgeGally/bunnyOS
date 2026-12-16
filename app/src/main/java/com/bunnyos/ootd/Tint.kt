package com.bunnyos.ootd

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sqrt

/** A repeating coverage mask (0..255), looked up with modulo. */
class Tile(val w: Int, val h: Int, val data: ByteArray) {
    fun at(x: Int, y: Int): Int = data[(y % h) * w + (x % w)].toInt() and 0xFF
}

/**
 * Flat pattern tiles, laid between colour and shade so fuzz and folds survive on top.
 * Shapes are original: stripes, dots, hearts, flowers.
 */
object Patterns {
    private val cache = HashMap<String, Tile>()

    fun tile(name: String): Tile = synchronized(cache) {
        cache.getOrPut(name) {
            when (name) {
                "stripes" -> build(8, 28) { _, y -> y >= 0.0 && y < 10.0 }
                "dots" -> build(32, 32) { x, y -> near(x, y, 8.0, 8.0, 5.5) || near(x, y, 24.0, 24.0, 5.5) }
                "hearts" -> build(48, 48) { x, y -> heart(x, y, 12.0, 13.0, 10.0) || heart(x, y, 36.0, 37.0, 10.0) }
                "flowers" -> build(60, 60) { x, y -> flower(x, y, 15.0, 15.0, 12.0) || flower(x, y, 45.0, 45.0, 12.0) }
                else -> error("no pattern $name")
            }
        }
    }

    private fun near(x: Double, y: Double, cx: Double, cy: Double, r: Double): Boolean {
        val dx = x - cx
        val dy = y - cy
        return dx * dx + dy * dy <= r * r
    }

    private fun heart(x: Double, y: Double, cx: Double, cy: Double, size: Double): Boolean {
        val px = (x - cx) / size * 1.15
        val py = -(y - cy) / size * 1.15
        val a = px * px + py * py - 1
        return a * a * a - px * px * py * py * py <= 0
    }

    private fun flower(x: Double, y: Double, cx: Double, cy: Double, r: Double): Boolean {
        val dx = x - cx
        val dy = y - cy
        val d = sqrt(dx * dx + dy * dy)
        if (d < 2.6) return false
        val a = atan2(dy, dx)
        return d <= r * (0.5 + 0.5 * abs(cos(2.5 * a)))
    }

    /** 4x4 supersampled, wrapped so shapes that cross the tile edge continue on the other side. */
    private fun build(w: Int, h: Int, inside: (Double, Double) -> Boolean): Tile {
        val data = ByteArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var hit = 0
            for (sy in 0 until 4) for (sx in 0 until 4) {
                val fx = x + (sx + 0.5) / 4
                val fy = y + (sy + 0.5) / 4
                var any = false
                for (ox in -1..1) for (oy in -1..1) {
                    if (!any && inside(fx + ox * w, fy + oy * h)) any = true
                }
                if (any) hit++
            }
            data[y * w + x] = (hit * 255 / 16).toByte()
        }
        return Tile(w, h, data)
    }
}

object Tint {
    // Preserve reflected studio light on dark dyes. The white end of the render
    // includes specular highlights that pure multiplication would turn black.
    private val studioChannel = IntArray(256 * 256) { i ->
        val shade = (i and 255) / 255f
        val dye = i ushr 8
        val light = ((shade - .71f) / .29f).coerceAtLeast(0f)
        (shade * dye * 1.13f + light * light * (255 - dye) * .52f).toInt().coerceAtMost(255)
    }

    /** Pattern ink: cream, except on very light colours where it turns cocoa so it still shows. */
    fun ink(colour: Int): Int {
        val l = (0.299 * ((colour shr 16) and 255) + 0.587 * ((colour shr 8) and 255) + 0.114 * (colour and 255)) / 255.0
        return if (l > 0.8) 0xFF8A5A4A.toInt() else 0xFFFFF4DE.toInt()
    }

    /**
     * shade * colour, with an optional pattern laid between them. `px` is straight (non-premultiplied)
     * ARGB, the way Bitmap.getPixels gives it; result goes to `out`, alpha untouched.
     */
    fun apply(px: IntArray, w: Int, h: Int, colour: Int, tile: Tile?, out: IntArray, studio: Boolean = false) {
        val cr = (colour shr 16) and 255
        val cg = (colour shr 8) and 255
        val cb = colour and 255
        val ink = ink(colour)
        val ir = (ink shr 16) and 255
        val ig = (ink shr 8) and 255
        val ib = ink and 255
        var i = 0
        for (y in 0 until h) for (x in 0 until w) {
            val p = px[i]
            val a = p ushr 24
            if (a == 0) {
                out[i++] = 0
                continue
            }
            var r = cr
            var g = cg
            var b = cb
            if (tile != null) {
                val c = tile.at(x, y)
                if (c > 0) {
                    r += (ir - cr) * c / 255
                    g += (ig - cg) * c / 255
                    b += (ib - cb) * c / 255
                }
            }
            val sr = (p shr 16) and 255
            val sg = (p shr 8) and 255
            val sb = p and 255
            out[i++] = if (studio) {
                (a shl 24) or (studioChannel[r * 256 + sr] shl 16) or
                    (studioChannel[g * 256 + sg] shl 8) or studioChannel[b * 256 + sb]
            } else {
                (a shl 24) or ((r * sr / 255) shl 16) or ((g * sg / 255) shl 8) or (b * sb / 255)
            }
        }
    }
}
