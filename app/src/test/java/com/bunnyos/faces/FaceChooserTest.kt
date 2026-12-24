package com.bunnyos.faces

import com.bunnyos.face.ClockScene
import com.bunnyos.face.ClockWorld
import com.bunnyos.pages.PageRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceChooserTest {
    @Test fun `a long press opens the chooser on the analog clock only, and the crown then turns the previews`() {
        assertFalse("no section of its own", PageRegistry.pages.any { it.id == "faces" })
        for (mode in 0 until ClockScene.FACES) {
            ClockWorld.scene.snapMode(mode)
            assertEquals(mode == ClockScene.ANALOG, ClockWorld.longPress())
            assertEquals(mode == ClockScene.ANALOG, FacesWorld.open)
            FacesWorld.close()
        }
        ClockWorld.scene.snapMode(ClockScene.ANALOG)
        assertTrue(ClockWorld.longPress())
        val preview = FacesWorld.goal
        ClockWorld.scroll(1)
        assertEquals(preview + 1, FacesWorld.goal)
        assertEquals(ClockScene.ANALOG, ClockWorld.scene.mode)
        FacesWorld.close()
        ClockWorld.scroll(1)
        assertEquals("no digital clock below the dial", ClockScene.ALARMS, ClockWorld.scene.mode)
    }

    @Test fun `until the chosen face has loaded the clock waits for it instead of showing the dial`() {
        for (face in FaceChoice.entries) {
            assertEquals(face.name, face != FaceChoice.DIAL, FacesWorld.awaits(face, loaded = false))
            assertFalse(face.name, FacesWorld.awaits(face, loaded = true))
        }
    }
}
