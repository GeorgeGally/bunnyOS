package com.bunnyos.faces

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the system checks before it takes the face from the app; it refuses without a word the child would understand. */
class FacePushTest {
    private val manifest = File("src/main/AndroidManifest.xml").readText()

    @Test fun `the face carried by the app has the name the system takes from bunnyOS`() {
        val built = Regex("applicationId = \"(.+)\"").find(File("../pushface/build.gradle.kts").readText())?.groupValues?.get(1)
        assertEquals(FacePush.FACE, built)
        assertTrue(FacePush.FACE.startsWith("com.bunnyos.watchfacepush."))
    }

    @Test fun `the app asks for both permissions`() {
        for (name in listOf("com.google.wear.permission.PUSH_WATCH_FACES", FacePush.PERMISSION)) assertTrue(name, "<uses-permission android:name=\"$name\" />" in manifest)
    }

    @Test fun `the face may hear the choice made in the app without being asked`() {
        val service = manifest.substringAfter(".faces.FaceChoiceService").substringBefore("</service>")
        val safe = Regex("SAFE_WATCH_FACES\"\\s+android:value=\"(.+)\"").find(service)
        assertNotNull(safe)
        assertTrue(FacePush.FACE in safe!!.groupValues[1].split(","))
    }
}
