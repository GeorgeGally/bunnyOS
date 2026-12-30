package com.bunnyos.location

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.sin

/**
 * A flat cartoon Earth in space: bright sea, lime land with a sunlit rim, a light shade over the part of
 * the world where it is night now (the land still plain under it), small clouds floating over it on their own and a pin where the watch is. Zoomed in,
 * the coordinates sit below the pin. A place that was asked for has a marker and its name instead. Everything is a filled shape drawn straight to the canvas, so
 * it is sharp at any zoom, and nothing is allocated from one frame to the next.
 */
class GlobeArt(context: Context) {
    private val camera = Globe()
    private val trace = Trace()
    private val land = Path()
    private val ice = Path()
    private val disc = Path()
    private val light = Sunlight()
    /** The part of the disc where it is night, with the sun to the right. */
    private val shade = Path()
    private val cloud = Path().apply {
        addRoundRect(-1.5f, -0.5f, 1.5f, 0f, floatArrayOf(0.25f, 0.25f, 0.25f, 0.25f, 0.12f, 0.12f, 0.12f, 0.12f), Path.Direction.CW)
        for (b in floatArrayOf(-0.75f, -0.42f, 0.42f, 0.05f, -0.62f, 0.62f, 0.85f, -0.36f, 0.36f).toList().chunked(3)) {
            op(Path().apply { addCircle(b[0], b[1], b[2], Path.Direction.CW) }, Path.Op.UNION)
        }
    }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sea = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(-0.1f, -0.35f, 1.3f, intArrayOf(0xFF4FCBFB.toInt(), 0xFF2E9FE6.toInt()), null, Shader.TileMode.CLAMP)
    }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(
            0f, 0f, GLOW, intArrayOf(0x8C2C9BE8.toInt(), 0x8C2C9BE8.toInt(), 0x331F6FC4, 0x001F6FC4),
            floatArrayOf(0f, 1f / GLOW, 1.13f / GLOW, 1f), Shader.TileMode.CLAMP,
        )
    }
    private val puff = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(0f, -1.1f, 0f, 0f, 0xFFFFFFFF.toInt(), 0xFFCDEBFB.toInt(), Shader.TileMode.CLAMP)
    }
    /** Night rising behind the coordinates. Unit square. */
    private val dusk = Paint().apply {
        shader = LinearGradient(0f, 0.44f, 0f, 0.66f, SPACE and 0xFFFFFF, (SPACE and 0xFFFFFF) or (0xE6 shl 24), Shader.TileMode.CLAMP)
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = runCatching {
            Typeface.Builder(context.assets, "fonts/Fredoka.ttf").setFontVariationSettings("'wght' 600, 'wdth' 100").build()
        }.getOrNull() ?: Typeface.DEFAULT_BOLD
    }

    /** 1 while there is no position yet, easing to 0 once there is. */
    private var looking = 1f

    /** The marker's shape, its point at the origin. */
    private val drop = Path().apply {
        moveTo(0f, 0f)
        cubicTo(-0.25f, -0.55f, -1f, -0.95f, -1f, -1.6f)
        arcTo(-1f, -2.6f, 1f, -0.6f, 180f, 180f, false)
        cubicTo(1f, -0.95f, 0.25f, -0.55f, 0f, 0f)
        close()
    }
    private var titled: Place? = null
    private var title: List<String> = emptyList()

    /** The words for the last position, remade only when it changes. */
    private var words: Words? = null

    /** The radius of the whole globe, for a screen this size. */
    fun radius(size: Float) = size / 2f * GLOBE_R

    /** [asked]: a place is wanted, so there is nothing to say about finding the watch. */
    fun draw(canvas: Canvas, size: Float, motion: GlobeMotion, t: Float, dt: Float, utc: Long, fontScale: Float, asked: Boolean = false) {
        val r = size / 2f
        looking = if (motion.placed || motion.shown != null) (looking - dt / 0.5f).coerceAtLeast(0f) else 1f
        val depth = motion.depth
        val rs = radius(size) * exp(ln(motion.shown?.kind?.zoom ?: ZOOM_IN) * depth)
        val cx = r
        val cy = r - r * (0.1f * GlobeMotion.smooth(looking) + PIN_UP * depth)
        camera.look(motion.lat, motion.lon)
        light.fall(camera, utc)

        canvas.drawColor(SPACE)
        val whole = canvas.save()
        canvas.translate(cx, cy)

        unit(canvas, rs) { canvas.drawCircle(0f, 0f, GLOW, glow) }
        disc.rewind()
        disc.addCircle(0f, 0f, rs, Path.Direction.CW)
        val inside = canvas.save()
        canvas.clipPath(disc)
        unit(canvas, rs) { canvas.drawCircle(0f, 0f, 1.02f, sea) }
        trace(WorldShapes.lands, land, rs)
        trace(WorldShapes.ice, ice, rs)
        // a shallow below, a lit edge above, then the land itself
        val lift = r * 0.016f * (1f + 0.6f * depth)
        layer(canvas, land, -lift * 0.7f, lift, SHALLOW)
        layer(canvas, land, lift * 0.55f, -lift, LAND_LIT)
        layer(canvas, land, 0f, 0f, LAND)
        layer(canvas, ice, 0f, 0f, ICE)
        // gone once zoomed in
        if (depth < 1f) unit(canvas, rs) { night(canvas, NIGHT * (1f - depth)) }
        canvas.restoreToCount(inside)

        clouds(canvas, rs, t, motion, 1f - GlobeMotion.smooth(depth * 1.5f))
        if (motion.placed) pin(canvas, r, rs, motion, t)
        motion.shown?.let { marker(canvas, r, rs, it, motion) }
        canvas.restoreToCount(whole)

        if (looking > 0f && !asked && motion.shown == null) {
            line(canvas, "Finding you", r, r * 1.84f, size * 0.078f * min(fontScale, 1.1f), GlobeMotion.smooth(looking))
        }
        val here = motion.here * (1f - depth) * (1f - looking)
        if (here > 0f && !asked) line(canvas, "You are here", r, r * 1.84f, size * 0.078f * min(fontScale, 1.1f), here)
        val place = motion.shown
        if (place != null) title(canvas, size, place, fontScale, depth)
        else if (depth > 0f && motion.placed) details(canvas, size, motion, fontScale, depth)
    }

    private fun night(canvas: Canvas, a: Float) {
        val reach = abs(light.edge).coerceAtLeast(0.001f)
        shade.rewind()
        // round the rim away from the sun, then back along the line between night and day
        shade.arcTo(-RIM, -RIM, RIM, RIM, 90f, 180f, true)
        shade.arcTo(-reach, -RIM, reach, RIM, 270f, if (light.edge > 0f) 180f else -180f, false)
        shade.close()
        canvas.rotate(Math.toDegrees(atan2(-light.y, light.x).toDouble()).toFloat())
        fill.color = alpha(SHADE, a)
        canvas.drawPath(shade, fill)
    }

    private inline fun unit(canvas: Canvas, rs: Float, draw: () -> Unit) {
        val c = canvas.save()
        canvas.scale(rs, rs)
        draw()
        canvas.restoreToCount(c)
    }

    private fun layer(canvas: Canvas, shape: Path, dx: Float, dy: Float, color: Int) {
        fill.color = color
        val c = canvas.save()
        canvas.translate(dx, dy)
        canvas.drawPath(shape, fill)
        canvas.restoreToCount(c)
    }

    private fun trace(shapes: List<List<Outline>>, into: Path, rs: Float) {
        into.rewind()
        into.fillType = Path.FillType.EVEN_ODD
        for (i in shapes.indices) for (j in shapes[i].indices) {
            val n = shapes[i][j].project(camera, trace)
            if (n == 0) continue
            val xy = trace.xy
            into.moveTo(xy[0] * rs, -xy[1] * rs)
            for (k in 1 until n) into.lineTo(xy[k * 2] * rs, -xy[k * 2 + 1] * rs)
            into.close()
            if (trace.inverted) into.addCircle(0f, 0f, rs * Outline.RIM, Path.Direction.CW)
        }
    }

    /** They ride a little above the ground, so they lean out over the edge as they go round. */
    private fun clouds(canvas: Canvas, rs: Float, t: Float, motion: GlobeMotion, shown: Float) {
        if (shown <= 0f) return
        for (i in CLOUD_LAT.indices) {
            // each on its own wind, and slipping from the ground while the globe is turned
            camera.place((CLOUD_LAT[i] + motion.cloudLat).toDouble(), (CLOUD_LON[i] + motion.cloudLon + t * (1.2f + 0.5f * (i % 3))).toDouble())
            val day = GlobeMotion.smooth(0.5f + light.height(camera) * 4f)
            val a = shown * ((camera.z - 0.02f) / 0.2f).coerceIn(0f, 1f) * (0.6f + 0.4f * day)
            if (a <= 0f) continue
            val u = rs * CLOUD_SIZE[i] * (0.8f + 0.2f * camera.z)
            val c = canvas.save()
            canvas.translate(camera.x * rs * 1.05f, -camera.y * rs * 1.05f)
            canvas.scale(if (i % 2 == 0) u else -u, u)
            puff.alpha = (a * 255).toInt()
            canvas.drawPath(cloud, puff)
            canvas.restoreToCount(c)
        }
    }

    private fun pin(canvas: Canvas, r: Float, rs: Float, motion: GlobeMotion, t: Float) {
        camera.place(motion.placeLat, motion.placeLon)
        val shown = ((camera.z - 0.04f) / 0.16f).coerceIn(0f, 1f)
        if (shown <= 0f) return
        val x = camera.x * rs
        val y = -camera.y * rs
        val b = r * (0.06f + 0.02f * motion.depth) * (0.7f + 0.3f * camera.z) * (1f - looking * looking)
        val beat = t / 2.2f % 1f
        fill.color = alpha(WHITE, 0.55f * (1f - beat) * shown)
        canvas.drawCircle(x, y, b * (1f + 1.7f * GlobeMotion.smooth(beat)), fill)
        fill.color = alpha(WHITE, shown)
        canvas.drawCircle(x, y, b, fill)
        fill.color = alpha(PIN, shown)
        canvas.drawCircle(x, y, b * 0.68f, fill)
    }

    /** The marker of a place that was asked for: it falls, squashes a little and stands. Nothing like the round pin of the watch itself. */
    private fun marker(canvas: Canvas, r: Float, rs: Float, place: Place, motion: GlobeMotion) {
        if (motion.drop <= 0f) return
        camera.place(place.lat, place.lon)
        val seen = ((camera.z - 0.04f) / 0.16f).coerceIn(0f, 1f) * if (motion.showing) 1f else motion.depth
        if (seen <= 0f) return
        val fall = (motion.drop / 0.6f).coerceAtMost(1f)
        val squash = if (motion.drop > 0.6f) 0.22f * sin((motion.drop - 0.6f) / 0.4f * PI.toFloat()) else 0f
        val x = camera.x * rs
        val y = -camera.y * rs
        val u = r * 0.115f
        fill.color = alpha(SHADE, 0.35f * seen * fall)
        val c = canvas.save()
        canvas.translate(x, y)
        canvas.scale(u, u)
        canvas.drawOval(-0.55f * fall, -0.18f * fall, 0.55f * fall, 0.18f * fall, fill)
        canvas.translate(0f, -(1f - fall * fall) * 8f)
        canvas.scale(1f + squash, 1f - squash)
        fill.color = alpha(WHITE, seen)
        canvas.drawPath(drop, fill)
        // the same shape a little smaller, inside a white edge
        canvas.translate(0f, -1.6f)
        canvas.scale(0.8f, 0.8f)
        canvas.translate(0f, 1.6f)
        fill.color = alpha(PLACE, seen)
        canvas.drawPath(drop, fill)
        fill.color = alpha(WHITE, seen)
        canvas.drawCircle(0f, -1.6f, 0.42f, fill)
        canvas.restoreToCount(c)
    }

    /** The name of the place, on two lines when it is long, never wider than the round edge lets it be. */
    private fun title(canvas: Canvas, size: Float, place: Place, fontScale: Float, depth: Float) {
        val a = GlobeMotion.smooth((depth - 0.4f) / 0.6f)
        if (a <= 0f) return
        val c = canvas.save()
        canvas.scale(size, size)
        dusk.alpha = (a * 255).toInt()
        canvas.drawRect(0f, 0f, 1f, 1f, dusk)
        canvas.restoreToCount(c)
        if (titled != place) { titled = place; title = GlobeWords.lines(place.name) }
        val px = size * 0.125f * fontScale.coerceIn(0.9f, 1.15f)
        text.textSize = px
        val two = title.size > 1
        for (i in title.indices) {
            text.textSize = px
            val room = size * if (i == 0 && two) 0.76f else if (two) 0.6f else 0.7f
            val fit = min(if (two) px * 0.8f else px, px * room / text.measureText(title[i]))
            line(canvas, title[i], size / 2f, size * if (!two) 0.76f else if (i == 0) 0.725f else 0.835f, fit, a)
        }
    }

    private fun details(canvas: Canvas, size: Float, motion: GlobeMotion, fontScale: Float, depth: Float) {
        val w = words?.takeIf { it.lat == motion.placeLat && it.lon == motion.placeLon }
            ?: Words(motion.placeLat, motion.placeLon).also { words = it }
        val a = GlobeMotion.smooth((depth - 0.4f) / 0.6f)
        if (a <= 0f) return
        val c = canvas.save()
        canvas.scale(size, size)
        dusk.alpha = (a * 255).toInt()
        canvas.drawRect(0f, 0f, 1f, 1f, dusk)
        canvas.restoreToCount(c)
        // larger text grows about the middle line, and stops where the round edge would cut it
        val k = fontScale.coerceIn(0.9f, 1.25f)
        val r = size / 2f
        line(canvas, w.north, r, size * (0.665f - 0.02f * (k - 1f)), size * 0.1f * k, a)
        line(canvas, w.east, r, size * (0.785f + 0.04f * (k - 1f)), size * 0.1f * k, a)
        line(canvas, GlobeWords.SOURCE, r, size * (0.885f + 0.05f * (k - 1f)), size * 0.056f * k, a * 0.85f)
    }

    private fun line(canvas: Canvas, s: String, x: Float, y: Float, px: Float, a: Float) {
        text.textSize = px
        text.color = alpha(WHITE, a)
        canvas.drawText(s, x, y, text)
    }

    private class Words(val lat: Double, val lon: Double) {
        val north = GlobeWords.latitude(lat)
        val east = GlobeWords.longitude(lon)
    }

    private fun alpha(color: Int, a: Float): Int = (color and 0xFFFFFF) or ((a.coerceIn(0f, 1f) * 255f).toInt() shl 24)

    private companion object {
        const val GLOBE_R = 0.74f
        const val ZOOM_IN = 3.2f
        /** How far above the middle the pin sits once zoomed in, to leave room for the words. */
        const val PIN_UP = 0.36f
        const val GLOW = 1.34f
        /** A little past the edge of the disc, so no bright line is left round the night. */
        const val RIM = 1.02f
        const val NIGHT = 0.34f
        const val WHITE = 0xFFFFFFFF.toInt()
        const val SPACE = 0xFF07163F.toInt()
        const val SHADE = 0xFF061C54.toInt()
        const val SHALLOW = 0xFF2488D2.toInt()
        const val ICE = 0xFFEAF7FF.toInt()
        const val LAND = 0xFF8EDB2A.toInt()
        const val LAND_LIT = 0xFFEBF03C.toInt()
        const val PIN = 0xFFFF4D5E.toInt()
        const val PLACE = 0xFF9B3DF5.toInt()
        val CLOUD_LAT = floatArrayOf(34f, -6f, 52f, -34f, 12f, -22f, 40f, -48f, 2f)
        val CLOUD_LON = floatArrayOf(-48f, -22f, 28f, 62f, 84f, 128f, 160f, -120f, -150f)
        val CLOUD_SIZE = floatArrayOf(0.13f, 0.075f, 0.11f, 0.13f, 0.085f, 0.12f, 0.1f, 0.12f, 0.09f)
    }
}

/** A position in words. */
object GlobeWords {
    const val SOURCE = "Your GPS"

    fun latitude(v: Double) = degrees(v) + if (v >= 0) " N" else " S"
    fun longitude(v: Double) = degrees(v) + if (v >= 0) " E" else " W"

    /** A name for the screen: one line, or two of about the same length. */
    fun lines(name: String): List<String> {
        if (name.length <= 14) return listOf(name)
        val gap = name.indices.filter { name[it] == ' ' }.minByOrNull { abs(it - name.length / 2) } ?: return listOf(name)
        return listOf(name.take(gap), name.drop(gap + 1))
    }

    private fun degrees(v: Double) = String.format(Locale.US, "%.4f°", abs(v))
}
