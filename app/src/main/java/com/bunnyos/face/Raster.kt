package com.bunnyos.face

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * A coverage field over the round screen, `n` cells across a span of 60 layout units.
 * Vector primitives are stamped into it through their signed distance; the renderer turns
 * coverage into flat light.
 */
class Raster(val n: Int) {
    val span = 60f
    val half = span / 2f
    val cell = span / n
    val light = FloatArray(n * n)
    val blush = FloatArray(n * n)
    val night = FloatArray(n * n)
    /** Pupils (dark) and catchlights (white), drawn inside the eyes. */
    val pupil = FloatArray(n * n)
    val spark = FloatArray(n * n)
    /** Deepest inside distance of any shape at each cell, for the moulded (inflated) shading. */
    val depth = FloatArray(n * n)
    /** Anti-alias width in layout units. */
    var aa = cell

    /**
     * Cells touched since the last [clear] (inclusive, empty when max < min), and the same for the
     * frame before. Everything outside the current box is zero, so clearing and shading only
     * have to visit the cells the shapes can reach, not the whole field.
     */
    var minI = n; var maxI = -1; var minJ = n; var maxJ = -1
    var prevMinI = n; var prevMaxI = -1; var prevMinJ = n; var prevMaxJ = -1

    /** Zero what the last frame stamped (the rest is already zero) and start an empty box. */
    fun clear() {
        if (maxI >= minI && maxJ >= minJ) {
            val len = maxI - minI + 1
            for (j in minJ..maxJ) {
                val from = j * n + minI
                light.fill(0f, from, from + len); blush.fill(0f, from, from + len); night.fill(0f, from, from + len)
                pupil.fill(0f, from, from + len); spark.fill(0f, from, from + len); depth.fill(0f, from, from + len)
            }
        }
        prevMinI = minI; prevMaxI = maxI; prevMinJ = minJ; prevMaxJ = maxJ
        minI = n; maxI = -1; minJ = n; maxJ = -1
    }

    fun cx(i: Int) = (i + 0.5f) * cell - half

    /**
     * Stamp a shape whose screen-space bounds are [x0,x1]×[y0,y1] (layout units, origin at centre).
     * `sdf` returns signed distance in screen layout units.
     */
    inline fun stamp(
        x0: Float, y0: Float, x1: Float, y1: Float,
        alpha: Float, channel: FloatArray,
        sdf: (Float, Float) -> Float
    ) {
        if (alpha <= 0.003f) return
        val pad = aa + cell
        val i0 = max(0, floor((x0 - pad + half) / cell).toInt())
        val i1 = min(n - 1, ceil((x1 + pad + half) / cell).toInt())
        val j0 = max(0, floor((y0 - pad + half) / cell).toInt())
        val j1 = min(n - 1, ceil((y1 + pad + half) / cell).toInt())
        if (i0 > i1 || j0 > j1) return
        if (i0 < minI) minI = i0
        if (i1 > maxI) maxI = i1
        if (j0 < minJ) minJ = j0
        if (j1 > maxJ) maxJ = j1
        val inv = 1f / aa
        for (j in j0..j1) {
            val y = (j + 0.5f) * cell - half
            val row = j * n
            for (i in i0..i1) {
                val x = (i + 0.5f) * cell - half
                val d = sdf(x, y)
                if (d >= aa * 0.5f) continue
                if (-d > depth[row + i]) depth[row + i] = -d
                var c = 0.5f - d * inv
                if (c > 1f) c = 1f
                c *= alpha
                if (c > channel[row + i]) channel[row + i] = c
            }
        }
    }
}
