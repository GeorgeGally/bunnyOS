package com.bunnyos.faces

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Pictures of the Water clock without a watch: [WaterSim] played through a roll, a flick, a shake and a lean, and frames of it
 * drawn as [LiveWater] draws them: the same layers in the same order, worked out pixel by pixel here instead of by
 * Android's canvas, which a test on this machine has not got. A tool, not a check: it runs only when WATER_FRAMES names
 * a folder. That folder must hold the white digits at twice the size they are drawn, as raw RGBA named with their size
 * (glyphs/fat_white_0.172x220.rgba ...); the frames are written the same way, 900 px.
 *
 *   WATER_FRAMES=/tmp/water WATER_COLOUR=7 ./gradlew :app:testDebugUnitTest --tests '*WaterFramesTest'
 *   magick -size 900x900 -depth 8 rgba:1-held-still.rgba -resize 450x450 1-held-still.png
 */
class WaterFramesTest {
    private val px = 900
    private val scale = px / 450f

    /** A line of digits laid out as the clock lays it, as one picture the size of the face. */
    private fun line(dir: File, font: String, text: String): IntArray {
        val glyphs = text.map { ch ->
            val file = dir.listFiles()!!.single { it.name.startsWith("${font}_${if (ch == ':') "colon" else ch}.") }
            val (w, h) = file.name.split('.')[1].split('x').map { it.toInt() }
            Triple(w, h, file.readBytes())
        }
        val out = IntArray(px * px)
        var left = (px - glyphs.sumOf { it.first }) / 2
        val top = ((LiveWater.TIME_Y - LiveWater.DIGITS / 2f) * scale).toInt()
        for ((w, h, bytes) in glyphs) {
            for (y in 0 until h) for (x in 0 until w) {
                val at = (y * w + x) * 4
                fun byte(k: Int) = bytes[at + k].toInt() and 0xFF
                out[(top + y) * px + left + x] = byte(3) shl 24 or (byte(0) shl 16) or (byte(1) shl 8) or byte(2)
            }
            left += w
        }
        return out
    }

    private fun over(under: Int, top: Int, alpha: Int = 255): Int {
        val a = (top ushr 24) * alpha / 255
        fun channel(shift: Int) = ((top shr shift and 0xFF) * a + (under shr shift and 0xFF) * (255 - a)) / 255 shl shift
        return 0xFF000000.toInt() or channel(16) or channel(8) or channel(0)
    }

    @Test fun `in every system colour the digits read on the glass, white on a dark colour and ink on a light one`() {
        for ((i, colour) in FaceColours.all) {
            // the glass is the system colour; the digits are large, so WCAG asks 3:1 of them. Where the water stands round
            // them it is the rim that tells them from it.
            val digits = if (FaceContrast.isDark(colour)) -1 else 0xFF1B1512.toInt()
            assertTrue("$i", FaceContrast.contrast(digits, colour) >= 3.0)
        }
    }

    @Test fun `frames of the water under the time, round it and risen past it`() {
        val dir = System.getenv("WATER_FRAMES")
        assumeTrue(dir != null)
        val colour = FaceColours.all.getValue(System.getenv("WATER_COLOUR")?.toInt() ?: 0)
        val front = LiveWater.frontOf(colour)
        val back = LiveWater.backOf(colour)
        val white = line(File(dir, "glyphs"), "fat_white", "10:08")
        // the rim: the digits' own shape a little to every side, as the clock stamps it
        val rim = BooleanArray(px * px)
        val reach = (LiveWater.RIM * scale).toInt()
        for (y in 0 until px) for (x in 0 until px) if (white[y * px + x] ushr 24 > 127) {
            for (dy in -reach..reach) for (dx in -reach..reach) if (dx * dx + dy * dy <= reach * reach) rim[(y + dy) * px + x + dx] = true
        }
        val water = WaterSim()
        water.stand(LiveWater.LEVEL) { x, y -> rim[(y * scale).toInt().coerceIn(0, px - 1) * px + (x * scale).toInt().coerceIn(0, px - 1)] }
        water.feel(0f, 9.8f, 0f)

        fun frame(name: String) {
            // the two surfaces at every pixel across, between the middles of the columns
            fun across(surface: (Int) -> Float) = FloatArray(px) { x ->
                val at = (x / scale / WaterSim.DX - 0.5f).coerceIn(0f, WaterSim.N - 1.001f)
                val i = at.toInt()
                surface(i) + (surface(i + 1) - surface(i)) * (at - i)
            }
            val top = across { water.surface(it, LiveWater.LEVEL) }
            val behind = across { water.surfaceBehind(it, LiveWater.LEVEL) }
            val bytes = ByteArray(px * px * 4)
            for (y in 0 until px) for (x in 0 until px) {
                val u = (x + 0.5f) / scale; val v = (y + 0.5f) / scale
                if ((u - 225f) * (u - 225f) + (v - 225f) * (v - 225f) > 225f * 225f) continue // the watch is round
                var c = 0xFF000000.toInt()
                if (v > behind[x]) c = back
                for (d in water.drops) if (d.alive) {
                    val dy = v - water.dropY(d, LiveWater.LEVEL)
                    if ((u - d.x) * (u - d.x) + dy * dy < d.size * d.size / 4f) c = front
                }
                if (v > top[x]) c = front
                val shine = kotlin.math.abs(v - top[x] - LiveWater.SHINE)
                if (shine < LiveWater.SHINE / 2f) c = over(c, -1, LiveWater.SHINE_ALPHA)
                // the digits last, whole: no water is ever over them
                if (rim[y * px + x]) c = back
                c = over(c, white[y * px + x])
                val at = (y * px + x) * 4
                bytes[at] = (c shr 16).toByte(); bytes[at + 1] = (c shr 8).toByte(); bytes[at + 2] = c.toByte(); bytes[at + 3] = -1
            }
            File(dir, "$name.rgba").writeBytes(bytes)
        }

        // what the wrist does, second by second, and when a picture is taken
        val shots = sortedMapOf(
            3.9 to "1-watch-upright-water-under-the-time", 9.9 to "2-held-to-read-water-round-the-digits",
            10.22 to "3-a-flick-the-wave-heaps-against-the-first-digit", 10.6 to "4-and-drains-round",
            14.1 to "5-wrist-rolling-away-the-water-climbs-the-digits", 14.22 to "6-it-runs-in-over-their-tops",
            19.9 to "7-tipped-away-risen-past-the-time", 23.9 to "8-held-again-leaning-left",
        )
        for (step in 0 until (24.2 / WaterSim.DT).toInt()) {
            val t = step * WaterSim.DT.toDouble()
            if (step % 5 == 0) when { // a reading 48 times a second
                t < 4.0 -> water.feel(0f, 9.8f, 0f)
                t < 14.0 -> water.feel(0f, 6f, 7.75f)
                t < 20.0 -> water.feel(0f, -9f, 3.9f)
                else -> water.feel(3f, 6f, 7.1f)
            }
            water.turn(0f, 0f, if (t in 10.0..10.12) 1.6f else 0f)
            water.step()
            shots.entries.firstOrNull { (at, _) -> t <= at && at < t + WaterSim.DT }?.let { frame(it.value) }
        }
    }
}
