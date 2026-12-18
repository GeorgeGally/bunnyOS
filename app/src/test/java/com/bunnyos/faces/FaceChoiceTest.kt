package com.bunnyos.faces

import android.content.SharedPreferences
import java.io.File
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceChoiceTest {
    private val saved = mutableMapOf<String, Any?>()

    @Test fun `nothing chosen means Auto, which the face reads as zero`() {
        assertEquals(FaceChoice.AUTO, FaceChoiceStore(prefs()).choice)
        assertEquals(0, FaceChoice.AUTO.value)
    }

    @Test fun `every choice is still there in a new store`() {
        for (face in FaceChoice.entries) {
            FaceChoiceStore(prefs()).choice = face
            assertEquals(face, FaceChoiceStore(prefs()).choice)
        }
    }

    @Test fun `a saved face that no longer exists falls back to Auto`() {
        saved["choice"] = "CUCKOO"
        assertEquals(FaceChoice.AUTO, FaceChoiceStore(prefs()).choice)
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
        val faces = (FaceChoice.entries - FaceChoice.AUTO).sortedBy { it.value }
        assertEquals(modes, faces.map { it.mode })
        assertEquals((1..modes.size).toList(), faces.map { it.value })

        val slot = xml.substringAfter("<!-- choice:slot begin -->").substringBefore("<!-- choice:slot end -->")
        val read = Regex("name=\"app_(\\w+)\"><!\\[CDATA\\[\\[COMPLICATION.RANGED_VALUE_VALUE] == (\\d+)]]>").findAll(slot)
            .map { it.groupValues[1] to it.groupValues[2].toInt() }.toList()
        val sent = faces.map { it.mode to it.value }
        assertEquals("awake then always-on", sent + sent, read)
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
