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

/** The bottom of the Talk page shows real icons, never a plain circle. */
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

    @Test fun messageIconIsTheSmilingBubbleAndOnlyGetsADotWhenLit() {
        for (lit in listOf(false, true)) {
            val calls = record { messageIcon(center, 384f, lit, 0f) }
            assertTrue("bubble, lit=$lit", calls.any { it.first == "drawPath" && it.second[0] === msgBubble })
            assertEquals("smile, lit=$lit", 1, calls.count { it.first == "drawArc" })
            assertEquals("glow, dot and its edge, lit=$lit", if (lit) 3 else 0, calls.count { it.first == "drawCircle" })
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
