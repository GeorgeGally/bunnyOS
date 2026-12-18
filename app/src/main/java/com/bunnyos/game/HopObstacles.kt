package com.bunnyos.game

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/** The things in the way, on [HopScene]'s 400-unit square with the feet's line at [ground]. */
internal class HopObstacles(private val ground: Float) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val path = Path()
    private val box = RectF()
    private val water = LinearGradient(0f, -RY, 0f, RY, WATER_LIT, WATER_DEEP, Shader.TileMode.CLAMP)
    private val mud = LinearGradient(0f, -RY, 0f, RY, MUD_LIT, MUD_DEEP, Shader.TileMode.CLAMP)

    /**
     * [obstacle] with its middle at [x]. [ahead] is how far the Friend still has to run to it, and
     * [bumped] the seconds since the Friend ran into this very one, or negative.
     */
    fun draw(c: Canvas, obstacle: Obstacle, x: Float, ahead: Float, t: Float, bumped: Float, rim: Int) {
        val half = obstacle.half * 400f
        if (x < -half - 90f || x > 490f + half) return
        when (obstacle.kind) {
            HopKind.PUDDLE -> {
                pool(c, x, half, RY, water, rim)
                if (obstacle.duck && bumped < 0f) duck(c, x + half * .45f, ground + 1f + sin(t * 3f + obstacle.d * 9f) * 1.2f)
            }
            HopKind.POND -> pond(c, x, half, t, rim, bumped < 0f)
            HopKind.MUD -> mudPatch(c, x, half, t)
            HopKind.HEDGEHOG -> hedgehog(c, x, t, bumped)
            HopKind.BALL -> ball(c, x, bumped)
            HopKind.FROG -> frog(c, x, ahead, t, bumped)
            HopKind.BRANCH -> tree(c, x, t, bumped)
            HopKind.STONES, HopKind.STAR -> Unit
        }
    }

    /** The near half of the water or mud again, over feet that stand in it. */
    fun lip(c: Canvas, obstacle: Obstacle, x: Float) {
        if (obstacle.kind.solid || obstacle.kind == HopKind.BRANCH) return
        val half = obstacle.half * 400f
        val y = ground + 3f
        c.save()
        c.clipRect(x - half, y + 1.5f, x + half, y + 30f)
        pool(c, x, half, RY, if (obstacle.kind == HopKind.MUD) mud else water, null)
        c.restore()
    }

    private fun pool(c: Canvas, x: Float, half: Float, ry: Float, liquid: Shader, rim: Int?) {
        val rx = half + 2f
        val y = ground + 3f
        if (rim != null) {
            fill.color = rim
            c.drawOval(x - rx - 3.5f, y - ry - 2f, x + rx + 3.5f, y + ry + 3.5f, fill)
        }
        c.save()
        c.translate(x, y)
        fill.color = INK
        fill.shader = liquid
        c.drawOval(-rx, -ry, rx, ry, fill)
        fill.shader = null
        c.restore()
        if (rim == null) return
        stroke.color = 0xCCFFFFFF.toInt()
        stroke.strokeWidth = 2.2f
        box.set(x - rx * .78f, y - ry * .62f, x + rx * .78f, y + ry * .62f)
        if (liquid === water) c.drawArc(box, 196f, 52f, false, stroke)
        fill.color = 0xCCFFFFFF.toInt()
        c.drawCircle(x + rx * .52f, y + ry * .2f, 1.6f, fill)
    }

    private fun duck(c: Canvas, x: Float, y: Float) {
        fill.color = 0xFFFFD84A.toInt()
        c.drawOval(x - 7f, y - 4.5f, x + 6f, y + 4f, fill)
        c.drawCircle(x + 5f, y - 6.5f, 4.2f, fill)
        fill.color = 0xFFFF9A3D.toInt()
        path.reset()
        path.moveTo(x + 8.4f, y - 7.6f); path.lineTo(x + 12.6f, y - 6f); path.lineTo(x + 8.4f, y - 4.6f); path.close()
        c.drawPath(path, fill)
        fill.color = INK
        c.drawCircle(x + 6f, y - 7.4f, .95f, fill)
    }

    /** Wide water with a lily at either side and a row of dots tracing the long leap over it. */
    private fun pond(c: Canvas, x: Float, half: Float, t: Float, rim: Int, dots: Boolean) {
        pool(c, x, half, RY + 3f, water, rim)
        for (side in -1..1 step 2) {
            val px = x + side * half * .5f
            val py = ground + 4f + side * 2f + sin(t * 1.8f + side) * .8f
            fill.color = LILY
            box.set(px - 15f, py - 4.5f, px + 15f, py + 4.5f)
            c.drawArc(box, 25f, 325f, true, fill)
            lotus(c, px - 3f, py - 2f)
        }
        if (!dots) return
        for (i in 1 until DOTS) {
            val u = i / DOTS.toFloat()
            // the heart has the middle of the row
            if (i == DOTS / 2) continue
            val wave = .5f + .5f * sin(t * 5f - i * .9f)
            fill.color = 0xFFFFFFFF.toInt()
            fill.alpha = (150 + 100 * wave).toInt()
            c.drawCircle(x + half * (2f * u - 1f) * 1.05f, ground - 26f - 100f * sin(u * PI.toFloat()), 2.6f + 1.2f * wave, fill)
        }
        fill.alpha = 255
    }

    private fun lotus(c: Canvas, x: Float, y: Float) {
        for (i in -2..2) {
            c.save()
            c.rotate(i * 32f, x, y)
            fill.color = if (i % 2 == 0) 0xFFFFC4DA.toInt() else 0xFFFFE0EC.toInt()
            c.drawOval(x - 2.6f, y - 10f, x + 2.6f, y, fill)
            c.restore()
        }
    }

    /** The water under a row of stepping stones, [left] to [right], with stones everywhere but in the [gaps]. */
    fun stones(c: Canvas, left: Float, right: Float, gaps: List<ClosedFloatingPointRange<Float>>, t: Float, rim: Int) {
        val y = ground + 3f
        val ry = RY + 4f
        fill.color = rim
        c.drawRoundRect(left - 8f, y - ry - 2f, right + 8f, y + ry + 3.5f, ry + 3f, ry + 3f, fill)
        c.save()
        c.translate(0f, y)
        fill.shader = water
        c.drawRoundRect(left - 4f, -ry, right + 4f, ry, ry, ry, fill)
        fill.shader = null
        c.restore()
        for (i in gaps.indices) {
            val gap = gaps[i]
            val mid = (gap.start + gap.endInclusive) / 2f
            stroke.color = 0xBBFFFFFF.toInt()
            stroke.strokeWidth = 2.2f
            for (row in 0..1) {
                val drift = sin(t * 1.6f + row * 2f + i) * 5f
                c.drawLine(mid - 11f + drift, y - 5f + row * 10f, mid + 7f + drift, y - 5f + row * 10f, stroke)
            }
            val next = gaps.getOrNull(i + 1) ?: break
            val from = gap.endInclusive
            val to = next.start
            val count = ((to - from) / 36f).toInt().coerceAtLeast(1)
            val wide = (to - from) / count
            for (k in 0 until count) {
                val sx = from + wide * (k + .5f)
                val r = wide / 2f - 1.5f
                val bob = sin(t * 2f + k * 1.7f + i) * .6f
                fill.color = STONE_DARK
                c.drawOval(sx - r, y - 6f + bob, sx + r, y + 9f + bob, fill)
                fill.color = STONE
                c.drawOval(sx - r, y - 9f + bob, sx + r, y + 5f + bob, fill)
                fill.color = 0x88FFFFFF.toInt()
                c.drawOval(sx - r * .6f, y - 6.5f + bob, sx - r * .05f, y - 3.5f + bob, fill)
                if (k % 2 == 1) {
                    fill.color = 0xFFA9D79B.toInt()
                    c.drawOval(sx + r * .2f, y - 4f + bob, sx + r * .75f, y + .5f + bob, fill)
                }
            }
        }
    }

    /** A splat of chocolate mud: soft lumps heaped along it, drops flung round it and slow bubbles. */
    private fun mudPatch(c: Canvas, x: Float, half: Float, t: Float) {
        val y = ground + 3f
        for (layer in 0..1) {
            fill.color = if (layer == 0) 0xFF8A6450.toInt() else MUD_DEEP
            val edge = if (layer == 0) 3f else 0f
            c.drawOval(x - half - edge, y - 8f - edge, x + half + edge, y + 9f + edge, fill)
            c.drawOval(x - half * .75f - edge, y - 2f, x - half * .1f + edge, y + 13f + edge, fill)
            c.drawOval(x + half * .12f - edge, y - 2f, x + half * .62f + edge, y + 15f + edge, fill)
        }
        c.drawOval(x - half - 11f, y + 7f, x - half - 3f, y + 11f, fill)
        c.drawOval(x + half + 1f, y + 9f, x + half + 11f, y + 13.5f, fill)
        for (i in 0 until 4) {
            val mx = x + half * (-.66f + i * .44f)
            val r = half * (if (i % 2 == 0) .27f else .33f)
            val tall = (if (i % 2 == 0) 11f else 16f) * (1f + .08f * sin(t * 2.2f + i * 1.9f))
            box.set(mx - r, y - 2f - tall, mx + r, y - 2f + tall)
            fill.color = MUD_LIT
            c.drawArc(box, 180f, 180f, true, fill)
            c.drawOval(mx - r, y - 5f, mx + r, y + 2f, fill)
            fill.color = 0x55FFFFFF
            c.drawOval(mx - r * .5f, y - tall * .8f - 2f, mx, y - tall * .5f - 2f, fill)
        }
        for (i in 0 until 3) {
            val u = (t * .55f + i * .37f) % 1f
            val bx = x + half * (-.5f + i * .5f)
            val by = y + 5f + (i % 2) * 3f
            if (u < .8f) {
                val r = 1.5f + 4.5f * u
                fill.color = 0xFFCBA489.toInt()
                c.drawCircle(bx, by - r * .5f, r, fill)
                fill.color = 0xAAFFFFFF.toInt()
                c.drawCircle(bx - r * .35f, by - r * .9f, r * .24f, fill)
            } else {
                stroke.color = 0xFFCBA489.toInt()
                stroke.alpha = ((1f - u) / .2f * 220).toInt()
                stroke.strokeWidth = 1.6f
                c.drawOval(bx - 8f, by - 3f, bx + 8f, by + 2f, stroke)
                stroke.alpha = 255
            }
        }
    }

    /** A fluffy hedgehog snuffling towards the Friend; a bump makes it giggle too. */
    private fun hedgehog(c: Canvas, x: Float, t: Float, bumped: Float) {
        val breath = if (bumped < 0f) sin(t * 4f) else exp(-bumped * 5f) * cos(bumped * 24f) * 3f
        shade(c, x, 27f)
        c.save()
        c.translate(x, ground + 4f)
        c.scale(1f - .02f * breath, 1f + .03f * breath)
        fill.color = 0xFFF0C9A4.toInt()
        for (foot in intArrayOf(-12, -2, 10)) c.drawOval(foot - 4.5f, -4f, foot + 4.5f, 2f, fill)
        // two layers of soft round quills, then the back
        for (layer in 0..1) {
            fill.color = if (layer == 0) 0xFF9B7765.toInt() else 0xFFB8917B.toInt()
            val reach = 25f - layer * 5f
            for (i in 0..9) {
                val a = (188f + i * 19.5f) * PI.toFloat() / 180f
                c.drawCircle(4f + cos(a) * reach, -14f + sin(a) * reach * .84f, 5.6f, fill)
            }
        }
        fill.color = 0xFFB8917B.toInt()
        c.drawOval(-18f, -34f, 27f, -1f, fill)
        stroke.color = 0xFFD8B7A0.toInt()
        stroke.strokeWidth = 2.2f
        for (i in 0 until 6) {
            val qx = 1f + (i % 3) * 8f
            val qy = -26f + (i / 3) * 9f
            c.drawLine(qx, qy, qx + 3.5f, qy - 3f, stroke)
        }
        // the face
        fill.color = 0xFFFFE6CC.toInt()
        c.drawOval(-25f, -25f, 1f, -2f, fill)
        c.drawOval(-31f, -14f, -12f, -4f, fill)
        c.drawCircle(-3f, -23f, 4.6f, fill)
        fill.color = 0xFFFFB9B4.toInt()
        c.drawCircle(-3f, -23f, 2.4f, fill)
        c.drawCircle(-10f, -7.5f, 3f, fill)
        fill.color = INK
        c.drawCircle(-31f, -10.5f + .5f * sin(t * 9f), 2.9f, fill)
        eye(c, -16f, -14.5f, 2.4f, bumped >= 0f || blinks(t, .3f))
        c.restore()
    }

    /** A beach ball rolling in; a bump sends it bouncing away. */
    private fun ball(c: Canvas, x: Float, bumped: Float) {
        val away = if (bumped < 0f) 0f else 150f * bumped
        val up = if (bumped < 0f) 0f else 62f * abs(sin(bumped * 5.2f)) * exp(-bumped * .9f)
        val r = 18f
        val bx = x + away
        shade(c, bx, 17f * (1f - up / 140f))
        val by = ground + 4f - r - up
        c.save()
        c.translate(bx, by)
        c.rotate(bx / r * 180f / PI.toFloat())
        box.set(-r, -r, r, r)
        for (i in 0 until 6) {
            fill.color = BALL[i]
            c.drawArc(box, i * 60f, 60.5f, true, fill)
        }
        fill.color = 0xFFFFFFFF.toInt()
        c.drawCircle(0f, 0f, 4.6f, fill)
        c.restore()
        fill.color = 0x77FFFFFF
        c.drawOval(bx - 10f, by - 13f, bx - 2f, by - 7f, fill)
    }

    /** A frog hopping along to meet the Friend, always sitting by the time they do. */
    private fun frog(c: Canvas, x: Float, ahead: Float, t: Float, bumped: Float) {
        val arc = abs(sin(PI.toFloat() * ahead / .26f))
        val lift = if (bumped < 0f) arc * 20f else arc * 20f * exp(-bumped * 9f) + 34f * abs(sin(bumped * 6f)) * exp(-bumped * 1.5f)
        val air = (lift / 20f).coerceAtMost(1f)
        shade(c, x, 24f * (1f - .25f * air))
        c.save()
        c.translate(x, ground + 4f - lift)
        c.scale(1f - .08f * air, 1f + .1f * air)
        // folded back legs, stretching out in the air
        fill.color = 0xFF6FC07A.toInt()
        for (side in -1..1 step 2) {
            c.drawOval(side * 16f - 9f, -14f + 3f * air, side * 16f + 9f, 1f + 5f * air, fill)
            c.drawOval(side * 19f - 8f, -3.5f + 7f * air, side * 19f + 8f, 2f + 7f * air, fill)
        }
        fill.color = 0xFF8FDB8E.toInt()
        c.drawOval(-19f, -29f, 19f, 1f, fill)
        c.drawCircle(-10f, -28f, 7.6f, fill)
        c.drawCircle(10f, -28f, 7.6f, fill)
        fill.color = 0xFFE4F9D4.toInt()
        val puff = 1f + .07f * sin(t * 5f)
        c.drawOval(-12f * puff, -13f, 12f * puff, .5f, fill)
        val shut = bumped >= 0f || blinks(t, 1.7f)
        for (side in -1..1 step 2) {
            if (!shut) {
                fill.color = 0xFFFFFFFF.toInt()
                c.drawCircle(side * 10f, -28.5f, 5f, fill)
            }
            eye(c, side * 10f - 1f, -28.5f, 2.8f, shut)
            fill.color = 0x99FF9AA8.toInt()
            c.drawCircle(side * 13.5f, -17f, 3f, fill)
        }
        stroke.color = INK
        stroke.strokeWidth = 1.9f
        box.set(-7f, -24f, 7f, -14.5f)
        c.drawArc(box, 25f, 130f, false, stroke)
        c.restore()
    }

    /** A blossom tree whose bough reaches over the path, with a small bird dozing on it. It pales behind the result. */
    private fun tree(c: Canvas, x: Float, t: Float, bumped: Float) {
        val shake = if (bumped < 0f) 0f else exp(-bumped * 4f) * sin(bumped * 30f) * 5f
        val alpha = if (bumped < 0f) 255 else (255 - 255 * (bumped / .5f).coerceAtMost(1f)).toInt()
        if (alpha < 255) c.saveLayerAlpha(0f, 0f, 400f, 400f, alpha) else c.save()
        stroke.color = 0xFFB58A72.toInt()
        stroke.strokeWidth = 17f
        path.reset()
        path.moveTo(x + 84f, ground - 14f)
        path.quadTo(x + 74f, ground - 90f, x + 80f, ground - 176f)
        c.drawPath(path, stroke)
        stroke.strokeWidth = 10f
        path.reset()
        path.moveTo(x + 78f, ground - 128f)
        path.quadTo(x + 40f, ground - 160f, x - 30f, ground - 156f)
        c.drawPath(path, stroke)
        c.translate(shake, 0f)
        for (layer in 0..1) {
            fill.color = if (layer == 0) 0xFFF59DBD.toInt() else 0xFFFFC0D6.toInt()
            for (i in PUFFS.indices step 3) {
                val sway = sin(t * 1.5f + i) * 1.4f
                val r = PUFFS[i + 2] - layer * 5f
                c.drawCircle(x + PUFFS[i] + sway - layer * 2f, ground + PUFFS[i + 1] - layer * 5f, r, fill)
            }
        }
        fill.color = 0xFFFFF1F6.toInt()
        for (i in PUFFS.indices step 3) {
            c.drawCircle(x + PUFFS[i] - 5f + sin(t * 1.5f + i) * 1.4f, ground + PUFFS[i + 1] - 8f, 2.4f, fill)
            c.drawCircle(x + PUFFS[i] + 6f + sin(t * 1.5f + i) * 1.4f, ground + PUFFS[i + 1] + 2f, 1.9f, fill)
        }
        bird(c, x - 2f, ground - 178f + sin(t * 2f) * 1f)
        c.restore()
        if (bumped < 0f) return
        for (i in 0 until 9) {
            val age = bumped - i * .05f
            if (age < 0f || age > 1.9f) continue
            fill.color = if (i % 2 == 0) 0xFFF59DBD.toInt() else 0xFFFFC0D6.toInt()
            fill.alpha = (255 * (1f - age / 1.9f)).toInt()
            val px = x - 52f + i * 13f + sin(age * 4f + i) * 9f
            val py = ground - 130f + age * 74f
            c.save()
            c.rotate(age * 120f + i * 40f, px, py)
            c.drawOval(px - 5f, py - 3f, px + 5f, py + 3f, fill)
            c.restore()
        }
        fill.alpha = 255
    }

    private fun bird(c: Canvas, x: Float, y: Float) {
        fill.color = 0xFF8CC4F0.toInt()
        c.drawOval(x - 11f, y - 10f, x + 11f, y + 9f, fill)
        c.drawOval(x + 7f, y - 2f, x + 18f, y + 3f, fill)
        fill.color = 0xFFFFF4DD.toInt()
        c.drawOval(x - 9f, y - 1f, x + 3f, y + 8f, fill)
        fill.color = 0xFFFFB04D.toInt()
        path.reset()
        path.moveTo(x - 10f, y - 4.5f); path.lineTo(x - 15f, y - 2.5f); path.lineTo(x - 10f, y - .5f); path.close()
        c.drawPath(path, fill)
        eye(c, x - 5f, y - 3.5f, 2f, true)
    }

    /** An open eye with a glint, or a happy closed one. */
    private fun eye(c: Canvas, x: Float, y: Float, r: Float, shut: Boolean) {
        if (shut) {
            stroke.color = INK
            stroke.strokeWidth = 1.7f
            box.set(x - r * 1.2f, y - r * .6f, x + r * 1.2f, y + r * 1.4f)
            c.drawArc(box, 200f, 140f, false, stroke)
            return
        }
        fill.color = INK
        c.drawCircle(x, y, r, fill)
        fill.color = 0xFFFFFFFF.toInt()
        c.drawCircle(x - r * .3f, y - r * .35f, r * .34f, fill)
    }

    private fun blinks(t: Float, turn: Float) = (t + turn) % 2.6f < .13f

    private fun shade(c: Canvas, x: Float, half: Float) {
        fill.color = 0x40264E48
        c.drawOval(x - half, ground - 1f, x + half, ground + 8f, fill)
    }

    companion object {
        const val RY = 11f
        private const val DOTS = 8
        const val WATER_LIT = 0xFFB4E4FA.toInt()
        private const val WATER_DEEP = 0xFF72C2EC.toInt()
        const val MUD_LIT = 0xFFB98D72.toInt()
        private const val MUD_DEEP = 0xFF9A7058.toInt()
        private const val LILY = 0xFF7FCB8C.toInt()
        private const val STONE = 0xFFDAD6E4.toInt()
        private const val STONE_DARK = 0xFFABA6BF.toInt()
        private const val INK = 0xFF46557A.toInt()
        private val BALL = intArrayOf(0xFFFF8FA8.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFD76A.toInt(), 0xFFFFFFFF.toInt(), 0xFF86CDF5.toInt(), 0xFFFFFFFF.toInt())
        /** Each puff of blossom: across from the middle, down from the feet's line, and how big. */
        private val PUFFS = floatArrayOf(
            -44f, -154f, 18f, -20f, -152f, 21f, 8f, -154f, 22f, 34f, -156f, 22f,
            58f, -172f, 26f, 88f, -190f, 30f, 112f, -170f, 25f, 76f, -158f, 20f,
        )
    }
}
