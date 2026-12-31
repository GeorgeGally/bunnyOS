package com.bunnyos.game

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.provider.Settings
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import com.bunnyos.face.rememberFrames
import com.bunnyos.pages.PageContext
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.sin

internal const val RACE_TITLE = "Race"

/**
 * Race's splash: the hero out in front of two rivals on the race's own track. A tap
 * drops the rivals back and the hero takes its place for the start, so the race carries straight on.
 */
@Composable
internal fun RaceSplash(ctx: PageContext, onTap: () -> Unit) {
    val context = LocalContext.current
    val calm = remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    // animates only while this page is on screen
    val frame = rememberFrames(ctx.active && !calm) { }
    val start by rememberUpdatedState(onTap)
    var leaving by remember { mutableStateOf(false) }
    var leftAt by remember { mutableStateOf(0f) }
    val clock = remember { floatArrayOf(0f) }
    fun leave() {
        if (calm) start()
        else if (!leaving) {
            leftAt = clock[0]
            leaving = true
        }
    }
    LaunchedEffect(leaving, ctx.active) {
        if (!leaving) return@LaunchedEffect
        // the splash holds its last frame until the race takes over the screen, so nothing jumps back
        if (ctx.active) {
            delay((RaceCover.LEAVE_TIME * 1000).toLong())
            start()
        } else leaving = false
    }
    ComposeCanvas(
        Modifier
            .fillMaxSize()
            .semantics {
                contentDescription = RACE_TITLE
                onClick(label = "Play $RACE_TITLE") { start(); true }
            }
            .pointerInput(calm) {
                detectTapGestures { leave() }
            }
    ) {
        val t = if (calm) 0f else (frame / 1e9 % 3600.0).toFloat()
        clock[0] = t
        val gone = if (leaving) ((t - leftAt) / RaceCover.LEAVE_TIME).coerceIn(0f, 1f) else 0f
        drawIntoCanvas { RaceCover.draw(it.nativeCanvas, RaceWorld.scene, size.width, size.height, t, leftAt, gone) }
    }
}

/**
 * The race seen from above, drawn by the game's own scene: the same track, cars, tyre trails and
 * type. The hero leads two rivals; measurements are the game's, on a [TRACK_WIDTH]-wide dial.
 */
private object RaceCover {
    /** Quick, so a tap is the race at once: the splash's own track and hero carry straight on into it. */
    const val LEAVE_TIME = .2f

    /** How far the track rolls in a second. */
    private const val CRUISE = 560f
    /** The track's bends repeat after this distance. */
    private const val BEND_LENGTH = 2f * PI.toFloat() / .0035f
    private const val CAR = 200f
    private const val CAR_RATIO = RaceTrack.CAR_LENGTH / RaceTrack.CAR_WIDTH
    private const val HERO_Y = 515f
    private const val RIVAL_Y = 850f
    private const val RIVAL_OUT = 232f

    private val trail = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    /** The track's distance at [t]; as the hero leaves at [leftAt] it rushes on to a point where the bends match the race's start. */
    private fun rolled(t: Float, leftAt: Float, gone: Float): Float {
        if (gone == 0f) return t * CRUISE
        val from = leftAt * CRUISE
        val to = ceil((from + CRUISE * LEAVE_TIME) / BEND_LENGTH) * BEND_LENGTH
        return from + (to - from) * gone
    }

    /** The hero's weave across the track. */
    private fun weave(t: Float) = 26f * sin(t * 1.5f) + 9f * sin(t * 3.1f)

    /** [gone] runs from 0 to 1 as the rivals drop back and the hero takes its place for the start. */
    fun draw(c: Canvas, scene: RaceScene, width: Float, height: Float, t: Float, leftAt: Float, gone: Float) {
        val side = minOf(width, height)
        val distance = rolled(t, leftAt, gone)
        val settle = gone * gone * (3f - 2f * gone)
        c.save()
        c.translate((width - side) / 2f, (height - side) / 2f)
        c.scale(side / TRACK_WIDTH, side / TRACK_WIDTH)
        scene.drawTrack(c, distance)

        val w = mix(CAR, RaceTrack.CAR_WIDTH * TRACK_WIDTH, settle)
        // a burst forward before it settles where the race begins
        val y = mix(HERO_Y, RaceTrack.PLAYER_Y * TRACK_WIDTH, settle) - sin(gone * PI.toFloat()) * 70f
        heroTrail(c, scene, t, y, w, distance, settle)
        scene.drawGrain(c)

        val back = gone * gone * 520f
        rival(c, scene, 2, 500f - RIVAL_OUT + 9f * sin(t * 1.1f), RIVAL_Y + 30f * sin(t * .9f) + back, distance)
        rival(c, scene, 1, 500f + RIVAL_OUT + 9f * sin(t * 1.3f + 2f), RIVAL_Y + 30f * sin(t * .8f + 2.4f) + back, distance)

        val h = w * CAR_RATIO
        val x = 500f + weave(t) * (1f - settle)
        // the nose follows the weave and the bend, as a car's does in the race
        val turn = (weave(t + .05f) - weave(t - .05f)) / .1f / CRUISE
        val heading = (Math.toDegrees(turn.toDouble()).toFloat() * 1.6f + bendHeading(scene, y, h, distance)) * (1f - settle)
        scene.drawCar(c, scene.hero, x + scene.bend(y, distance), y, w, h, heading)

        scene.label(c, RACE_TITLE.uppercase(), 268f - gone * gone * 420f, 190f, scene.headline)
        c.restore()
    }

    private fun mix(from: Float, to: Float, u: Float) = from + (to - from) * u

    private fun bendHeading(scene: RaceScene, y: Float, h: Float, distance: Float) =
        Math.toDegrees(atan2(scene.bend(y - h / 2f, distance) - scene.bend(y + h / 2f, distance), h).toDouble()).toFloat()

    private fun rival(c: Canvas, scene: RaceScene, theme: Int, x: Float, y: Float, distance: Float) {
        val h = CAR * CAR_RATIO
        scene.drawCar(c, scene.rivals[theme], x + scene.bend(y, distance), y, CAR, h, bendHeading(scene, y, h, distance))
    }

    /** Two painted lines from the back wheels, in the race's proportions, along the way the hero came. */
    private fun heroTrail(c: Canvas, scene: RaceScene, t: Float, y: Float, w: Float, distance: Float, settle: Float) {
        trail.color = TRAIL
        // the race starts with no trail yet
        trail.alpha = (255 * (1f - settle)).toInt()
        val top = y + w * CAR_RATIO * .327f
        fun centre(at: Float) = 500f + weave(t - (at - y) / CRUISE) * (1f - settle) + scene.bend(at, distance)
        for (side in -1..1 step 2) {
            val left = w * (side * .25f - .20f)
            val right = left + w * .40f
            path.rewind()
            path.moveTo(centre(top) + left, top)
            var at = top
            while (at < TRACK_WIDTH) {
                at += 24f
                path.lineTo(centre(at) + left, at)
            }
            while (at > top) {
                path.lineTo(centre(at) + right, at)
                at -= 24f
            }
            path.lineTo(centre(top) + right, top)
            path.close()
            c.drawPath(path, trail)
        }
    }
}
