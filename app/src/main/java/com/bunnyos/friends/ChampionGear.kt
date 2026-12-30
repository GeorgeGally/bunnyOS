package com.bunnyos.friends

import com.bunnyos.friends.ToyMesh.Point
import com.bunnyos.friends.ToyParts.Bend
import kotlin.math.*

private const val ORANGE = 0xf26a2e
private const val ORANGE_LIT = 0xff9a55
private const val RED = 0xc43a2c
private const val RED_LIT = 0xe8604a
private const val STRIPE = 0xfff0dc
private const val MEDAL = 0xffc23a
private const val MEDAL_LIT = 0xffe38a

/** The Maths Champion kit: an orange headband round the brow and a gold star medal on a striped ribbon. */
internal fun ToyParts.championGear(fur: Int) {
    // an orange Friend would lose an orange band, so it gets the deeper red-orange
    fun gap(shift: Int) = ((fur shr shift) and 255) - ((ORANGE shr shift) and 255)
    val close = abs(gap(16)) + abs(gap(8)) + abs(gap(0)) < 150
    headband(if (close) RED else ORANGE, if (close) RED_LIT else ORANGE_LIT)
    medal(if (close) RED else ORANGE)
}

/** True when two colours are near enough that one would vanish on the other. */
private fun near(a: Int, b: Int): Boolean {
    fun gap(shift: Int) = abs(((a shr shift) and 255) - ((b shr shift) and 255))
    return gap(16) + gap(8) + gap(0) < 150
}

/** The step reward headband: sea green, or navy on a Friend that is green already. */
internal fun ToyParts.sportBand(fur: Int) {
    if (near(fur, 0x23b8a5)) headband(0x30508a, 0x5a7fc4) else headband(0x23b8a5, 0x6fe0cf)
}

/** The step reward medal: the gold star on a blue ribbon, or a red one on a blue Friend. */
internal fun ToyParts.starMedal(fur: Int) = medal(medalRibbon(fur))

/** A step medal's ribbon: blue, or red on a blue Friend. */
internal fun medalRibbon(fur: Int): Int = if (near(fur, 0x397ed7)) 0xe8334f else 0x397ed7

private fun ToyParts.headband(band: Int, lit: Int) {
    mesh.part = Part.HEAD
    // a soft ring on the forehead, a little lower at the back, open behind the ears
    val rx = .83f
    val rz = .72f
    mesh.sweep(48, 20, castsShadow = false) { t, a, b ->
        val phi = (t - .5f) * 2f * 2.55f
        val lift = -.05f * cos(phi)
        val thick = .06f * (1f + .35f * cos(phi))
        val rise = a * .14f
        Point(
            (rx + b * thick) * sin(phi) * (1f - .08f * a * a),
            -.43f + lift + rise,
            (rz + b * thick) * cos(phi) * (1f - .06f * a * a),
            if (a < -.55f && b > 0f) lit else band,
        )
    }
    // a thin cream stripe along the middle of the front
    mesh.sweep(32, 10, castsShadow = false) { t, a, b ->
        val phi = (t - .5f) * 2f * 1.15f
        val z = (rz + .052f) * cos(phi)
        Point((rx + .052f) * sin(phi), -.43f - .05f * cos(phi) + a * .02f, z + b * .006f, STRIPE)
    }
}

private fun ToyParts.medal(ribbon: Int) {
    mesh.part = Part.BODY
    // the body's own width and depth at a height, so the ribbon rests on the chest
    fun chest(y: Float): Pair<Float, Float> {
        val v = ((y - 1.107f) / .586f).coerceIn(-.99f, .99f)
        val r = sin(acos(-v)).let { it * (1f + .175f * v) }
        return .55f * r to .46f * r
    }
    for (side in listOf(-1f, 1f)) {
        for ((shift, color, radius) in listOf(Triple(0f, ribbon, .05f), Triple(.0f, STRIPE, .02f))) {
            cord(color, radius, rows = 16, sides = 10) { t ->
                val y = .76f + .52f * t
                val x = side * (.3f - .3f * t)
                val (_, z) = chest(y)
                val dx = -side * .3f
                val dy = .52f
                Bend(x, y, z * .94f + .03f + (if (color == STRIPE) .035f else 0f), atan2(dy, dx) + PI_F / 2f, 1f)
            }
        }
    }
    val cy = 1.34f
    val z = chest(cy).second * .94f + .04f
    oval(0f, cy, z, .24f, .24f, .055f, MEDAL, rings = 18)
    oval(0f, cy, z + .03f, .2f, .2f, .035f, MEDAL_LIT, rings = 16)
    for (i in 0..4) {
        val a = i * 2f * PI_F / 5f
        oval(.07f * sin(a), cy - .07f * cos(a), z + .072f, .036f, .095f, .018f, MEDAL, a, rings = 8)
    }
    oval(0f, cy, z + .075f, .06f, .06f, .02f, MEDAL, rings = 8)
}
