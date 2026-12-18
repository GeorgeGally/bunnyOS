package com.bunnyos.friends

import com.bunnyos.friends.ToyMesh.Point
import com.bunnyos.friends.ToyParts.Bend
import com.bunnyos.occasions.Occasion
import kotlin.math.*

private const val SNOW = 0xfffaf4
private const val SANTA_RED = 0xe2263f
private const val HOLLY = 0x1f9d6b
private const val MIDNIGHT = 0x2b2a63

/** True for coats a red thing would vanish against, so the hat and the present change colour instead. */
internal fun reddish(fur: Int): Boolean {
    val r = fur shr 16 and 255
    val g = fur shr 8 and 255
    val b = fur and 255
    return r > 200 && g < 150 && b < 150
}

/**
 * The hat an occasion puts on the Friend, inside the same vertical allowance as every other hat.
 * [longEars]: the Friend is a bunny, who needs no bunny ears. Returns false when the occasion has no hat of its own.
 */
internal fun ToyParts.seasonalHat(occasion: Occasion, fur: Int, longEars: Boolean): Boolean {
    when (occasion) {
        Occasion.FESTIVE, Occasion.CHRISTMAS -> santaHat(if (reddish(fur)) HOLLY else SANTA_RED)
        Occasion.BIRTHDAY -> hat(Hat.PARTY)
        Occasion.HALLOWEEN -> hat(Hat.WITCH)
        Occasion.NEW_YEAR -> starryCone()
        Occasion.EASTER -> if (longEars) blossoms() else bunnyEars(fur)
        Occasion.VALENTINES -> return false
    }
    return true
}

/** A floppy hat with a fur band and a bobble, the tip drooping over to one side. */
private fun ToyParts.santaHat(felt: Int) {
    // the path of the hat's middle: up from the brow, over, and down to the bobble
    fun at(u: Float, from: Float, over: Float, to: Float) = (1f - u) * (1f - u) * from + 2f * u * (1f - u) * over + u * u * to
    fun slope(u: Float, from: Float, over: Float, to: Float) = 2f * (1f - u) * (over - from) + 2f * u * (to - over)
    val x = floatArrayOf(0f, .03f, .56f)
    val y = floatArrayOf(-.74f, -1.27f, -.9f)
    cord(felt, .45f, rows = 36, sides = 30) { u ->
        val tilt = atan2(slope(u, y[0], y[1], y[2]), slope(u, x[0], x[1], x[2])) + PI_F / 2f
        Bend(at(u, x[0], x[1], x[2]), at(u, y[0], y[1], y[2]), .262f - .04f * u, tilt, (1f - u).pow(.82f) + .12f)
    }
    oval(0f, -.748f, .262f, .515f, .112f, .47f, SNOW, rings = 20)
    oval(.575f, -.875f, .225f, .125f, .125f, .125f, SNOW, rings = 14)
}

/** New Year: a midnight cone with gold stars round it and a gold bobble. */
private fun ToyParts.starryCone() {
    mesh.sweep(32, 32) { t, a, b ->
        val r = .29f * t.pow(.74f)
        // gold dots in rings, offset row by row
        val row = (t * 5f).toInt()
        val around = (atan2(b, a) / (2f * PI_F) + 1f + row * .5f / 6f) * 6f
        val dot = hypot((around - floor(around) - .5f) * .9f, (t * 5f - row - .5f)) < .2f && t > .22f
        Point(r * a, -1.189f + .472f * t, .266f + r * b, if (dot) GOLD else MIDNIGHT)
    }
    oval(0f, -1.118f, .266f, .085f, .076f, .085f, GOLD)
    oval(0f, -.738f, .268f, .33f, .068f, .24f, GOLD, rings = 18)
}

/** Easter, for everyone but the bunnies: a band with two soft long ears. */
private fun ToyParts.bunnyEars(fur: Int) {
    val band = mix(fur, 0x613452, .35f)
    cord(band, .05f, rows = 30, sides = 10) { t ->
        val a = PI_F * t
        Bend(-.64f * cos(a), -.5f - .31f * sin(a), .2f + .1f * sin(a), a - PI_F)
    }
    for (side in listOf(-1f, 1f)) {
        mesh.sweep(30, 40) { t, a, b ->
            val v = -cos(PI_F * t)
            val r = sin(PI_F * t).pow(.84f)
            val u = .16f * a * r * (1f - .08f * v)
            val inset = if (b > 0) (1f - (u / .1f).pow(2) - (v / .8f).pow(2)).coerceAtLeast(0f) else 0f
            Point(side * (.27f - .07f * v) + u, -.9f + .27f * v, .12f * r * b + .2f - .04f * inset,
                mix(SNOW, 0xffa6b5, inset * 4f))
        }
    }
}

/** Easter for the bunnies: little spring flowers across the brow. */
private fun ToyParts.blossoms() {
    val petals = listOf(0xfff8e9, 0xffc7d6, 0xd9c4ff, 0xbfeedd, 0xfff0a8)
    for (i in -2..2) {
        val x = i * .2f
        val y = -.69f + .035f * i * i
        val z = .64f - .05f * i * i
        for (p in 0..4) {
            val a = 2f * PI_F * p / 5f
            oval(x - .062f * sin(a), y + .062f * cos(a), z, .04f, .055f, .035f, petals[(i + 2) % petals.size], a)
        }
        oval(x, y, z + .03f, .036f, .036f, .034f, GOLD)
    }
}

/** What the Friend holds on the day. Sits where the camera does, in front of the tummy. */
internal fun ToyParts.seasonalProp(occasion: Occasion, fur: Int) {
    when (occasion) {
        Occasion.CHRISTMAS -> present(if (reddish(fur)) HOLLY else SANTA_RED)
        Occasion.BIRTHDAY -> cake()
        Occasion.EASTER -> paintedEgg()
        Occasion.HALLOWEEN -> pumpkin()
        Occasion.VALENTINES -> heart()
        Occasion.NEW_YEAR -> goldStar()
        Occasion.FESTIVE -> Unit
    }
}

private fun ToyParts.present(paper: Int) {
    mesh.sweep(24, 36) { t, a, b ->
        val r = sin(PI_F * t).pow(.34f)
        val x = .3f * r * sign(a) * abs(a).pow(.42f)
        val z = .5f + .17f * r * sign(b) * abs(b).pow(.42f)
        // the ribbon goes round both ways
        val ribbon = abs(x) < .05f || abs(t - .5f) < .085f
        Point(x, 1.27f - .225f * cos(t * PI_F), z, if (ribbon) 0xffe9a8 else paper)
    }
    for (s in listOf(-1f, 1f)) oval(s * .085f, 1.03f, .52f, .095f, .06f, .07f, GOLD, s * .5f)
    oval(0f, 1.045f, .54f, .04f, .04f, .045f, 0xffce4e)
}

private fun ToyParts.cake() {
    // a plate, the sponge, pink icing running over the edge, and three candles
    oval(0f, 1.44f, .52f, .37f, .045f, .2f, 0xfff8f0, rings = 16)
    mesh.sweep(22, 36) { t, a, b ->
        val r = sin(PI_F * t).pow(.3f)
        val y = 1.3f - .135f * cos(t * PI_F)
        val drip = .5f + .1f * sin(7f * atan2(b, a))
        Point(.3f * r * a, y, .52f + .17f * r * b, if (t < drip) 0xff8fb0 else 0xffe2b0)
    }
    val wax = listOf(0x53d7bf, 0xfff0a8, 0x9977ff)
    for (i in -1..1) {
        val x = i * .13f
        oval(x, 1.1f, .54f, .022f, .085f, .022f, wax[i + 1])
        oval(x, .99f, .54f, .03f, .048f, .028f, 0xffb527)
        oval(x, 1.0f, .555f, .014f, .024f, .014f, 0xfff3b0)
    }
}

private fun ToyParts.paintedEgg() {
    mesh.sweep(28, 36) { t, a, b ->
        val v = -cos(PI_F * t)
        val r = sin(PI_F * t).pow(.9f) * (1f + .16f * v)
        // a zigzag belt between two plain bands
        val zig = .5f + .05f * abs(((atan2(b, a) / PI_F * 4f) % 1f + 1f) % 1f - .5f) * 2f
        val color = when {
            abs(t - zig) < .045f -> 0xfff8e9
            t < .33f -> 0x9adfd0
            t > .68f -> 0xffc04e
            else -> 0xff8fb0
        }
        Point(.215f * r * a, 1.26f + .27f * v, .54f + .17f * r * b, color)
    }
}

private fun ToyParts.pumpkin() {
    mesh.sweep(24, 48) { t, a, b ->
        val v = -cos(PI_F * t)
        val around = atan2(b, a)
        val rib = .5f + .5f * cos(8f * around)
        val r = sin(PI_F * t).pow(.62f) * (.93f + .07f * rib)
        Point(.3f * r * a, 1.29f + .21f * v, .52f + .19f * r * b, mix(0xd9631a, 0xff9426, rib))
    }
    oval(.01f, 1.07f, .52f, .04f, .07f, .04f, 0x3f8a4e, .25f)
    for (s in listOf(-1f, 1f)) oval(s * .1f, 1.25f, .7f, .04f, .05f, .02f, INK, s * .5f)
    cord(INK, .018f, rows = 10) { t ->
        val u = 2f * t - 1f
        Bend(.12f * u, 1.36f - .035f * u * u, .7f - .03f * u * u, PI_F / 2f, min(1f, sin(PI_F * t) * 5f))
    }
}

private fun ToyParts.heart() {
    for (s in listOf(-1f, 1f)) oval(s * .105f, 1.2f, .56f, .15f, .2f, .1f, CHERRY, -s * .62f, 14)
    oval(0f, 1.27f, .57f, .13f, .13f, .1f, CHERRY, rings = 12)
    oval(-.13f, 1.11f, .655f, .035f, .05f, .012f, 0xffb7ae, .6f)
}

private fun ToyParts.goldStar() {
    val r = .26f
    for (i in 0..4) {
        val a = i * 2f * PI_F / 5f
        oval(.449f * r * sin(a), 1.25f - .449f * r * cos(a), .56f, .229f * r, .587f * r, .19f * r, GOLD, a)
    }
    oval(0f, 1.25f, .56f, .489f * r, .489f * r, .289f * r, 0xffce4e)
}
