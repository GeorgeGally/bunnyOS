package com.bunnyos.faces

import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The captain: "make another googly eye watch face, where eyes move with watch movement", then "googly eyes should be
 * more loose". Runs the Googly face's pupils, as watchface.xml has them, on a watch lying flat, leaned a little, leaned
 * slowly, held up and shaken.
 */
class GooglyFaceTest {
    private val xml = File("../watchface/src/main/res/raw/watchface.xml").readText()

    /** The eyes as they are drawn (tools/face_googly.py): the white inside a 3.5 rim of eyes 92 and 80 across the middle. */
    private val whites = listOf(92f - 3.5f, 80f - 3.5f)

    @Test fun `the pupils follow smoothly, out of step, and never leave the white`() {
        val file = FaceFile.read(xml.byteInputStream(), FaceChoice.GOOGLY.mode, 0)
        fun FaceNode.transform(target: String) = children.single { it.tag == "Transform" && it["target"] == target }
        val pupils = file.scene.all().filter { it["name"] == "pupil" }.toList()
        assertTrue(pupils.size == 2)
        // every layer that moves a pupil, and the room it has: its white less the pupil picture's own half
        val layers = pupils.map { p -> p.all().filter { it["name"] == "swing" || it["name"] == "rattle" }.toList() }
        val rooms = pupils.mapIndexed { k, p -> whites[k] - p.all().single { it.tag == "PartImage" }.num("width") / 2f }

        val now = HashMap<String, Double>()
        val felt = FeltMovement(0f, 0f, 9.8f)
        var nanos = 0L
        val widest = FloatArray(2)
        fun at(k: Int) = layers[k].fold(0f to 0f) { (x, y), g -> x + g.transform("x").wanted(now, nanos) to y + g.transform("y").wanted(now, nanos) }
        fun run(seconds: Double, ax: Float, ay: Float, az: Float, each: (List<Pair<Float, Float>>) -> Unit = {}): List<Pair<Float, Float>> {
            var both = listOf(0f to 0f, 0f to 0f)
            repeat(kotlin.math.round(seconds * 30).toInt()) {
                nanos += 33_333_333L
                now["SECOND"] = (nanos / 1_000_000_000L % 60).toDouble()
                now["MILLISECOND"] = (nanos / 1_000_000L % 1000).toDouble()
                felt.take(ax, ay, az, nanos)?.let { now["ACCELEROMETER_X"] = it[0].toDouble(); now["ACCELEROMETER_Y"] = it[1].toDouble(); now["ACCELEROMETER_Z"] = it[2].toDouble() }
                both = listOf(at(0), at(1))
                for (k in 0..1) widest[k] = maxOf(widest[k], hypot(both[k].first, both[k].second))
                each(both)
            }
            return both
        }
        now["ACCELEROMETER_X"] = 0.0; now["ACCELEROMETER_Y"] = 0.0; now["ACCELEROMETER_Z"] = 9.8

        val flat = run(3.0, 0f, 0f, 9.8f)
        for (p in flat) assertTrue("lying flat they sit in the middle: $flat", hypot(p.first, p.second) < 1f)

        // a small lean, 8 degrees: they run out to the rim and back, out and back, a few times before they settle
        val tilt = 9.8f * kotlin.math.sin(Math.toRadians(8.0)).toFloat()
        val path = ArrayList<List<Pair<Float, Float>>>()
        run(3.0, tilt, 0f, 9.7f) { path += it }
        val rest = path.last()
        for (k in 0..1) {
            val out = path.map { -it[k].first / rooms[k] }
            val settled = out.last()
            assertTrue("well out at a small lean: $settled", settled > 0.7f)
            // the captain: "googly eyes now erratic and not smooth". It eases out, swings past a little and comes back:
            // it turns round at most twice, and no frame jumps
            var turns = 0
            var going = 0f
            for ((a, b) in out.zipWithNext()) {
                if (abs(b - a) < 0.002f) continue
                val way = Math.signum(b - a)
                if (going != 0f && way != going) turns++
                going = way
            }
            assertTrue("eye $k turns round $turns times", turns <= 2)
            assertTrue("no jumps", out.zipWithNext().all { (a, b) -> abs(b - a) < 0.15f })
        }
        // the two eyes do not move as one
        val apart = path.maxOf { abs(it[0].first / rooms[0] - it[1].first / rooms[1]) }
        assertTrue("out of step by $apart", apart > 0.03f)
        assertTrue(abs(rest[1].first / rooms[1] - rest[0].first / rooms[0]) < 0.02f)

        // a slow lean, a little more each tenth of a second: a pupil only goes the way it is leaned
        run(3.0, 0f, 0f, 9.8f)
        val slow = ArrayList<Float>()
        for (step in 1..10) run(0.1, tilt * step / 10f, 0f, 9.7f) { slow += it[0].first }
        val back = slow.zipWithNext().maxOf { (a, b) -> b - a }
        assertTrue("steps back $back on a slow lean", back <= 0.3f)

        val held = run(3.0, 0f, 6f, 7.75f)
        for (k in 0..1) assertTrue("held up they fall to the bottom: $held", held[k].second > 0.6f * rooms[k])
        repeat(40) { k -> run(0.1, if (k % 2 == 0) 14f else -14f, 9f, 6f) }
        run(2.0, 9.8f, 0f, 0f); run(2.0, -9.8f, 0f, 0f); run(2.0, 0f, -9.8f, 0f)
        for (k in 0..1) assertTrue("never out of the white: ${widest[k]} in ${rooms[k]}", widest[k] <= rooms[k])

        // the time is there, and asleep the pupils keep still
        assertTrue(file.scene.all().any { it.tag == "DigitalClock" })
        assertFalse(file.sleep.all().any { "[ACCELEROMETER_" in it["value"] })
        assertTrue(File("src/main/assets/${FaceChoice.GOOGLY.preview(0)}").exists())
    }
}
