package com.bunnyos.game

import android.content.res.Resources
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.bunnyos.R
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.exp
import kotlin.random.Random

private val Snow = Brush.linearGradient(listOf(Color(0xFFFFFCF7), Color(0xFFFCF5F2)))
private val TrailBlue = Color(0xFF8CDEF6)
private val Scarf = Color(0xFFE5745A)

private class Puff(var x: Float, var y: Float, var vy: Float, var life: Float, val r: Float)

/** A little four-point sparkle from the cartoon crash. */
private class Spark(var x: Float, var y: Float, var vx: Float, var vy: Float, var life: Float, val r: Float)

internal class SkiScene(private val game: SkiGame) {
    var reduceMotion = false
    var best = 0
    var onStart: () -> Unit = {}
    var haptic: (Boolean) -> Unit = {}

    private lateinit var pine: ImageBitmap
    private lateinit var shadow: ImageBitmap
    private lateinit var rider: ImageBitmap
    private val carve = Path()
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }
    private val homeTrees = listOf(
        SkiTree(0.76f, 0.21f, 1.03f), SkiTree(0.26f, 0.38f, 0.93f),
        SkiTree(0.82f, 0.63f, 0.96f), SkiTree(0.30f, 0.81f, 1.04f),
        SkiTree(0.65f, 1.07f, 1f),
    )
    fun loadArt(resources: Resources) {
        pine = ImageBitmap.imageResource(resources, R.drawable.downhill_pine)
        shadow = ImageBitmap.imageResource(resources, R.drawable.downhill_shadow)
        rider = ImageBitmap.imageResource(resources, R.drawable.downhill_skier)
    }

    private var carveHeading = 0f
    private var glideCycle = 0f
    private val skiShadow = Brush.radialGradient(
        0f to Color(0x417E716A), .48f to Color(0x297E716A), 1f to Color.Transparent,
        center = Offset.Zero, radius = 1f,
    )
    private var spray = 0f
    private val puffs = ArrayList<Puff>()
    private val sparks = ArrayList<Spark>()
    private val rng = Random(11)

    // ------------------------------------------------------------------ input

    fun down(x: Float) { game.steerTo(x) }

    fun drag(x: Float) { game.steerTo(x) }

    fun tap() {
        when (game.phase) {
            SkiPhase.HOME -> onStart()
            SkiPhase.CRASHED -> if (game.crashT > SkiTuning.CRASH_SECONDS) onStart()
            else -> {}
        }
    }

    fun scroll(dir: Int) { game.nudge(dir) }

    /** A small burst of powder where he went down. */
    fun burst(atX: Float) {
        repeat(6) {
            val angle = -2.6f + rng.nextFloat() * 1.8f
            sparks.add(
                Spark(
                    atX + (rng.nextFloat() - 0.5f) * 0.05f, SkiTuning.PLAYER_Y - 0.06f + (rng.nextFloat() - 0.5f) * 0.04f,
                    kotlin.math.cos(angle) * (0.10f + rng.nextFloat() * 0.12f), kotlin.math.sin(angle) * (0.10f + rng.nextFloat() * 0.12f),
                    1.1f + rng.nextFloat() * 0.5f, 0.012f + rng.nextFloat() * 0.008f,
                )
            )
        }
        repeat(6) {
            puffs.add(
                Puff(
                    atX + (rng.nextFloat() - 0.5f) * 0.09f, SkiTuning.PLAYER_Y + 0.02f + rng.nextFloat() * 0.03f,
                    -0.1f + rng.nextFloat() * 0.45f, 0.7f + rng.nextFloat() * 0.4f,
                    0.006f + rng.nextFloat() * 0.006f,
                )
            )
        }
    }

    // ------------------------------------------------------------------ simulation

    fun update(dt: Float) {
        when (game.phase) {
            SkiPhase.PLAYING -> {
                val target = (game.lean / .51f).coerceIn(-1f, 1f)
                val response = if (abs(target) > abs(carveHeading)) 15f else 5f
                carveHeading += (target - carveHeading) * (1f - exp(-dt * response))
                glideCycle = (glideCycle + dt * (.92f + .48f * game.speed)) % 1f
            }
            SkiPhase.HOME -> { carveHeading = 0f; glideCycle = 0f }
            SkiPhase.CRASHED -> Unit
        }
        if (!reduceMotion && game.phase == SkiPhase.PLAYING && abs(game.lean) > 0.45f) {
            spray -= dt
            if (spray <= 0f) {
                spray = 0.06f
                val side = if (game.lean > 0f) -1f else 1f
                puffs.add(
                    Puff(
                        game.x + side * 0.03f, SkiTuning.PLAYER_Y + 0.045f,
                        game.speed * (0.3f + rng.nextFloat() * 0.2f), 0.4f + rng.nextFloat() * 0.2f,
                        0.004f + rng.nextFloat() * 0.003f,
                    )
                )
            }
        }
        val it = puffs.iterator()
        while (it.hasNext()) {
            val p = it.next()
            p.life -= dt
            p.y += p.vy * dt
            if (p.life <= 0f) it.remove()
        }
        val sparksIt = sparks.iterator()
        while (sparksIt.hasNext()) {
            val sp = sparksIt.next()
            sp.life -= dt
            sp.x += sp.vx * dt
            sp.y += sp.vy * dt
            sp.vy += 0.35f * dt
            if (sp.life <= 0f) sparksIt.remove()
        }
    }

    // ------------------------------------------------------------------ drawing

    fun draw(scope: DrawScope) = with(scope) {
        val s = size.minDimension
        val home = game.phase == SkiPhase.HOME
        drawRect(Snow)
        drawTrack(s, home)
        val stand = if (home) homeTrees else game.trees
        val scroll = if (home) 0f else SkiTuning.PLAYER_Y - game.distance
        for (tree in stand) drawPine(s, tree, tree.d + scroll, shade = true)
        // Distances are ordered downhill. Split at the skier's boots for natural occlusion.
        for (tree in stand) if (tree.d + scroll < SkiTuning.PLAYER_Y) drawPine(s, tree, tree.d + scroll, shade = false)
        for (p in puffs) drawCircle(Color.White.copy(alpha = min(1f, p.life * 1.6f)), p.r * s, Offset(p.x * s, p.y * s))
        drawSkier(s, home)
        for (tree in stand) if (tree.d + scroll >= SkiTuning.PLAYER_Y) drawPine(s, tree, tree.d + scroll, shade = false)
        sparks(s)
        val score = if (home) best else game.score
        drawScore(s, score)
        when {
            home -> action(s, "Ski")
            game.phase == SkiPhase.CRASHED && game.crashT > SkiTuning.CRASH_SECONDS -> action(s, "Ski again")
        }
    }

    private fun DrawScope.drawTrack(s: Float, home: Boolean) {
        carve.reset()
        if (home) {
            carve.moveTo(.54f * s, -.04f * s)
            carve.cubicTo(.49f * s, .07f * s, .39f * s, .18f * s, .42f * s, .30f * s)
            carve.cubicTo(.438f * s, .38f * s, .51f * s, .41f * s, .5f * s, SkiTuning.PLAYER_Y * s)
        } else {
            val pts = game.trail
            if (pts.size < 2) return
            carve.moveTo(pts.first().x * s, pts.first().y * s)
            for (i in 1 until pts.size) {
                val a = pts[i - 1]
                val b = pts[i]
                carve.quadraticTo(a.x * s, a.y * s, (a.x + b.x) * s * .5f, (a.y + b.y) * s * .5f)
            }
            carve.lineTo(pts.last().x * s, pts.last().y * s)
        }
        drawPath(carve, TrailBlue, style = Stroke(s * .011f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }

    /** Sprite origins are the contact points in the artwork, in source pixels. */
    private fun DrawScope.sprite(bitmap: ImageBitmap, x: Float, y: Float, scale: Float, originX: Int, originY: Int) {
        drawImage(bitmap,
            dstOffset = IntOffset((x - originX * scale).roundToInt(), (y - originY * scale).roundToInt()),
            dstSize = IntSize((bitmap.width * scale).roundToInt().coerceAtLeast(1), (bitmap.height * scale).roundToInt().coerceAtLeast(1)))
    }

    private fun DrawScope.drawPine(s: Float, tree: SkiTree, y: Float, shade: Boolean) {
        if (y < -.04f || y > 1.25f) return
        val k = s * tree.size * .00113f
        if (shade) sprite(shadow, tree.x * s, y * s, k, 45, 85)
        else sprite(pine, tree.x * s, y * s, k, 72, 184)
    }

    private fun DrawScope.drawSkier(s: Float, home: Boolean) {
        val foot = Offset((if (home) .5f else game.x) * s, SkiTuning.PLAYER_Y * s)
        val fall = if (game.phase == SkiPhase.CRASHED && !reduceMotion) (game.crashT / .36f).coerceIn(0f, 1f) else 0f
        val column = ((carveHeading + 1f) * 3f).roundToInt().coerceIn(0, 6)
        val phase = if (reduceMotion) 0 else (glideCycle * 8f).toInt().coerceIn(0, 7)
        val cell = rider.width / 7
        val scale = s * .00132f
        val edge = (cell * scale).roundToInt().coerceAtLeast(1)
        withTransform({
            translate(foot.x + s * .026f, foot.y - s * .009f)
            rotate(-17f, Offset.Zero)
            scale(s * .059f, s * .015f, Offset.Zero)
        }) { drawCircle(skiShadow, 1f, Offset.Zero) }
        withTransform({ rotate(fall * 67f, foot) }) {
            drawImage(rider,
                srcOffset = IntOffset(column * cell, phase * cell), srcSize = IntSize(cell, cell),
                dstOffset = IntOffset((foot.x - 64 * scale).roundToInt(), (foot.y - 109 * scale).roundToInt()),
                dstSize = IntSize(edge, edge))
        }
    }

    private fun DrawScope.sparks(s: Float) {
        for (sp in sparks) {
            val k = sp.life.coerceIn(0f, 1f)
            val r = sp.r * s * (0.6f + 0.6f * k)
            val c = Offset(sp.x * s, sp.y * s)
            val p = Path().apply {
                moveTo(c.x, c.y - r)
                quadraticTo(c.x + r * 0.18f, c.y - r * 0.18f, c.x + r, c.y)
                quadraticTo(c.x + r * 0.18f, c.y + r * 0.18f, c.x, c.y + r)
                quadraticTo(c.x - r * 0.18f, c.y + r * 0.18f, c.x - r, c.y)
                quadraticTo(c.x - r * 0.18f, c.y - r * 0.18f, c.x, c.y - r)
                close()
            }
            drawPath(p, Scarf.copy(alpha = k))
        }
    }

    /**
     * The captain: "on ski game - hard to see the score. put it top center". Big white digits on a dark plate at the
     * top middle of the round screen, readable on the snow and over a pine.
     */
    private fun DrawScope.drawScore(s: Float, score: Int) {
        val text = score.toString().padStart(4, '0')
        ink.textSize = s * ScorePlate.TEXT
        ink.textAlign = Paint.Align.CENTER
        val w = ink.measureText(text) + s * ScorePlate.PAD * 2f
        val h = s * ScorePlate.HEIGHT
        val top = s * ScorePlate.TOP
        drawRoundRect(
            Color(0xE61F3550),
            Offset(s * .5f - w / 2f, top),
            androidx.compose.ui.geometry.Size(w, h),
            androidx.compose.ui.geometry.CornerRadius(h / 2f),
        )
        ink.color = android.graphics.Color.WHITE
        val baseline = top + h / 2f - (ink.descent() + ink.ascent()) / 2f
        drawIntoCanvas { it.nativeCanvas.drawText(text, s * .5f, baseline, ink) }
    }

    private fun DrawScope.action(s: Float, label: String) {
        // every game's play-again button is the same big, child-sized one; the first "Ski" is the same height, narrower
        val w = s * (if (label == "Ski") AgainButton.WIDTH * .7f else AgainButton.WIDTH)
        val h = s * AgainButton.HEIGHT
        val x = (s - w) * .5f
        val y = AgainButton.CENTER_Y * s - h / 2f
        drawRoundRect(Color(0xFFF2E7DF), Offset(x, y + s * .005f), Size(w, h), CornerRadius(h / 2))
        drawRoundRect(Color(0xFFFFFCF7), Offset(x, y), Size(w, h), CornerRadius(h / 2))
        ink.textSize = s * AgainButton.TEXT
        ink.textAlign = Paint.Align.CENTER
        ink.color = 0xFF386B6A.toInt()
        val baseline = y + (h - ink.ascent() - ink.descent()) / 2
        drawIntoCanvas { it.nativeCanvas.drawText(label, s * .5f, baseline, ink) }
    }
}

/** The score plate at the top middle, in dial widths: its top, height, digit size and side padding. */
internal object ScorePlate {
    const val TOP = .055f
    const val HEIGHT = .115f
    const val TEXT = .085f
    const val PAD = .045f
}
