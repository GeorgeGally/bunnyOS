package com.bunnyos.faces

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WornFaceTest {
    /** A scene edited beyond what the app can draw must fail here, not on the watch. */
    @Test fun `every look can be read, with all its images and formulas`() {
        val art = File("../watchface/src/main/res/drawable-nodpi").list()!!.map { it.substringBeforeLast('.') }
        for (face in FaceChoice.entries) for (colour in FaceColours.all.indices) {
            val file = File("../watchface/src/main/res/raw/watchface.xml").inputStream().use { FaceFile.read(it, face.mode, colour) }
            assertTrue("${face.mode} is empty", file.scene.child("ListConfiguration")!!.children.single().children.isNotEmpty())
            assertEquals(face.mode, emptySet<String>(), file.images() - art.toSet())
            for (node in file.scene.all()) {
                assertTrue("${node.tag} in ${face.mode}", node.tag in DRAWN)
                for (source in listOf(node["value"].takeIf { node.tag == "Transform" }, node.text.takeIf { node.tag == "Expression" })) source?.let(FaceFormula::parse)
            }
        }
    }

    @Test fun `every look changes with the system colour`() {
        fun parts(face: FaceChoice, colour: Int): List<String> {
            val file = File("../watchface/src/main/res/raw/watchface.xml").inputStream().use { FaceFile.read(it, face.mode, colour) }
            return file.scene.all().flatMap { sequenceOf(it["color"], it["tintColor"]) }.toList() + file.images().sorted()
        }
        for (face in FaceChoice.entries)
            assertEquals(face.mode, FaceColours.all.size, FaceColours.all.indices.map { parts(face, it) }.toSet().size)
    }

    @Test fun `the Gradient sector runs the short way between the hour and the minute`() {
        val file = File("../watchface/src/main/res/raw/watchface.xml").inputStream().use { FaceFile.read(it, "gradient", 0) }
        val arc = file.scene.all().single { it.tag == "Arc" }
        fun at(target: String, h: Int, m: Int) = FaceFormula.parse(arc.children.single { it.tag == "Transform" && it["target"] == target }["value"])(
            mapOf("HOUR_0_23" to h.toDouble(), "MINUTE" to m.toDouble(), "SECOND" to 0.0))
        for (h in 0..23) for (m in 0..59) {
            val from = at("startAngle", h, m)
            val to = at("endAngle", h, m)
            assertTrue("$h:$m $from-$to", to - from in 0.0..180.0)
            assertEquals("$h:$m", setOf((h % 12 * 60 + m) / 2.0, m * 6.0), setOf(from % 360, to % 360))
        }
    }

    @Test fun `every look with numbers shows seconds awake, and none does always-on`() {
        val xml = File("../watchface/src/main/res/raw/watchface.xml").readText()
        for (face in listOf(FaceChoice.FRIEND, FaceChoice.BIG, FaceChoice.NIGHT, FaceChoice.AMBER, FaceChoice.BLOCKS, FaceChoice.ROWS, FaceChoice.MONDRIAN, FaceChoice.NUMBERS)) {
            val scene = FaceFile.read(xml.byteInputStream(), face.mode, 0).scene
            assertEquals(face.mode, 1, scene.all().count { it.tag == "TimeText" && "ss" in it["format"] })
        }
        val ambient = xml.substringAfter("<Group name=\"ambient\"").substringBefore("<ComplicationSlot")
        assertFalse("format=\"ss\"" in ambient || ":ss\"" in ambient)
    }

    @Test fun `formulas follow the usual order`() {
        val v = mapOf("MINUTE" to 30.0, "HOUR_0_23" to 22.0)
        fun of(s: String) = FaceFormula.parse(s)(v)
        assertEquals(315.0, of("clamp((([HOUR_0_23] % 12) * 60 + [MINUTE]) * 0.5, 2, 360)"), 0.0)
        assertEquals(1.0, of("([HOUR_0_23] * 60 + [MINUTE]) >= 1290 || [MINUTE] < 3"), 0.0)
        assertEquals(0.0, of("10 - 4 - 6"), 0.0)
    }

    private companion object {
        val DRAWN = setOf(
            "Group", "Variant", "ListConfiguration", "ListOption", "Condition", "Expressions", "Expression", "Compare", "Default",
            "PartImage", "Image", "PartDraw", "Rectangle", "RoundRectangle", "Ellipse", "Arc", "Fill", "Stroke", "Transform",
            "PartText", "Text", "Font", "Template", "Parameter", "DigitalClock", "TimeText", "BitmapFont",
            "AnalogClock", "HourHand", "MinuteHand", "SecondHand", "Tick", "Launch",
        )
    }
}
