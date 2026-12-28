package com.bunnyos.faces

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Egg, Bunny, Caterpillar and Fish faces, as watchface.xml has them. */
class PictureFacesTest {
    private val xml = File("../watchface/src/main/res/raw/watchface.xml").readText()
    private val faces = listOf(FaceChoice.EGG, FaceChoice.PEEK, FaceChoice.GARDEN, FaceChoice.FISH)
    private val digital = faces - FaceChoice.GARDEN
    private fun file(face: FaceChoice, colour: Int) = FaceFile.read(xml.byteInputStream(), face.mode, colour)
    private fun String.rgb() = removePrefix("#").toLong(16).toInt()
    private fun FaceNode.fills() = all().filter { it.tag == "Fill" }.map { it["color"].rgb() }.toList()

    /** The colour of the digits a font draws with, from the generator: the fonts are pictures. */
    private fun ink(font: String, back: Int) = when (font) {
        "fat_white" -> 0xFFFFFFFF.toInt()
        "fat_ink" -> 0xFF1B1512.toInt()
        else -> error("$font on $back")
    }

    @Test fun `the time is live, in fat digits that fit the screen at any hour`() {
        for (face in digital) {
            val file = file(face, 0)
            val text = file.scene.all().single { it.tag == "TimeText" }
            assertEquals("h:mm", text["format"])
            val font = text.child("BitmapFont")!!
            val glyphs = file.fonts.getValue(font["family"])
            val widest = (1..12).flatMap { h -> (0..59).map { "%d:%02d".format(h, it) } }
                .maxOf { time -> time.sumOf { glyphs.getValue(it.toString()).num("width").toDouble() } } * font.num("size") / glyphs.getValue("0").num("height")
            assertTrue("${face.mode} $widest", widest < 385)
        }
        val hands = file(FaceChoice.GARDEN, 0).scene.all().map { it.tag }.toList()
        assertTrue("HourHand" in hands && "MinuteHand" in hands)
    }

    @Test fun `the backdrop is the system colour, and the digits read on it`() {
        val white = 0xFFFFFFFF.toInt()
        for ((i, c) in FaceColours.all) {
            assertEquals(c, file(FaceChoice.EGG, i).scene.fills().first())
            assertEquals(c, file(FaceChoice.PEEK, i).scene.fills().first())
            assertEquals(c, file(FaceChoice.GARDEN, i).scene.fills().first())
            assertEquals("the sky of the fish is the system colour itself", c, file(FaceChoice.FISH, i).scene.fills().first())
            fun font(face: FaceChoice) = file(face, i).scene.all().single { it.tag == "BitmapFont" }["family"]
            // fat digits, WCAG's floor for large text
            assertTrue("$i", FaceContrast.contrast(ink(font(FaceChoice.EGG), c), c) >= 3.0)
            assertEquals("the deep shade of the colour itself", "fat_$i", font(FaceChoice.PEEK))
            val sea = file(FaceChoice.FISH, i).scene.all().first { it["name"] == "pond" }.fills().last()
            assertTrue("$i", FaceContrast.contrast(ink(font(FaceChoice.FISH), sea), sea) >= 2.6)
        }
    }

    /** Every movement takes a whole part of a minute, so the seconds going back to 0 cannot be seen. */
    @Test fun `nothing jumps as a minute ends`() {
        for (face in faces) for (group in file(face, 0).scene.all()) for (node in group.children) {
            if (node.tag != "Transform") continue
            val formula = FaceFormula.parse(node["value"])
            // on a wrist held still to be read
            fun at(ms: Int) = formula(mapOf("SECOND" to (ms / 1000).toDouble(), "MILLISECOND" to (ms % 1000).toDouble(),
                "ACCELEROMETER_X" to 0.0, "ACCELEROMETER_Y" to 6.0, "ACCELEROMETER_Z" to 7.75))
            val jump = kotlin.math.abs(at(59_999) - at(0))
            when {
                // the strip of waves goes back by one whole wave
                group.child("Image")?.get("resource") == "fish_wave" -> assertEquals(150.0, jump, 0.05)
                // a bubble goes back down while it cannot be seen
                group["name"] == "bubble" && node["target"] == "y" -> {
                    val shown = FaceFormula.parse(group.children.single { it["target"] == "alpha" }["value"])
                    for (ms in 0 until 60_000) if (kotlin.math.abs(at((ms + 1) % 60_000) - at(ms)) > 1)
                        assertTrue("$ms", shown(mapOf("SECOND" to (ms / 1000).toDouble(), "MILLISECOND" to (ms % 1000).toDouble())) < 2)
                }
                else -> assertTrue("${face.mode} ${node["value"]}: $jump", jump < 0.5)
            }
        }
    }

    @Test fun `always-on is outlines and the time, and nothing moves`() {
        val group = xml.substringAfter("<Group name=\"ambient\"").substringBefore("<ComplicationSlot")
        for (face in faces) {
            val scene = group.substringAfter("<!-- styles:${face.mode} ambient begin -->").substringBefore("<!-- styles:${face.mode} ambient end -->")
            assertTrue(face.mode, if (face in digital) "family=\"fat_line\"" in scene else "MinuteHand" in scene)
            assertFalse(face.mode, "Transform" in scene || "SECOND" in scene)
            assertTrue(face.mode, Regex("resource=\"(\\w+)\"").findAll(scene).all { it.groupValues[1].startsWith("amb_") })
        }
    }
}
