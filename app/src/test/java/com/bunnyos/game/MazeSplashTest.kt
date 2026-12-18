package com.bunnyos.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class MazeSplashTest {
    @Test
    fun theHedgeMazeLeadsFromTheFriendToTheStar() {
        val route = MazeGarden.route()
        assertEquals(MazeGarden.ENTRY to 0, route.first())
        assertEquals(MazeGarden.GOAL to MazeGarden.ROWS - 1, route.last())
        // a real maze: the way through wanders, and no step walks through a hedge
        assertTrue("the way is ${route.size} cells long", route.size > MazeGarden.ROWS + 2)
        route.zipWithNext { a, b -> assertTrue("$a to $b is open", MazeGarden.open(a.first, a.second, b.first, b.second)) }
    }

    @Test
    fun theFriendTheStarAndTheButterflyStayInsideTheRoundDial() {
        fun inside(x: Float, y: Float, room: Float) = hypot(x - .5f, y - .5f) + room <= .5f
        val feet = MazeGarden.y(MazeGarden.FRIEND_Z)
        assertTrue("feet at $feet", inside(MazeGarden.x(MazeGarden.entryX, MazeGarden.FRIEND_Z), feet, .07f))
        val starX = MazeGarden.x(MazeGarden.goalX, MazeGarden.STAR_Z)
        val starY = MazeGarden.y(MazeGarden.STAR_Z, MazeGarden.STAR_UP)
        assertTrue("star at $starX, $starY", inside(starX, starY, .12f))
        // the star stands clear of the name above it and of the far hedge below it
        assertTrue("star at $starY", starY - .06f > .28f && starY + .06f < MazeGarden.y(MazeGarden.ROWS.toFloat(), MazeGarden.HEIGHT) + .02f)
        var t = 0f
        while (t < 30f) {
            val (x, y) = MazeGarden.butterfly(t)
            assertTrue("butterfly at $x, $y", inside(x, y, .04f))
            // it never flies across the star
            assertTrue("butterfly at $x, $y", hypot(x - starX, y - starY) > .085f)
            t += .05f
        }
    }
}
