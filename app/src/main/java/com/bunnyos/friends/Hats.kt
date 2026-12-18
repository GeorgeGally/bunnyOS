package com.bunnyos.friends

import com.bunnyos.friends.ToyMesh.Point
import kotlin.math.*

/** The ears stay behind the brim. Keep every hat inside the same vertical allowance. */
internal fun ToyParts.hat(style: Hat) {
    fun brim(width: Float, color: Int, y: Float = -.738f) =
        oval(0f, y, .268f, width, .068f, width * .72f, color, rings = 18)

    fun band(width: Float, color: Int, y: Float = -.802f, height: Float = .091f) =
        oval(0f, y, .268f, width, height, width * .87f, color, rings = 18)

    // A shallow underside keeps the dome above its brim even as an isolated icon.
    fun dome(width: Float, base: Float, height: Float, z: Float, color: Int) {
        mesh.sweep(24, 36) { t, a, b ->
            val r = width * sin(t * PI_F)
            val y = base - cos(t * PI_F) * (if (t < .5f) height else .04f)
            Point(r * a, y, z + .936f * r * b, color)
        }
    }

    when (style) {
        Hat.NONE -> Unit
        Hat.SPORT_BAND -> Unit // drawn by the model: it takes the Friend's own colour into account
        Hat.FLOWER_CROWN -> {
            // a green vine round the crown of the head with seven little flowers on it
            val y = -.735f
            val vine = 0x4fae6a
            mesh.sweep(40, 12, castsShadow = false) { t, a, b ->
                val phi = t * 2f * PI_F
                Point((.47f + .035f * b) * sin(phi), y + .035f * a + .02f * cos(phi), .2f + (.43f + .035f * b) * cos(phi), vine)
            }
            val petals = listOf(0xff8fb3, 0xfff8e9, 0xc9a4ff, 0xffd166)
            for (i in 0 until 7) {
                val phi = (i - 3) * .62f
                val fx = .5f * sin(phi)
                val fz = .2f + .46f * cos(phi)
                val fy = y - .03f + .02f * cos(phi)
                val r = if (i % 2 == 0) .1f else .085f
                for (p in 0 until 5) {
                    val a = p * 2f * PI_F / 5f
                    oval(fx + r * sin(a) * cos(phi), fy - r * cos(a), fz - r * sin(a) * sin(phi), r * .62f, r * .62f, r * .5f, petals[i % petals.size], rings = 8)
                }
                oval(fx + .03f * sin(phi), fy, fz + .03f * cos(phi), r * .5f, r * .5f, r * .5f, GOLD, rings = 8)
            }
        }
        Hat.BEANIE -> {
            oval(-.073f, -.749f, .022f, .524f, .317f, .49f, 0x8c573c, -.13f, 20)
            oval(-.053f, -.691f, .048f, .618f, .153f, .564f, 0x72412e, -.104f, 20)
            oval(-.134f, -1.062f, .022f, .127f, .118f, .13f, 0x72412e)
        }
        Hat.TOP_HAT, Hat.BUCKET -> {
            val bucket = style == Hat.BUCKET
            val felt = if (bucket) 0x55c9bb else 0x473568
            brim(if (bucket) .571f else .493f, felt)
            mesh.sweep(20, 36) { t, a, b ->
                val width = if (bucket) .361f + .171f * t else .345f - .052f * t
                val r = width * sin(t * PI_F).pow(.17f)
                val ribbon = if (bucket) 0xbff5da else 0xdb8eff
                Point(a * r, -.957f - (if (bucket) .232f else .235f) * cos(t * PI_F), .268f + b * r,
                    if (t > .55f && t < .84f) ribbon else felt)
            }
            if (bucket) {
                for (s in listOf(-1f, 1f)) oval(s * .122f, -.987f, .676f, .032f, .032f, .019f, 0x215862)
            } else oval(.108f, -.839f, .566f, .052f, .052f, .036f, GOLD)
        }
        Hat.CAP -> {
            dome(.542f, -.698f, .423f, .161f, 0xf74b65)
            oval(0f, -1.138f, .161f, .073f, .052f, .073f, 0xc9355b)
            oval(.086f, -.684f, .59f, .564f, .069f, .375f, 0xce2843, -.065f, 18)
            oval(0f, -.866f, .64f, .112f, .112f, .043f, CREAM)
            oval(0f, -.866f, .676f, .058f, .058f, .019f, CHERRY)
        }
        Hat.BERET -> {
            band(.431f, 0x8b2144)
            oval(-.06f, -.904f, .179f, .625f, .201f, .473f, 0xe63356, .148f, 20)
            oval(-.134f, -1.117f, .182f, .047f, .076f, .047f, 0xaf2142, -.22f)
        }
        Hat.SUN -> {
            dome(.394f, -.764f, .429f, .208f, 0xffd47b)
            band(.413f, CHERRY)
            brim(.696f, 0xffcf68)
            oval(-.26f, -.84f, .598f, .085f, .082f, .052f, 0xffffe6)
        }
        Hat.CROWN -> {
            oval(0f, -.775f, .185f, .329f, .119f, .245f, GOLD, rings = 14)
            for (i in -1..1) {
                val x = i * .244f
                val h = if (i == 0) .34f else .26f
                mesh.sweep(12, 16) { t, a, b ->
                    val r = .162f * t.pow(.74f)
                    Point(x * (1f - .31f * t) + r * a, -.774f - h * (1f - t), .186f + r * b, GOLD)
                }
                oval(x, -.774f - h, .186f, .063f, .063f, .063f, 0xffce4e)
            }
            oval(0f, -.81f, .417f, .068f, .081f, .043f, CHERRY)
        }
        Hat.PARTY, Hat.WITCH -> {
            val party = style == Hat.PARTY
            val felt = if (party) 0xff699a else 0x7546b2
            mesh.sweep(32, 32) { t, a, b ->
                val r = (if (party) .282f else .338f) * t.pow(.74f)
                val stripe = if (party) (t * 6).toInt() % 2 == 0 else t in 0.66f..0.82f
                val bend = if (party) 0f else .253f * (1f - t).pow(3)
                Point(bend + r * a, -1.189f + .472f * t, .266f + r * b,
                    if (stripe) (if (party) 0xffecad else GOLD) else felt)
            }
            if (party) {
                oval(0f, -1.118f, .266f, .085f, .076f, .085f, GOLD)
                brim(.32f, felt)
            } else brim(.544f, 0x4c307e)
        }
        Hat.CHEF -> {
            band(.396f, 0xe5dffd, -.786f, .154f)
            for (i in -1..1) {
                oval(i * .287f, -.978f + abs(i) * .041f, .212f - abs(i) * .076f,
                    .265f, .222f, .328f, 0xe7e2ff, rings = 16)
            }
            band(.41f, 0xaaa0dd, -.739f, .081f)
        }
        Hat.SAILOR -> {
            dome(.49f, -.853f, .275f, .124f, 0xe4eeff)
            band(.507f, 0x30508a, -.804f, .151f)
            band(.508f, CREAM, -.732f, .068f)
            oval(0f, -1.104f, .123f, .109f, .079f, .1f, CHERRY)
            oval(0f, -.846f, .699f, .071f, .072f, .039f, GOLD)
        }
    }
}
