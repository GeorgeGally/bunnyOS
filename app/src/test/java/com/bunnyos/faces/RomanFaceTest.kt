package com.bunnyos.faces

import com.bunnyos.Candy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// The captain: "add a watch face with roman numerals", readable for a child: the numerals and hands in the colour's own
// ink, white on a dark colour.
class RomanFaceTest {
    private val xml = File("../watchface/src/main/res/raw/watchface.xml").readText()
    private fun scene(colour: Int) = FaceFile.read(xml.byteInputStream(), FaceChoice.ROMAN.mode, colour).scene
    private fun String.rgb() = (0xFF000000.toInt().toLong() or removePrefix("#").toLong(16)).toInt()

    @Test fun theNumeralsAndHandsStandOutOnEveryColour() {
        assertEquals(FaceChoice.entries.indexOf(FaceChoice.ROMAN) + 1, FaceChoice.ROMAN.value)
        for ((i, c) in FaceColours.all) {
            val face = scene(i)
            assertEquals("$i", c, face.all().first { it.tag == "Fill" }["color"].rgb())
            val numerals = face.all().single { it.tag == "PartImage" && it.children.any { k -> k["resource"] == "roman_numerals" } }["tintColor"].rgb()
            // WCAG's large-text floor for the numerals; white on every dark colour
            assertTrue("$i numerals", FaceContrast.contrast(numerals, c) >= 3.0)
            if (FaceContrast.isDark(c)) assertEquals("$i", 0xFFFFFFFF.toInt(), numerals)
            for (hand in listOf("HourHand", "MinuteHand")) {
                val layers = face.all().filter { it.tag == hand }.associate { it["resource"] to it["tintColor"].rgb() }
                assertEquals("$i $hand", numerals, layers.entries.single { it.key.endsWith("_body") }.value)
                assertEquals("$i $hand", Candy.behind(c), layers.entries.single { it.key.endsWith("_dot") }.value)
            }
            assertTrue("$i", face.all().any { it.tag == "SecondHand" })
        }
        assertTrue(File("src/main/assets/${FaceChoice.ROMAN.preview(0)}").exists())
    }
}
