package com.bunnyos.faces

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// The captain's two reference clocks, in the system colour: the Dot (a bar for the minutes, a dot for the hour, nothing
// else) and the Rings (stacked discs, a mark on each). Both must read on every system colour.
class DotRingsFaceTest {
    private val xml = File("../watchface/src/main/res/raw/watchface.xml").readText()
    private fun face(f: FaceChoice, colour: Int, asleep: Boolean = false) =
        FaceFile.read(xml.byteInputStream(), f.mode, colour).let { if (asleep) it.sleep else it.scene }
    private fun String.rgb() = (0xFF000000.toInt().toLong() or removePrefix("#").toLong(16)).toInt()
    private fun Sequence<FaceNode>.hands(tag: String) = filter { it.tag == tag }.toList()

    @Test fun theDotHasABarAndADotThatStandOutOnEveryColourAndNothingElse() {
        for ((i, c) in FaceColours.all) {
            val f = face(FaceChoice.DOT, i)
            assertEquals("$i", c, f.all().first { it.tag == "Fill" }["color"].rgb())
            val dot = f.all().hands("HourHand").single()["tintColor"].rgb()
            val bar = f.all().hands("MinuteHand").single { it["resource"] == "dot_bar" }["tintColor"].rgb()
            assertTrue("$i dot", FaceContrast.contrast(dot, c) >= 1.8)
            assertTrue("$i bar", FaceContrast.contrast(bar, c) >= 1.5)
            assertTrue("no seconds, no numbers", f.all().none { it.tag == "SecondHand" || it.tag == "DigitalClock" })
        }
        val asleep = face(FaceChoice.DOT, 0, asleep = true).all().toList()
        assertEquals(listOf("amb_dot_dot", "amb_dot_bar"), asleep.filter { it.tag.endsWith("Hand") }.map { it["resource"] })
        assertTrue(File("src/main/assets/${FaceChoice.DOT.preview(0)}").exists())
    }

    @Test fun theRingsMarkHoursMinutesAndSecondsAwakeAndNoSecondsAsleep() {
        for ((i, c) in FaceColours.all) {
            val f = face(FaceChoice.RINGS, i)
            assertEquals("$i", c, f.all().first { it.tag == "Fill" }["color"].rgb())
            for (tag in listOf("HourHand", "MinuteHand", "SecondHand")) {
                val mark = f.all().hands(tag).single()["tintColor"].rgb()
                assertTrue("$i $tag", FaceContrast.contrast(mark, c) >= 1.5)
            }
        }
        val asleep = face(FaceChoice.RINGS, 0, asleep = true).all()
        assertFalse(asleep.any { it.tag == "SecondHand" })
        assertEquals(2, asleep.count { it.tag == "HourHand" || it.tag == "MinuteHand" })
        assertTrue(File("src/main/assets/${FaceChoice.RINGS.preview(0)}").exists())
    }
}
