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
        for (face in FaceChoice.entries) for (colour in FaceColours.all.keys) {
            val file = File("../watchface/src/main/res/raw/watchface.xml").inputStream().use { FaceFile.read(it, face.mode, colour) }
            assertTrue("${face.mode} is empty", file.scene.child("ListConfiguration")!!.children.single().children.isNotEmpty())
            assertEquals(face.mode, emptySet<String>(), file.images() - art.toSet())
            for (node in file.scene.all()) {
                assertTrue("${node.tag} in ${face.mode}", node.tag in DRAWN)
                for (source in listOf(node["value"].takeIf { node.tag == "Transform" }, node.text.takeIf { node.tag == "Expression" })) source?.let(FaceFormula::parse)
            }
        }
    }

    /** Asleep the watch must show the time in every look, never an empty black screen. */
    @Test fun `every look tells the time when the watch sleeps`() {
        for (face in FaceChoice.entries) {
            val file = File("../watchface/src/main/res/raw/watchface.xml").inputStream().use { FaceFile.read(it, face.mode, 0) }
            val nodes = file.sleep.all().toList()
            assertTrue(face.mode, nodes.any { it.tag == "DigitalClock" || it.tag == "AnalogClock" } || nodes.count { "[MINUTE]" in it["value"] } > 0)
            for (node in nodes) {
                assertTrue("${node.tag} asleep in ${face.mode}", node.tag in DRAWN)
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
            assertEquals(face.mode, FaceColours.all.size, FaceColours.all.keys.map { parts(face, it) }.toSet().size)
    }

    @Test fun `the Gradient wedge lies the short way between the hands, and its shade falls away from the minute on the wedge's side`() {
        val file = File("../watchface/src/main/res/raw/watchface.xml").inputStream().use { FaceFile.read(it, "gradient", 0) }
        val arc = file.scene.all().single { it.tag == "Arc" }
        val shades = file.scene.all().single { it.tag == "Condition" }
        fun FaceNode.at(target: String, now: Map<String, Double>) = children.single { it.tag == "Transform" && it["target"] == target }.let { it.formula(it["value"])(now) }
        for (h in 0..23) for (m in 0..59) {
            val now = mapOf("HOUR_0_23" to h.toDouble(), "MINUTE" to m.toDouble(), "SECOND" to 0.0)
            val hour = (h % 12 * 60 + m) / 2.0
            val minute = m * 6.0
            val from = arc.at("startAngle", now)
            val to = arc.at("endAngle", now)
            assertTrue("$h:$m $from-$to", to - from in 0.0..180.0)
            assertEquals("$h:$m", setOf(hour, minute), setOf(from % 360, to % 360))
            val before = shades.child("Expressions")!!.children.single().let { it.formula(it.text)(now) != 0.0 }
            val shade = shades.child(if (before) "Compare" else "Default")!!.children.single()
            assertEquals("$h:$m", minute, shade.at("angle", now), 0.0)
            // clockwise from the minute when the wedge is
            assertEquals("$h:$m", if (to > from && from % 360 == minute) "grad_shade_on" else "grad_shade_back", shade.child("Image")!!["resource"])
        }
    }

    @Test fun `the Hands hour's sleeve and cuff are gone while the minute's lie over them, at every overlap`() {
        val xml = File("../watchface/src/main/res/raw/watchface.xml").readText()
        // every copy: each colour, awake and always-on, as a system pick and as the app's choice
        val formulas = Regex("<Group name=\"hour_cuff\"[^>]*><Transform target=\"alpha\" value=\"([^\"]+)\"").findAll(xml).map { it.groupValues[1] }.toList()
        assertEquals(2 * (FaceColours.all.size + 1), formulas.size)
        val awake = FaceFile.read(xml.byteInputStream(), "hands", 0).scene.all().single { it["name"] == "hour_cuff" }
        assertEquals(listOf("hands_hour_arm", "hands_hour_cuff"), awake.all().filter { it.tag == "HourHand" }.map { it["resource"] }.toList())
        for (source in formulas.toSet()) {
            val alpha = FaceFormula.parse(source)
            for (h in 0..23) for (m in 0..59) for (s in if ("SECOND" in source) 0..59 else 0..0) {
                val minute = m + s / 60.0
                val turn = (h % 12 * 30 + minute / 2 - minute * 6).mod(360.0)
                val apart = minOf(turn, 360 - turn)
                val shown = alpha(mapOf("HOUR_0_23" to h.toDouble(), "MINUTE" to m.toDouble(), "SECOND" to s.toDouble()))
                // slivers show up to 11 degrees apart
                if (apart <= 12) assertEquals("$h:$m:$s", 0.0, shown, 1e-6)
                else if (apart >= 13) assertEquals("$h:$m:$s", 255.0, shown, 1e-6)
                else assertTrue("$h:$m:$s $shown", shown in 0.0..255.0)
            }
        }
    }

    @Test fun `every look with numbers has the seconds on the line of the time, in its size and colour, and none always-on`() {
        val xml = File("../watchface/src/main/res/raw/watchface.xml").readText()
        // the Friend's sign has room for big hours and minutes only, and so have the fat digits of the pictures and the Water
        val faces = FaceChoice.entries - listOf(FaceChoice.FRIEND, FaceChoice.HANDS, FaceChoice.PAWS, FaceChoice.ROMAN, FaceChoice.DOT, FaceChoice.RINGS, FaceChoice.GRADIENT, FaceChoice.ORBIT, FaceChoice.DIAL, FaceChoice.WATER, FaceChoice.WATER_HANDS, FaceChoice.GOOGLY) - PICTURES
        // one TimeText is one line, one size and one colour
        for (face in faces) {
            // on a dark colour the Amber, Blocks and Rows scenes are drawn over in white: the last time is the one seen
            val drawn = FaceFile.read(xml.byteInputStream(), face.mode, 8).scene.all().filter { it.tag == "DigitalClock" }.toList()
            val rows = drawn.takeLast(if (face == FaceChoice.BLOCKS) 3 else 1)
            val times = rows.map { it.child("TimeText")!! }
            assertEquals(face.mode, if (face == FaceChoice.BLOCKS) listOf("hh", "mm", "ss") else listOf("h:mm:ss"), times.map { it["format"] })
            val ink = times.last().children.single()
            if (face == FaceChoice.BLOCKS) {
                assertEquals("seconds beside the minutes", rows[1]["y"] to rows[1]["height"], rows[2]["y"] to rows[2]["height"])
                assertEquals(times[1].children.single()["size"], ink["size"])
            }
            when (face) {
                FaceChoice.BIG -> assertEquals("white on Violet", "#ffffffff", ink["color"])
                // Violet's candy, on the black strip
                FaceChoice.MONDRIAN -> assertEquals("lime", "#ffb6f23a", ink["color"])
                FaceChoice.NUMBERS -> assertEquals(face.mode, "puffy_8", ink["family"])
                FaceChoice.NIGHT -> assertEquals("white on Violet", "#ffffffff", ink["color"])
                // the whole face is the system colour, a dark one, so its digits are white
                else -> assertEquals(face.mode, setOf("blkw"), times.map { it.children.single()["family"] }.toSet())
            }
        }
        val ambient = xml.substringAfter("<Group name=\"ambient\"").substringBefore("<ComplicationSlot")
        assertFalse("format=\"ss\"" in ambient || ":ss\"" in ambient)
    }

    @Test fun `the Friend holds a sign with the time in the system colour, hops, and waves as the minute starts`() {
        val xml = File("../watchface/src/main/res/raw/watchface.xml").readText()
        for (animal in listOf("bunny", "fox")) {
            val scene = FaceFile.read(xml.byteInputStream(), "friend", 8, animal).scene
            val sign = scene.all().single { it["name"] == "friend_sign" }
            val time = sign.all().single { it.tag == "TimeText" }
            assertEquals("h:mm", time["format"])
            assertEquals("sign_8", time.children.single()["family"])
            assertTrue((sign.all() + scene.all()).filter { it.tag == "Image" }.map { it["resource"] }.toSet()
                .containsAll(listOf("friend_sign_8", "f_${animal}_8_a", "f_${animal}_8_b", "f_${animal}_8_w", "f_${animal}_8_l", "f_${animal}_8_r")))
            fun at(second: Double) = mapOf("SECOND" to second.toInt().toDouble(), "MILLISECOND" to second % 1 * 1000)
            fun moved(name: String, target: String, second: Double) = scene.all().single { it["name"] == name }.children
                .single { it.tag == "Transform" && it["target"] == target }.let { FaceFormula.parse(it["value"])(at(second)) }
            // a hop every six seconds, and still in between
            assertTrue(moved("friend_hop", "y", 6.225) < -8)
            assertEquals(0.0, moved("friend_hop", "y", 9.0), 1e-3)
            // the right arm is down behind the sign, holding it, except for the first seconds of a minute
            assertEquals(118.0, moved("wave", "angle", 30.0), 0.0)
            assertEquals(255.0, moved("grip", "alpha", 30.0), 0.0)
            assertTrue(moved("wave", "angle", 1.5) in -12.0..12.0)
            assertEquals(0.0, moved("grip", "alpha", 1.5), 0.0)
            assertTrue((0..50).map { moved("wave", "angle", 0.5 + it * .05) }.let { it.max() - it.min() } > 20)
        }
        // always-on: the outlines and the time, and nothing that moves
        val ambient = xml.substringAfter("<Group name=\"ambient\"").substringAfter("<ListOption id=\"friend\">").substringBefore("<ListOption id=\"hands\">")
        assertTrue("format=\"h:mm\"" in ambient && "family=\"line\"" in ambient)
        assertFalse("Transform" in ambient || "PartText" in ambient)
    }

    @Test fun `formulas follow the usual order`() {
        val v = mapOf("MINUTE" to 30.0, "HOUR_0_23" to 22.0)
        fun of(s: String) = FaceFormula.parse(s)(v)
        assertEquals(315.0, of("clamp((([HOUR_0_23] % 12) * 60 + [MINUTE]) * 0.5, 2, 360)"), 0.0)
        assertEquals(1.0, of("([HOUR_0_23] * 60 + [MINUTE]) >= 1290 || [MINUTE] < 3"), 0.0)
        assertEquals(0.0, of("10 - 4 - 6"), 0.0)
    }

    private fun FaceNode.color() = this["color"].removePrefix("#").toLong(16).toInt()

    private companion object {
        /** The picture faces have room for big hours and minutes only: PictureFacesTest. */
        val PICTURES = setOf(FaceChoice.EGG, FaceChoice.PEEK, FaceChoice.GARDEN, FaceChoice.FISH)
        val DRAWN = setOf(
            "Group", "Variant", "ListConfiguration", "ListOption", "Condition", "Expressions", "Expression", "Compare", "Default",
            "PartImage", "Image", "PartDraw", "Rectangle", "RoundRectangle", "Ellipse", "Arc", "Fill", "Stroke", "Transform",
            "PartText", "Text", "Font", "Template", "Parameter", "DigitalClock", "TimeText", "BitmapFont",
            "AnalogClock", "HourHand", "MinuteHand", "SecondHand", "Tick", "Sweep", "Launch", "Animation",
        )
    }
}
