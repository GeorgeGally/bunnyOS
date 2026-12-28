package com.bunnyos.faces

import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Runs the Egg face's googly eyes, as watchface.xml has them, on a watch that is leaned, swung, shaken and held still. */
class EggEyesTest {
    private val xml = File("../watchface/src/main/res/raw/watchface.xml").readText()

    @Test fun `the pupils fall the way the watch leans, swing past and settle, and never leave the white`() {
        val scene = FaceFile.read(xml.byteInputStream(), FaceChoice.EGG.mode, 0).scene
        val pupils = scene.all().single { it["name"] == "pupils" }
        fun FaceNode.transform(target: String) = children.single { it.tag == "Transform" && it["target"] == target }
        val x = pupils.transform("x"); val y = pupils.transform("y")
        val jiggle = pupils.all().single { it["name"] == "rattle" }
        val jx = jiggle.transform("x"); val jy = jiggle.transform("y")
        // the room a pupil has: the white's radius less its own, from the drawing itself
        val discs = pupils.all().filter { it.tag == "Ellipse" }.map { it.num("width") / 2f }.toList()
        val whites = scene.all().filter { it.tag == "Ellipse" && it.all().any { s -> s.tag == "Stroke" } }.map { it.num("width") / 2f }.toList()
        val room = whites.first() - discs.first()

        val now = HashMap<String, Double>()
        val felt = FeltMovement(0f, 6f, 7.75f)
        var nanos = 0L
        var widest = 0f
        fun run(seconds: Double, ax: Float, ay: Float, az: Float): Pair<Float, Float> {
            var at = 0f to 0f
            repeat(kotlin.math.round(seconds * 30).toInt()) {
                nanos += 33_333_333L
                now["SECOND"] = (nanos / 1_000_000_000L % 60).toDouble()
                now["MILLISECOND"] = (nanos / 1_000_000L % 1000).toDouble()
                felt.take(ax, ay, az, nanos)?.let { now["ACCELEROMETER_X"] = it[0].toDouble(); now["ACCELEROMETER_Y"] = it[1].toDouble(); now["ACCELEROMETER_Z"] = it[2].toDouble() }
                at = x.wanted(now, nanos) + jx.wanted(now, nanos) to y.wanted(now, nanos) + jy.wanted(now, nanos)
                widest = maxOf(widest, hypot(at.first, at.second))
            }
            return at
        }
        now["ACCELEROMETER_X"] = 0.0; now["ACCELEROMETER_Y"] = 6.0; now["ACCELEROMETER_Z"] = 7.75

        // a wrist held up to read it: the pupils rest low, as googly eyes do
        val held = run(3.0, 0f, 6f, 7.75f)
        assertEquals(0f, held.first, 0.3f)
        assertTrue("$held", held.second > 2f)
        // the left side of the watch down (+x): they roll to the left
        val left = run(3.0, 7f, 6f, 3f)
        assertTrue("$left", left.first < -2f)
        // flung to the right side down they pass where they will rest, then come back to it
        var past = 0f
        repeat(30) { past = maxOf(past, run(0.033, -7f, 6f, 3f).first) }
        val right = run(3.0, -7f, 6f, 3f)
        assertTrue("swings past $past before it rests at ${right.first}", past > right.first + 0.1f)
        // a shake rattles them, however hard, inside the white
        repeat(40) { k -> run(0.1, if (k % 2 == 0) 14f else -14f, 9f, 6f) }
        assertTrue("$widest in $room", widest <= room)
        // still again, they settle where they started
        val settled = run(4.0, 0f, 6f, 7.75f)
        assertEquals(held.first, settled.first, 0.3f)
        assertEquals(held.second, settled.second, 0.3f)

        // the captain: "egg watch face eyes, dont follow movement enough". Lying flat they sit in the middle; a small
        // lean (15 degrees, to the side) takes them right out to the edge of the white, and quickly
        val flat = run(3.0, 0f, 0f, 9.8f)
        assertTrue("$flat", hypot(flat.first, flat.second) < 0.5f)
        val tilt = 9.8f * kotlin.math.sin(Math.toRadians(15.0)).toFloat()
        val soon = run(0.4, tilt, 0f, 9.47f)
        assertTrue("after 0.4 s ${soon.first} of $room", soon.first < -0.6f * room)
        val out = run(3.0, tilt, 0f, 9.47f)
        // most of the way: the white's rim is part of the room, so the edge a pupil can touch is a little short of it
        assertTrue("${out.first} of $room", out.first < -0.7f * room)
        assertTrue("$widest in $room", widest <= room)
    }
}
