package com.bunnyos.friends

import com.bunnyos.friends.ToyParts.Bend
import com.bunnyos.friends.ToyMesh.Point
import kotlin.math.*

private data class Rim(val x: Float, val y: Float)

/** Clockwise outline of one lens. The solid lens and wire follow exactly the same curve. */
private fun Glasses.rim(a: Float, side: Float): Rim {
    val u = cos(a)
    val v = sin(a)
    return when (this) {
        Glasses.SQUARE, Glasses.GOGGLES, Glasses.THREE_D -> {
            val p = if (this == Glasses.GOGGLES) .63f else .46f
            Rim(.275f * sign(u) * abs(u).pow(p), .212f * sign(v) * abs(v).pow(p))
        }
        Glasses.HEART -> Rim(.293f * v.pow(3), -.016f * (13f * u - 5f * cos(2 * a) - 2f * cos(3 * a) - cos(4 * a)) - .04f)
        Glasses.STAR -> {
            val r = .248f - .067f * sin(5f * a)
            Rim(u * r, v * r)
        }
        Glasses.OVAL -> Rim(.29f * u, .159f * v)
        Glasses.CAT_EYE -> Rim(.278f * u * (1f - .29f * v), .19f * v - .116f * side * u)
        Glasses.AVIATOR -> Rim(.283f * u * (1f - .166f * v), .247f * v + .05f * u * side)
        Glasses.HEX -> {
            val r = .235f / cos(a.mod(PI_F / 3f) - PI_F / 6f)
            Rim(r * u, r * v)
        }
        else -> Rim(.261f * u, .254f * v)
    }
}

internal fun ToyParts.eyewear(style: Glasses, wolf: Boolean, icon: Boolean = false) {
    val frame = when (style) {
        Glasses.NONE -> return
        Glasses.GLASSES -> 0x523145
        Glasses.SUNGLASSES -> 0xf99433
        Glasses.SQUARE -> 0x397ed7
        Glasses.HEART -> 0xea3069
        Glasses.OVAL -> 0x19af92
        Glasses.AVIATOR, Glasses.STAR -> GOLD
        Glasses.CAT_EYE -> 0xa65be9
        Glasses.GOGGLES -> 0x155281
        Glasses.HEX -> 0xe85938
        Glasses.VISOR -> 0x5d4685
        Glasses.THREE_D -> 0x3b2f55
    }
    val lens = when (style) {
        Glasses.SUNGLASSES -> 0x292649
        Glasses.HEART -> 0xff859d
        Glasses.AVIATOR -> 0x405e7a
        Glasses.GOGGLES -> 0x35d9e6
        Glasses.VISOR -> 0x9275fa
        else -> null
    }
    // paper 3D glasses: one red lens, one blue
    fun lensOn(side: Float): Int? = if (style == Glasses.THREE_D) (if (side < 0f) 0xf0465a else 0x2fb8e8) else lens
    val wire = when {
        style == Glasses.GOGGLES || style == Glasses.THREE_D -> .058f
        icon -> .049f
        else -> .033f
    }
    val center = .073f
    val front = if (wolf) .921f else .846f
    if (style == Glasses.VISOR) {
        mesh.sweep(24, 56) { t, a, b ->
            val r = sin(PI_F * t).pow(.53f)
            val x = .694f * r * sign(a) * abs(a).pow(.52f)
            val y = center - .207f * cos(PI_F * t)
            val color = if (t < .2f || t > .8f) frame else mix(0x46dafb, 0xbc50ea, .5f + x)
            Point(x, y, front + .068f - .31f * x * x + .065f * b * r, color)
        }
    } else {
        val bridge = when (style) {
            Glasses.OVAL, Glasses.SQUARE, Glasses.HEX -> .102f
            Glasses.CAT_EYE -> .121f
            Glasses.STAR -> .125f
            else -> .116f
        }
        oval(0f, center, front + .05f, bridge, wire, wire, frame)
        if (style == Glasses.AVIATOR) oval(0f, center - .144f, front + .05f, .173f, .018f, .023f, frame)
    }

    for (s in listOf(-1f, 1f)) {
        val x = s * .368f
        if (style != Glasses.VISOR) {
            val steps = if (style == Glasses.STAR) 60 else 48
            cord(frame, wire, rows = steps) { t ->
                val angle = t * 2f * PI_F
                val p = style.rim(angle, s)
                val before = style.rim(angle - .01f, s)
                val after = style.rim(angle + .01f, s)
                val tilt = atan2(before.x - after.x, after.y - before.y)
                Bend(x + p.x, center + p.y, front - .19f * s * p.x, tilt)
            }
            val glass = lensOn(s)
            if (glass != null) {
                mesh.sweep(12, steps, castsShadow = false) { t, a, b ->
                    val outline = style.rim(atan2(b, a), s)
                    val r = sin(t * PI_F)
                    val dx = outline.x * r
                    val dy = outline.y * r
                    Point(x + dx, center + dy, front - .19f * s * dx + .061f * cos(PI_F * t), glass)
                }
                oval(x - .067f, center - .045f, front + .057f + s * .013f,
                    .027f, .078f, .014f, mix(glass, 0xffffff, .59f), .638f)
            }
        }
        if (!icon) {
            val joint = if (style == Glasses.CAT_EYE) .56f else .63f
            val run = .965f - joint
            val reach = front - .05f
            oval((joint + run * .5f) * s, center, reach * .5f, wire, wire, .52f * hypot(run, reach),
                frame, yaw = -s * atan2(run, reach))
        }
    }
}
