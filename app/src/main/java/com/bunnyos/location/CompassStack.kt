package com.bunnyos.location

import com.bunnyos.pages.Loop
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import com.bunnyos.compass.CompassScreen
import com.bunnyos.pages.PageContext

/** The compass app's vertical stack: the approved compass, where you are, then drawing your walk. */
object CompassWorld {
    const val COMPASS = 0
    const val COORDINATES = 1
    const val DRAWING = 2

    const val LEVELS = 3

    /** Unbounded step count; the stack loops, so past the drawing comes the compass again. */
    var goal by mutableIntStateOf(COMPASS)
        private set

    var level: Int
        get() = goal.mod(LEVELS)
        set(v) { goal = Loop.nearest(goal, v, LEVELS) }

    /** Crown or vertical swipe: down (+1) the stack, up (-1); it loops both ways. */
    fun scroll(dir: Int) { goal += dir }
}

/** Compass, coordinates and drawing stacked vertically; they slide as one, like the clock's stack. */
@Composable
fun CompassStack(ctx: PageContext) {
    val p by animateFloatAsState(CompassWorld.goal.toFloat(), spring(dampingRatio = 0.8f, stiffness = 300f), label = "compass-stack")
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val h = constraints.maxHeight.toFloat()
        // each layer only exists (and only reads sensors or location) while it is on screen
        @Composable
        fun layer(i: Int, content: @Composable () -> Unit) {
            val d = Loop.distance(i, p, CompassWorld.LEVELS)
            if (kotlin.math.abs(d) < 0.99f) Box(Modifier.fillMaxSize().graphicsLayer { translationY = Loop.distance(i, p, CompassWorld.LEVELS) * h }) { content() }
        }
        layer(CompassWorld.COMPASS) { CompassScreen(active = ctx.active && CompassWorld.level == CompassWorld.COMPASS) }
        layer(CompassWorld.COORDINATES) { LocationScreen(active = ctx.active && CompassWorld.level == CompassWorld.COORDINATES) }
        layer(CompassWorld.DRAWING) { DrawScreen(active = ctx.active && CompassWorld.level == CompassWorld.DRAWING) }
    }
}
