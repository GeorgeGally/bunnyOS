package com.bunnyos.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

// The captain: "for walk and draw, where do u see your saved drawings?" They were written and never read back.
class DrawAlbumTest {
    private fun folder(): File = Files.createTempDirectory("drawings").toFile()
    private fun walk(vararg xy: Float) = xy.toList().chunked(2).map { floatArrayOf(it[0], it[1]) }

    @Test fun aKeptDrawingComesBackWithItsDistanceAndLine() {
        val dir = folder()
        assertTrue(DrawWorld.save(dir, 123.4f, walk(0f, 0f, 10f, 5f, 20f, -3.5f), 1_000L))
        val kept = DrawWorld.saved(dir).single()
        assertEquals(123.4f, kept.metres, .01f)
        assertEquals(listOf(0f, 0f, 10f, 5f, 20f, -3.5f), kept.points.flatMap { it.toList() })
    }

    @Test fun theAlbumShowsTheNewestFirstAndKeepsTen() {
        val dir = folder()
        for (i in 1..12) DrawWorld.save(dir, i.toFloat(), walk(0f, 0f, i.toFloat(), 0f), 1_700_000_000_000L + i)
        val kept = DrawWorld.saved(dir)
        assertEquals((12 downTo 3).map { it.toFloat() }, kept.map { it.metres })
    }

    @Test fun aFileThatCannotBeReadIsSkippedAndLeftAlone() {
        val dir = folder()
        DrawWorld.save(dir, 50f, walk(0f, 0f, 1f, 1f), 1_700_000_000_001L)
        val broken = File(dir, "1700000000002.txt").apply { writeText("not a drawing") }
        assertEquals(listOf(50f), DrawWorld.saved(dir).map { it.metres })
        assertTrue(broken.exists())
    }

    @Test fun aDotIsNotADrawing() {
        assertNull(DrawWorld.read("3.0\n1.0 2.0\n"))
        assertTrue(!DrawWorld.save(folder(), 0f, walk(1f, 1f), 1L))
    }

    @Test fun theAlbumIsReadOutWithWhereYouAre() {
        val album = listOf(SavedDrawing(340f, walk(0f, 0f, 1f, 1f)), SavedDrawing(1500f, walk(0f, 0f, 1f, 1f)))
        assertEquals("Drawing 2 of 2, 1.5 kilometres. Swipe for the next", AlbumScene.describe(album, 1))
        assertEquals("No drawings kept yet", AlbumScene.describe(emptyList(), 0))
    }

    @Test fun theBackButtonAndBothSidesAnswerTaps() {
        val size = 400f; val r = 200f
        val scene = AlbumScene(com.bunnyos.face.ClockDial())
        assertEquals(AlbumScene.CLOSE, scene.hit(r, r + r * .69f, size, 3))
        assertEquals(AlbumScene.BACK, scene.hit(r * .5f, r, size, 3))
        assertEquals(AlbumScene.NEXT, scene.hit(r * 1.5f, r, size, 3))
        assertEquals(-1, scene.hit(r * 1.5f, r, size, 1))
    }
}
