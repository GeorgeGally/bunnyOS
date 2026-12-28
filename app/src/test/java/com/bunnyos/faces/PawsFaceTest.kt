package com.bunnyos.faces

import com.bunnyos.Candy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// The captain: "make another version of the hands watch face. but this time use cute bunny paws"; of the first one, thin
// arms with a paw print on the end: "the paws watch face is not cute enough"; and of the bunny that then sat in the
// middle of the dial in the system colour's candy: "no need for the bunny. just paws, and make the hands white also".
// A face of its own, with the Hands face kept beside it.
class PawsFaceTest {
    private val xml = File("../watchface/src/main/res/raw/watchface.xml").readText()
    private val pictures = File("../watchface/src/main/res/drawable-nodpi").list()!!.map { it.substringBeforeLast('.') }.toSet()
    private fun face(face: FaceChoice, colour: Int) = FaceFile.read(xml.byteInputStream(), face.mode, colour)
    private fun String.rgb() = (0xFF000000.toInt().toLong() or removePrefix("#").toLong(16)).toInt()

    @Test fun twoWhitePawsAndNoBunnyTellTheTimeOnEverySystemColour() {
        for ((i, c) in FaceColours.all) {
            val file = face(FaceChoice.PAWS, i)
            val paws = file.scene.all().toList()
            assertEquals("$i", c, paws.first { it.tag == "Fill" }["color"].rgb())
            // each hand is one picture in its own colours, white fur and pink beans: nothing tints it, on any colour
            assertEquals("$i", listOf("paws_hour" to "", "paws_min" to ""),
                paws.filter { it.tag == "HourHand" || it.tag == "MinuteHand" }.map { it["resource"] to it["tintColor"] })
            // just the paws: the marks, the heart that goes round for the seconds, the two hands and the button over the pivot
            assertEquals("$i", setOf("paws_marks", "paws_heart", "paws_hour", "paws_min", "paws_hub"), paws.map { it["resource"] }.filter { it.isNotEmpty() }.toSet())
            assertEquals("$i", Candy.behind(c), paws.first { node -> node.children.any { it["resource"] == "paws_heart" } }["tintColor"].rgb())
            assertTrue("$i", paws.none { it.tag == "SecondHand" })
            // every picture it shows, awake or always-on, is in the face, and none of the bunny's is left behind
            assertEquals("$i", emptySet<String>(), file.images() - pictures)
            assertEquals("$i", emptyList<String>(), pictures.filter { it.startsWith("paws_") || it.startsWith("amb_paws_") }.filter { it !in file.images() })
            // the Hands face is still there, with its gloves
            assertTrue("$i", face(FaceChoice.HANDS, i).scene.all().any { it.tag == "HourHand" && it["resource"] == "hands_hour" })
        }
    }

    @Test fun thePawsHaveTheirOwnPlaceInTheChooser() {
        // its number is the one a saved choice holds, whatever faces come after it
        assertEquals(18, FaceChoice.PAWS.value)
        assertEquals(1, FaceChoice.entries.count { it.value == 18 })
        assertTrue(File("src/main/assets/${FaceChoice.PAWS.preview(0)}").exists())
        assertTrue(File("../watchface/src/main/res/drawable-nodpi/icon_paws.webp").exists())
    }
}
