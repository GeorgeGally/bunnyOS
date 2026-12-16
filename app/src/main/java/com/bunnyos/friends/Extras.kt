package com.bunnyos.friends

import com.bunnyos.friends.ToyParts.Bend
import kotlin.math.*

internal fun ToyParts.wings(icon: Boolean) {
    for (s in listOf(-1f, 1f)) {
        for (i in 0..2) {
            val x = (if (icon) .291f else .795f) - .079f * i
            oval(s * x, .95f + .132f * i, -.404f + .044f * i,
                .156f, .536f - i * .078f, .121f, mix(0xd5abff, 0xfff6f8, .4f * i), s * (.874f + .194f * i))
        }
        if (!icon) oval(.367f * s, 1.156f, -.352f, .169f, .185f, .148f, 0xdecaff)
    }
}

internal fun ToyParts.bell() {
    oval(0f, .804f, 0f, .527f, .093f, .447f, CHERRY, rings = 16)
    oval(0f, .925f, .474f, .085f, .128f, .064f, GOLD)
    oval(0f, 1.132f, .567f, .228f, .224f, .214f, 0xffc443, rings = 18)
    oval(0f, 1.061f, .572f, .249f, .034f, .221f, GOLD)
    oval(0f, 1.174f, .774f, .052f, .049f, .019f, INK)
    oval(0f, 1.251f, .746f, .02f, .091f, .035f, INK)
}

internal fun ToyParts.rainbow() {
    val colors = listOf(0xfb5679, 0xffbd3f, 0x53d7bf, 0x9977ff)
    for ((i, color) in colors.withIndex()) {
        cord(color, .036f, rows = 24) { t ->
            val a = PI_F * t
            val r = .27f - .059f * i
            Bend(.607f - r * cos(a), -.412f - r * sin(a), .565f + .012f * i, a - PI_F)
        }
    }
    for (s in listOf(-1f, 1f)) {
        oval(.607f + s * .187f, -.407f, .633f, .14f, .064f, .077f, CREAM)
        oval(.607f + s * .181f, -.455f, .633f, .08f, .077f, .077f, CREAM)
    }
}

internal fun ToyParts.satchel(icon: Boolean) {
    if (!icon) cord(0x8e4232, .048f) { t ->
        Bend(-.429f + .866f * t, .743f + .522f * t, .232f + .297f * sin(2.38f * t), -1.028f)
    }
    oval(.317f, 1.341f, .456f, .334f, .256f, .142f, 0xba5535, rings = 18)
    oval(.317f, 1.257f, .511f, .336f, .172f, .134f, 0xf19853, rings = 16)
    oval(.317f, 1.368f, .636f, .062f, .072f, .024f, GOLD)
}
