package com.bunnyos.faces

import android.content.SharedPreferences
import com.bunnyos.Accent
import java.io.File
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceChoiceTest {
    private val saved = mutableMapOf<String, Any?>()

    @Test fun `nothing chosen means the dial`() {
        assertEquals(FaceChoice.DIAL, FaceChoiceStore(prefs()).choice)
    }

    @Test fun `every choice is still there in a new store`() {
        for (face in FaceChoice.entries) {
            FaceChoiceStore(prefs()).choice = face
            assertEquals(face, FaceChoiceStore(prefs()).choice)
        }
    }

    @Test fun `a saved Auto, or any face that no longer exists, is the dial`() {
        for (gone in listOf("AUTO", "CUCKOO")) {
            saved["choice"] = gone
            assertEquals(FaceChoice.DIAL, FaceChoiceStore(prefs()).choice)
        }
    }

    @Test fun `a saved digital clock is the one numbers clock`() {
        saved["choice"] = "DIGITAL"
        assertEquals(FaceChoice.NUMBERS, FaceChoiceStore(prefs()).choice)
    }

    @Test fun `the choice and the active flag do not disturb each other`() {
        val store = FaceChoiceStore(prefs())
        assertFalse(store.active)
        store.choice = FaceChoice.ORBIT
        store.active = true
        assertEquals(FaceChoice.ORBIT, store.choice)
        assertTrue(store.active)
        store.active = false
        assertEquals(FaceChoice.ORBIT, store.choice)
    }

    @Test fun `the numbers sent match the face's own modes and its app-choice slot`() {
        val xml = File("../watchface/src/main/res/raw/watchface.xml").readText()
        val options = xml.substringAfter("<ListConfiguration id=\"mode\"").substringBefore("</ListConfiguration>")
        val modes = Regex("<ListOption id=\"(\\w+)\"").findAll(options).map { it.groupValues[1] }.toList()
        val faces = FaceChoice.entries.sortedBy { it.value }
        assertEquals(modes, faces.map { it.mode })
        assertEquals((1..modes.size).toList(), faces.map { it.value })

        val slot = xml.substringAfter("<!-- choice:slot begin -->").substringBefore("<!-- choice:slot end -->")
        val read = Regex("name=\"app_(\\w+)\"><!\\[CDATA\\[\\[COMPLICATION.RANGED_VALUE_VALUE] == (\\d+)]]>").findAll(slot)
            .map { it.groupValues[1] to it.groupValues[2].toInt() }.toList()
        val sent = faces.map { it.mode to it.value }
        assertEquals("awake then always-on", sent + sent, read)
    }

    @Test fun `every system colour has its own number, the same in the app, the face and its app-choice slot`() {
        assertEquals(emptySet<Int>(), Accent.choices.toSet() - FaceColours.all.toSet())
        assertEquals(FaceColours.all.size, FaceColours.all.toSet().size)
        val generator = File("../tools/generate-watchface-styles.py").readText().substringAfter("\nCOLOURS = [").substringBefore("]")
        assertEquals(FaceColours.all.map { "#%06x".format(it and 0xFFFFFF) }, Regex("#\\w{6}").findAll(generator).map { it.value }.toList())

        val xml = File("../watchface/src/main/res/raw/watchface.xml").readText()
        val options = xml.substringAfter("<ListConfiguration id=\"colour\" displayName").substringBefore("</ListConfiguration>")
        assertEquals(FaceColours.all.indices.map { "c$it" }, Regex("<ListOption id=\"(\\w+)\"").findAll(options).map { it.groupValues[1] }.toList())

        val slot = xml.substringAfter("<!-- choice:slot begin -->").substringBefore("<!-- choice:slot end -->")
        assertFalse("the app's colour, not the picker's", "ListConfiguration id=\"colour\"" in slot)
        val sent = Regex("name=\"colour_(\\d+)\"><!\\[CDATA\\[\\[COMPLICATION.RANGED_VALUE_MAX] == (\\d+)]]>").findAll(slot)
            .map { it.groupValues[1].toInt() to it.groupValues[2].toInt() }.toSet()
        assertEquals((1 until FaceColours.all.size).map { it to FaceColours.BASE + it }.toSet(), sent)
    }

    @Test fun `every look has a picture in every colour`() {
        for (face in FaceChoice.entries) for (colour in FaceColours.all.indices)
            assertTrue(face.preview(colour), File("src/main/assets/${face.preview(colour)}").exists())
    }

    /** SharedPreferences over [saved]; only the calls the store makes. */
    private fun prefs(): SharedPreferences {
        lateinit var editor: SharedPreferences.Editor
        editor = proxy { name, args ->
            if (name.startsWith("put")) saved[args[0] as String] = args[1]
            if (name == "apply") null else editor
        }
        return proxy { name, args -> if (name == "edit") editor else saved[args[0]] ?: args[1] }
    }

    private inline fun <reified T> proxy(crossinline call: (String, Array<out Any?>) -> Any?): T =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(T::class.java)) { _, method, args -> call(method.name, args ?: emptyArray()) } as T
}
