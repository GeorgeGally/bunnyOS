package com.bunnyos.friends

import com.bunnyos.friends.ToyMesh.Point
import kotlin.math.*

/** The bare head every Friend shares, in model units, so that things worn on it can follow its real surface. */
internal object HeadShape {
    const val HEIGHT = .79f
    const val DEPTH = .735f

    /** How full the head is at [v], from -1 at the crown to 1 under the chin. */
    fun fullness(v: Float) = (1f - v * v).coerceAtLeast(0f).pow(.405f)

    /** The half width, ear to ear, at height [y]. */
    fun halfWidth(y: Float) = (y / HEIGHT).let { fullness(it) * (1f + .13f * it) }

    /** The half depth, brow to back, at height [y]. */
    fun halfDepth(y: Float) = DEPTH * fullness(y / HEIGHT)
}

/**
 * Where the Christmas hat sits: a band round the head a little above the brow, dipping at the back, and a soft
 * cone that rises from that band between the ears, folds over and hangs with its bobble beside the brow.
 * Angles round the head run from 0 at the brow to a quarter turn at the right of the picture.
 */
internal object SantaFit {
    /** Half the thickness of the fur band. Its middle runs along the head's surface, so half of it is sunk in. */
    const val BAND = .1f
    const val BOBBLE = .135f

    /** How far, in radians, the hat pushes a bunny's close-set ears apart, so that both stand clear of it. */
    const val EAR_SPLAY = .5f

    /** How far any Friend's ears may swing in towards the hat before they would cut into it. */
    const val EAR_INWARD = .1f

    /** The way the tip falls: to the side away from the bows, cherries and balloons, and forward. */
    private const val FALL = -.95f
    private val fallX = sin(FALL)
    private val fallZ = cos(FALL)

    fun bandY(around: Float) = -.655f - .035f * cos(around)
    fun bandX(around: Float) = HeadShape.halfWidth(bandY(around)) * sin(around)
    fun bandZ(around: Float) = HeadShape.halfDepth(bandY(around)) * cos(around)

    // the middle of the cone: how far it has fallen outwards, and its height
    private val out = floatArrayOf(0f, -.05f, .34f, .66f)
    private val up = floatArrayOf(-.655f, -1.28f, -1.42f, -.80f)

    private fun curve(p: FloatArray, t: Float): Float {
        val s = 1f - t
        return s * s * s * p[0] + 3f * s * s * t * p[1] + 3f * s * t * t * p[2] + t * t * t * p[3]
    }

    private fun slope(p: FloatArray, t: Float): Float {
        val s = 1f - t
        return 3f * (s * s * (p[1] - p[0]) + 2f * s * t * (p[2] - p[1]) + t * t * (p[3] - p[2]))
    }

    /** A point on the cone: [t] from the band (0) to the bobble (1), [cosA] and [sinA] round it. */
    fun cone(t: Float, cosA: Float, sinA: Float, color: Int): Point {
        // round the middle line: one way is level, across the fall; the other turns over with the fold
        val levelX = -fallZ
        val levelZ = fallX
        val dOut = slope(out, t)
        val dUp = slope(up, t)
        val length = hypot(dOut, dUp).coerceAtLeast(1e-6f)
        val turnOut = -dUp / length
        val turnUp = dOut / length
        // at the band it is as wide as the head is there, and it narrows to the bobble
        val around = atan2(cosA * levelX + sinA * fallX, cosA * levelZ + sinA * fallZ)
        val wide = hypot(bandX(around), bandZ(around))
        val r = wide * (1f - t).pow(1.9f) + .095f * t.pow(.5f)
        val o = curve(out, t) + r * sinA * turnOut
        val dip = (bandY(around) - up[0]) * (1f - t).pow(3)
        return Point(o * fallX + r * cosA * levelX, curve(up, t) + r * sinA * turnUp + dip, o * fallZ + r * cosA * levelZ, color)
    }

    val bobbleX = out[3] * fallX
    val bobbleY = up[3] + .07f
    val bobbleZ = out[3] * fallZ
}

/** A floppy felt hat with a fur band snug round the head and a bobble on the tip. The ears stand up through it. */
internal fun ToyParts.santaHat(felt: Int, fur: Int) {
    mesh.sweep(44, 48, castsShadow = false) { t, a, b -> SantaFit.cone(t, a, b, felt) }
    mesh.sweep(64, 18) { t, a, b ->
        // the ends overlap a little, at the back, so no seam shows
        val around = PI_F - 2.01f * PI_F * t
        val out = SantaFit.BAND * b
        Point(SantaFit.bandX(around) + out * sin(around), SantaFit.bandY(around) + SantaFit.BAND * .9f * a,
            SantaFit.bandZ(around) + out * cos(around), fur)
    }
    oval(SantaFit.bobbleX, SantaFit.bobbleY, SantaFit.bobbleZ, SantaFit.BOBBLE, SantaFit.BOBBLE, SantaFit.BOBBLE, fur, rings = 16)
}
