package com.bunnyos.faces

import java.io.File
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Runs the Water face's own formulas, as watchface.xml has them, against a watch that is tilted, rolled and shaken. */
class WaterFaceTest {
    private val xml = File("../watchface/src/main/res/raw/watchface.xml").readText()
    private fun scene(colour: Int = 0) = FaceFile.read(xml.byteInputStream(), FaceChoice.WATER.mode, colour).scene

    /** What the water is doing: how far it leans, how far down the face it has run, how tall its waves and its spray are. */
    private data class Water(val angle: Float, val down: Float, val waves: Float, val spray: Float, val wave: Float)

    /**
     * A face on a wrist: hands it readings and lets time pass, 30 frames a second. The clock and the accelerometer are
     * the watch's own: the second, its thousandths, the second with its fraction, and movement as [FeltMovement] tells it.
     */
    private inner class Watch {
        private val scene = scene()
        private val now = HashMap<String, Double>()
        private val felt = FeltMovement(0f, 6f, 7.75f)
        private var frame = 0L
        private val front = scene.all().single { it["name"] == "water" }
        private val level = front.transform("angle")
        private val heave = front.all().single { it["name"] == "heave" }.transform("y")
        private val waves = front.all().single { it["name"] == "waves" }
        private val spray = scene.all().single { it["name"] == "drops" }.transform("scaleY")

        init { hold(0.0, 6.0, 7.75); run(0.1) }

        private fun FaceNode.transform(target: String) = children.single { it.tag == "Transform" && it["target"] == target }

        /** What the face is told at once, as a test of its formulas alone. */
        fun hold(x: Double, y: Double, z: Double) {
            now["ACCELEROMETER_X"] = x; now["ACCELEROMETER_Y"] = y; now["ACCELEROMETER_Z"] = z
        }

        /** One reading of a real sensor, which the face may or may not hear of. */
        fun read(x: Double, y: Double, z: Double) {
            felt.take(x.toFloat(), y.toFloat(), z.toFloat(), nanos())?.let { hold(it[0].toDouble(), it[1].toDouble(), it[2].toDouble()) }
        }

        private fun nanos() = frame * 1_000_000_000L / 30

        fun run(seconds: Double, each: (Int) -> Unit = {}): List<Water> = (0 until (seconds * 30).toInt()).map {
            each(it)
            val nanos = nanos()
            frame++
            val ms = nanos / 1_000_000 % 60_000
            now["SECOND"] = (ms / 1000).toDouble()
            now["MILLISECOND"] = (ms % 1000).toDouble()
            now["SECOND_MILLISECOND"] = ms / 1000.0
            Water(level.wanted(now, nanos), heave.wanted(now, nanos), waves.transform("scaleY").wanted(now, nanos), spray.wanted(now, nanos),
                waves.child("PartImage")!!.transform("x").wanted(now, nanos))
        }

        fun shake(seconds: Double) = run(seconds) { if (it % 3 == 0) hold(if (it % 2 == 0) 13.0 else -13.0, 7.0, 6.0) }
    }

    @Test fun `still water on a wrist held up to be read is level, with low waves and no splashes`() {
        for (water in Watch().run(3.0)) {
            assertEquals(0f, water.angle, 0f)
            assertEquals(0f, water.down, 0f)
            assertEquals(0.55f, water.waves, 1e-4f)
            assertEquals(0f, water.spray, 0f)
        }
    }

    @Test fun `a sensor that has not spoken yet is no storm`() {
        val watch = Watch()
        watch.hold(0.0, 0.0, 0.0)
        val water = watch.run(4.0).last()
        assertEquals(listOf(0f, 0f, 0.55f, 0f), listOf(water.angle, water.down, water.waves, water.spray))
    }

    @Test fun `the waves travel all the time, never once a second`() {
        val steps = Watch().run(4.0).map { it.wave }.zipWithNext { a, b -> a - b }
        // one frame carries a wave a thirtieth of its way; the strip goes back by a whole wave where it ends
        for (step in steps) assertTrue("$step", abs(step - 3.33f) < 0.2f || abs(step + 300f - 3.33f) < 0.2f)
        // nothing the face moves by reads the second with its fraction as thousandths: on the watch that stood still
        assertFalse("SECOND_MILLISECOND" in xml)
    }

    @Test fun `the surface stays level with the world, whichever way the watch leans`() {
        fun settled(x: Double, y: Double, z: Double) = Watch().run { hold(x, y, z); run(5.0).last().angle }
        // the sensor points away from the ground: its left side down reads +x, and the water runs left
        val left = settled(4.9, 8.5, 0.0)
        assertTrue("$left", left in 15f..30f)
        assertEquals(-left, settled(-4.9, 8.5, 0.0), 1e-3f)
        assertTrue(settled(9.8, 0.0, 0.0) > 65f)
        assertEquals("lying flat", 0f, settled(0.2, 0.1, 9.8), 5f)
        assertEquals("upside down", 0f, settled(0.0, -9.8, 0.0), 1e-3f)
    }

    @Test fun `a tilt sloshes, over the new level and back under it, and comes to rest`() {
        val watch = Watch()
        watch.hold(4.9, 7.0, 4.8)
        val angles = watch.run(5.0).map { it.angle }
        val rest = angles.last()
        val over = angles.indexOfFirst { it > rest * 1.15f }
        val under = angles.withIndex().indexOfFirst { (i, a) -> i > over && a < rest * 0.8f }
        assertTrue("over at $over, under at $under", over in 0 until under)
        assertTrue(angles.max() < rest * 1.5f)
        assertTrue(angles.takeLast(30).all { it == rest })
        // from frame to frame it glides
        assertTrue(angles.zipWithNext { a, b -> abs(b - a) }.max() < rest / 2)
    }

    @Test fun `rolling the wrist runs the water up the face and down it, and it sloshes there too`() {
        val watch = Watch()
        // 12 o'clock tipped away, past flat: the water runs up, and does not lean
        watch.hold(0.0, -2.0, 9.6)
        val up = watch.run(5.0)
        assertEquals(-48f, up.last().down, 0.01f)
        assertTrue("over", up.minOf { it.down } < -48f * 1.15f)
        assertTrue(up.all { it.angle == 0f })
        // stood upright it sinks, a little: the digits stay in the water
        watch.hold(0.0, 9.8, 0.0)
        val down = watch.run(5.0)
        assertEquals(22.8f, down.last().down, 0.01f)
        assertTrue("over", down.maxOf { it.down } > 22.8f * 1.15f)
        // and it never runs off the face
        watch.hold(0.0, -9.8, 0.0)
        assertEquals(-70f, watch.run(5.0).last().down, 0.01f)
    }

    @Test fun `a shake raises waves and drops, and both settle back`() {
        val watch = Watch()
        val shaken = watch.shake(1.5)
        assertTrue("waves ${shaken.last().waves}", shaken.last().waves > 1.4f)
        assertTrue("drops ${shaken.last().spray}", shaken.last().spray > 0.6f)
        watch.hold(0.0, 6.0, 7.75)
        val after = watch.run(4.0)
        assertTrue("not at once", after[6].waves > 0.75f)
        assertEquals(0f, after.last().angle, 1e-3f)
        assertEquals(0.55f, after.last().waves, 1e-3f)
        assertEquals(0f, after.last().spray, 1e-3f)
    }

    /**
     * The readings of a real wrist, 50 a second: they tremble all the time, and a quick roll of the wrist pulls a little
     * harder than a still one. The emulator's sensor does neither, which is how a face can move there and not on a wrist.
     */
    @Test fun `on a real wrist the trembling moves nothing, and a quick roll sends the water up with waves and drops`() {
        val watch = Watch()
        var n = 0
        fun tremble() = 0.12 * sin(n++ * 1.7)
        fun wrist(seconds: Double, y: (Double) -> Double, pull: Double = 0.0): List<Water> {
            val frames = (seconds * 30).toInt()
            return watch.run(seconds) { f ->
                // the frames are 30 a second and the readings 50: one or two readings a frame
                repeat(if (f % 3 == 0) 1 else 2) {
                    val yy = y(f.toDouble() / frames)
                    val z = kotlin.math.sqrt(maxOf(0.0, 96.04 - yy * yy)) + pull
                    watch.read(tremble(), yy + tremble(), z + tremble())
                }
            }
        }
        val still = wrist(3.0, { 6.0 })
        assertTrue(still.all { it.angle == 0f && it.down == 0f && it.spray == 0f })
        // a third of a second to roll the wrist from held up to tipped away
        val rolling = wrist(0.34, { 6.0 - 8.0 * it }, pull = 2.2)
        assertTrue("it follows the hand: ${rolling.last().down}", rolling.last().down < -15f)
        val after = wrist(4.0, { -2.0 })
        assertTrue("waves ${after.maxOf { it.waves }}", (rolling + after).maxOf { it.waves } > 0.9f)
        assertTrue("drops ${after.maxOf { it.spray }}", (rolling + after).maxOf { it.spray } > 0.35f)
        assertTrue("past its place: ${after.minOf { it.down }}", after.minOf { it.down } < -52f)
        assertEquals(-48f, after.last().down, 2f)
        assertEquals(0.55f, after.last().waves, 0.05f)
        assertEquals(0f, after.last().spray, 0.05f)
    }

    @Test fun `the face hears of movement ten times a second at most, and never of trembling`() {
        val felt = FeltMovement(0f, 6f, 7.75f)
        fun ms(n: Int) = n * 1_000_000L
        assertEquals(null, felt.take(0.2f, 6.2f, 7.6f, ms(0)))
        assertEquals(listOf(1f, 6f, 7.75f), felt.take(1f, 6f, 7.75f, ms(20))!!.toList())
        assertEquals("too soon", null, felt.take(2f, 6f, 7.75f, ms(60)))
        assertEquals("the trembling after it is not lost with it", listOf(2f, 6f, 7.75f), felt.take(2.1f, 6f, 7.75f, ms(130))!!.toList())
        assertEquals(null, felt.take(2.1f, 6f, 7.75f, ms(400)))
    }

    @Test fun `a new wish takes over from where the value is, without a jump`() {
        val motion = FaceMotion(1f, .25f, .1f, .25f, 1f)
        fun at(wish: Float, ms: Int) = motion.at(wish, ms * 1_000_000L)
        assertEquals("the first wish is met at once", 5f, at(5f, 0), 0f)
        assertEquals(5f, at(15f, 100), 0f)
        val half = at(15f, 400)
        assertTrue(half > 5f && half < 15f)
        assertEquals(half, at(-20f, 400), 1e-4f)
        assertEquals(half, at(-20f, 401), 0.5f)
        assertEquals(-20f, at(-20f, 1500), 0f)
    }

    @Test fun `the water is the Friend's candy on the system colour, and the time is fat digits that can be read over it and under it`() {
        val white = 0xFFFFFFFF.toInt()
        fun ink(font: String) = if (font == "fat_white") white else 0xFF1B1512.toInt()
        for ((i, c) in FaceColours.all) {
            val scene = scene(i)
            fun part(name: String) = scene.all().single { it["name"] == name }
            fun paint(name: String) = part(name).all().map { it["tintColor"].ifEmpty { it["color"] } }.filter { it.isNotEmpty() }.map { it.rgb() }.toSet().single()
            val water = paint("water")
            assertEquals("$i", com.bunnyos.Candy.behind(c), water)
            assertEquals("$i", water, paint("drops"))
            assertEquals("the air is the system colour $i", c, scene.all().first { it.tag == "Fill" }["color"].rgb())
            val times = scene.all().filter { it.tag == "TimeText" }.toList()
            assertTrue("$i", times.all { it["format"] == "h:mm" })
            // over the air the ink that reads on the colour, in the water the ink that reads on the candy, WCAG's floor for large text
            val fonts = times.map { it.child("BitmapFont")!!["family"] }
            assertTrue("$i", FaceContrast.contrast(ink(fonts.first()), c) >= 3.0)
            assertTrue("$i", FaceContrast.contrast(ink(fonts[1]), water) >= 3.0)
            // the second time is cut to the very shape of the water
            assertEquals("MASK", part("water_shape")["renderMode"])
            fun shape(name: String) = part(name).all().filter { it.tag == "Transform" }.map { it["target"] to it["value"] }.toList()
            assertEquals(shape("water"), shape("water_shape"))
        }
    }

    @Test fun `only the two Water faces, the googly eyes of the Egg and the Googly, and the Friend, awake, use the accelerometer`() {
        for (face in FaceChoice.entries) {
            val file = FaceFile.read(xml.byteInputStream(), face.mode, 0)
            val used = file.scene.all().any { "[ACCELEROMETER_" in it["value"] }
            assertEquals(face.mode, face == FaceChoice.WATER || face == FaceChoice.WATER_HANDS || face == FaceChoice.EGG || face == FaceChoice.GOOGLY || face == FaceChoice.FRIEND, used)
            assertFalse("${face.mode} asleep", file.sleep.all().any { "[ACCELEROMETER_" in it["value"] })
        }
        val ambient = xml.substringAfter("<!-- styles:water ambient begin -->").substringBefore("<!-- styles:water ambient end -->")
        assertTrue("format=\"h:mm\"" in ambient)
        assertTrue("family=\"fat_line\"" in ambient)
        assertFalse("Transform" in ambient)
    }

    private fun String.rgb() = removePrefix("#").toLong(16).toInt()
}
