package com.bunnyos.faces

import com.bunnyos.Candy
import com.bunnyos.face.ClockPalette
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceContrastTest {
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()

    /** Colours the app does not offer, and some it might. */
    private val invented = mapOf(
        "navy" to 0xFF0B1F4D, "black" to 0xFF000000, "dark green" to 0xFF0D3B1E, "mid purple" to 0xFF7A4FB8, "yellow" to 0xFFFFE100,
        "white" to 0xFFFFFFFF, "brown" to 0xFF4A2A14, "deep purple" to 0xFF2D0F4F, "red" to 0xFFFF0000, "grey" to 0xFF808080,
    ).mapValues { it.value.toInt() } + (0..0xFFFFFF step 0x33).filter { it and 0xFF in listOf(0, 0x99, 0xFF) && it shr 8 and 0xFF in listOf(0x33, 0xCC) }
        .associate { "#%06x".format(it) to (black or it) }

    @Test fun `luminance and contrast are WCAG's`() {
        assertEquals(0.0, FaceContrast.luminance(black), 0.0)
        assertEquals(1.0, FaceContrast.luminance(white), 1e-9)
        assertEquals(0.2126, FaceContrast.luminance(0xFFFF0000.toInt()), 1e-9)
        assertEquals(21.0, FaceContrast.contrast(black, white), 1e-9)
        assertEquals(21.0, FaceContrast.contrast(white, black), 1e-9)
        assertEquals(4.54, FaceContrast.contrast(0xFF767676.toInt(), white), 0.01)
        assertEquals(1.0, FaceContrast.contrast(0xFF123456.toInt(), 0xFF123456.toInt()), 0.0)
    }

    @Test fun `dark colours are told from light ones`() {
        for (name in listOf("navy", "black", "dark green", "mid purple", "brown", "deep purple")) assertTrue(name, FaceContrast.isDark(invented.getValue(name)))
        for (name in listOf("yellow", "white")) assertFalse(name, FaceContrast.isDark(invented.getValue(name)))
    }

    @Test fun `every colour is moved until it can be read, and no further`() {
        for ((name, c) in invented) {
            val sign = FaceContrast.contrast(FaceContrast.signInk(c), FaceContrast.signPanel(c))
            for ((what, ratio) in listOf(
                "white on it" to FaceContrast.contrast(FaceContrast.darkened(c, white), white),
                "it on black" to FaceContrast.contrast(FaceContrast.lightened(c, black), black),
                "it on the dial" to FaceContrast.contrast(FaceContrast.onDial(c), ClockPalette.DIAL_SHADE),
                "the sign" to sign,
            )) assertTrue("$name, $what: $ratio", ratio >= FaceContrast.MIN)
        }
        // already far enough apart: left alone
        val navy = invented.getValue("navy")
        assertEquals(navy, FaceContrast.darkened(navy, white))
        assertEquals(navy, FaceContrast.onDial(navy))
        assertEquals(invented.getValue("yellow"), FaceContrast.lightened(invented.getValue("yellow"), black))
    }

    private val xml = File("../watchface/src/main/res/raw/watchface.xml").readText()
    private fun scene(face: FaceChoice, colour: Int) = FaceFile.read(xml.byteInputStream(), face.mode, colour).scene
    private fun String.rgb() = (black.toLong() or removePrefix("#").toLong(16)).toInt()
    private fun FaceNode.inks() = all().map { it["color"] }.filter { it.isNotEmpty() && (it.length == 7 || it.startsWith("#ff")) }.map { it.rgb() }.toList()
    private fun FaceNode.fonts() = all().filter { it.tag == "BitmapFont" }.map { it["family"] }.toList()

    /** WCAG's floor for large text: every figure on a face is bold and at least 26 of the face's 450 units. */
    private val large = 3.0

    @Test fun `faces that lie on the system colour are white on a dark one and ink on a light one`() {
        for (face in listOf(FaceChoice.AMBER, FaceChoice.BLOCKS, FaceChoice.ROWS)) for ((i, c) in FaceColours.all) {
            val scene = scene(face, i)
            val layers = scene.child("ListConfiguration")!!.children.single().children
            val top = layers.last { it.tag == "ListConfiguration" }.children.single()
            val dark = FaceContrast.isDark(c)
            assertEquals("${face.mode} $i", dark, top.child("PartDraw") != null)
            val shown = if (dark) top.inks() else layers.filter { it !== layers.last { l -> l.tag == "ListConfiguration" } }.flatMap { it.inks() }
            // the system colour itself, never a shade of it
            assertEquals("${face.mode} $i", c, shown.first())
            for (ink in shown.drop(1)) assertTrue("${face.mode} $i", FaceContrast.contrast(ink, c) >= large)
            assertEquals("${face.mode} $i", setOf(if (dark) "blkw" else "blk"), (if (dark) top.fonts() else scene.fonts()).toSet())
        }
    }

    @Test fun `the other faces stand on the system colour, with their figures in its candy and their writing readable`() {
        for ((i, c) in FaceColours.all) {
            val candy = Candy.behind(c)
            fun read(face: FaceChoice, ink: Int, back: Int) = FaceContrast.contrast(ink, back).let { assertTrue("${face.mode} $i: $it", it >= large) }
            fun FaceNode.ground() = all().first { it.tag == "Fill" }["color"].rgb()

            for (face in listOf(FaceChoice.BIG, FaceChoice.NIGHT)) scene(face, i).let { s ->
                assertEquals("${face.mode} $i", c, s.ground())
                s.all().filter { it.tag == "Font" && it["color"].isNotEmpty() }.forEach { read(face, it["color"].rgb(), c) }
            }
            assertEquals("the moon $i", candy, scene(FaceChoice.NIGHT, i).all().single { it.tag == "PartImage" && it.child("Image")?.get("resource") == "night_moon" }["tintColor"].rgb())
            scene(FaceChoice.ORBIT, i).let { orbit ->
                assertEquals(c, orbit.ground())
                val bars = orbit.all().filter { it.tag == "Arc" }.map { it.child("Stroke")!!["color"].rgb() }.toSet()
                assertTrue("orbit $i: $bars", candy in bars)
            }
            scene(FaceChoice.MONDRIAN, i).let { mond ->
                assertEquals(c, mond.ground())
                val time = mond.all().single { it.tag == "TimeText" }.child("Font")!!["color"].rgb()
                // the strip is black under a light candy, and a deep shade of a dark one under white
                val deep = FaceContrast.isDark(candy)
                assertEquals("mondrian $i", if (deep) white else FaceContrast.lightened(candy, black), time)
                read(FaceChoice.MONDRIAN, time, if (deep) FaceContrast.darkened(candy, white) else black)
            }
            scene(FaceChoice.GRADIENT, i).let { bowl ->
                assertEquals(c, bowl.ground())
                assertEquals("gradient $i", candy, bowl.all().single { it.tag == "Arc" }.child("Stroke")!!["color"].rgb())
            }
        }
    }

    /** The app draws its own Dial and its second hand; the generator draws the rest. Both take the Friend's candy. */
    @Test fun `the app and the generator agree on the colour of the second hand`() {
        for ((i, c) in FaceColours.all) {
            val second = scene(FaceChoice.DIAL, i).all().single { it.tag == "SecondHand" && it["tintColor"].isNotEmpty() }["tintColor"].rgb()
            assertEquals("$i", Candy.behind(c), second)
            assertTrue("$i", Candy.behind(c) in scene(FaceChoice.NUMBERS, i).inks())
        }
    }
}
