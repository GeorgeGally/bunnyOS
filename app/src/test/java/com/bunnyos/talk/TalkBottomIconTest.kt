package com.bunnyos.talk

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The bottom of the Talk page: a light where the message icon was, and the discard button's glyph. */
class TalkBottomIconTest {
    /** Runs [art] against a canvas that only writes down the calls it gets. */
    private fun record(art: DrawScope.() -> Unit): List<Pair<String, List<Any?>>> {
        val calls = mutableListOf<Pair<String, List<Any?>>>()
        val canvas = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Canvas::class.java)) { _, m, args ->
            calls += m.name.substringBefore('-') to args.orEmpty().toList()
            null
        } as Canvas
        CanvasDrawScope().draw(Density(2f), LayoutDirection.Ltr, canvas, Size(384f, 384f), art)
        return calls
    }

    @Test fun theBottomIsALightNotAnIcon() {
        for (state in TalkLed.State.entries) {
            val calls = record { messageLed(center, 384f, state, 0f, -1f, 0f) }
            assertEquals("no icon, $state", 0, calls.count { it.first == "drawPath" })
            // a socket, a bead and its shine; a lit bead has a glow and an edge too
            assertEquals("light, $state", if (state == TalkLed.State.OFF) 3 else 5, calls.count { it.first == "drawCircle" })
        }
    }

    @Test fun failedGlyphIsDrawnOnTheButtonNotOffScreen() {
        val circles = record { failedGlyph() }.filter { it.first == "drawCircle" }
        assertEquals(2, circles.size)
        for (c in circles) {
            val at = Offset(c.second[0] as Long)
            assertTrue("centre $at", at.getDistance() + (c.second[1] as Float) <= 1f)
        }
    }
}
