package com.bunnyos.weather

import android.graphics.BlurMaskFilter
import android.graphics.Paint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb

/** One moulded colour: the lit face, the body and the shade that pools underneath. */
internal data class ClayColor(val lit: Color, val body: Color, val shade: Color)

internal object Clay {
    val sun = ClayColor(Color(0xFFFFE08A), Color(0xFFFFC53D), Color(0xFFEE9A1E))
    val ray = ClayColor(Color(0xFFFFD36A), Color(0xFFFFB52E), Color(0xFFE88A17))
    val moon = ClayColor(Color(0xFFFFE6A0), Color(0xFFFFCB55), Color(0xFFE39E2A))
    val cloud = ClayColor(Color(0xFFFFFFFF), Color(0xFFF1EFF2), Color(0xFFC4C1CC))
    val rainCloud = ClayColor(Color(0xFFF2F5FA), Color(0xFFD9DEE8), Color(0xFFA4ADC0))
    val stormCloud = ClayColor(Color(0xFFB9BCD6), Color(0xFF8E93B5), Color(0xFF636887))
    val sleepCloud = ClayColor(Color(0xFFE4E2E8), Color(0xFFC9C6D0), Color(0xFF9E9AA8))
    val drop = ClayColor(Color(0xFFB7DBFA), Color(0xFF78B6EE), Color(0xFF4A86C7))
    val snow = ClayColor(Color(0xFFFFFFFF), Color(0xFFE6EEF8), Color(0xFFA9B9D0))
    val bolt = ClayColor(Color(0xFFFFE89A), Color(0xFFFFCD3C), Color(0xFFE89B12))
    val fog = ClayColor(Color(0xFFE9E7EE), Color(0xFFC9C6D2), Color(0xFF9E9AAB))
    val star = ClayColor(Color(0xFFFFE9A6), Color(0xFFFFCB4D), Color(0xFFE59C22))
}

private val Ink = Color(0xFF1E1B19)

/** Reusable soft paints. Blur radii scale with the piece, so one paint per draw. */
private val blurPaint = Paint(Paint.ANTI_ALIAS_FLAG)

private fun DrawScope.blurred(path: Path, color: Color, blur: Float, dx: Float = 0f, dy: Float = 0f, style: Paint.Style = Paint.Style.FILL, stroke: Float = 0f) {
    if (blur <= 0.5f) return
    drawIntoCanvas { canvas ->
        blurPaint.reset()
        blurPaint.isAntiAlias = true
        blurPaint.color = color.toArgb()
        blurPaint.style = style
        blurPaint.strokeWidth = stroke
        blurPaint.maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
        val native = canvas.nativeCanvas
        native.save()
        native.translate(dx, dy)
        native.drawPath(path.asAndroidPath(), blurPaint)
        native.restore()
    }
}

/**
 * Draws [path] as a soft piece of matte clay: a contact shadow on whatever sits below, a broad
 * light from the top left, shade pooling along the lower rim, and a soft sheen near the top.
 * [lift] is how far the piece floats above the surface behind it, as a fraction of its size.
 */
internal fun DrawScope.clay(path: Path, color: ClayColor, lift: Float = 0.06f, shadowAlpha: Float = 0.22f, grain: Boolean = true) {
    val b = path.getBounds()
    val s = maxOf(b.width, b.height)
    if (s <= 0f) return
    if (shadowAlpha > 0f) blurred(path, Color(0xFF3A2A1A).copy(alpha = shadowAlpha), s * 0.07f, s * lift * 0.35f, s * lift)

    drawPath(
        path,
        Brush.radialGradient(
            0f to color.lit,
            0.55f to color.body,
            1f to color.shade,
            center = Offset(b.left + b.width * 0.34f, b.top + b.height * 0.26f),
            radius = s * 0.95f,
        ),
    )
    clipPath(path) {
        // Shade pooling inside the lower-right rim gives the piece its puffy thickness.
        blurred(path, color.shade.copy(alpha = 0.7f), s * 0.09f, s * 0.06f, s * 0.10f, Paint.Style.STROKE, s * 0.10f)
        // A soft sheen on the upper-left rim where the light rolls over the edge.
        blurred(path, Color.White.copy(alpha = 0.35f), s * 0.05f, -s * 0.04f, -s * 0.06f, Paint.Style.STROKE, s * 0.05f)
        // Fine matte grain, like fingertip-pressed plasticine.
        val random = java.util.Random(path.getBounds().width.toLong() * 31 + color.body.toArgb())
        val dot = maxOf(0.6f, s * 0.006f)
        if (grain) repeat((b.width * b.height / (dot * dot * 40f)).toInt().coerceAtMost(1400)) {
            val light = random.nextBoolean()
            drawCircle(
                if (light) Color.White.copy(alpha = 0.10f) else Color(0xFF3A2A1A).copy(alpha = 0.05f),
                dot,
                Offset(b.left + random.nextFloat() * b.width, b.top + random.nextFloat() * b.height),
            )
        }
    }
}

/** A tiny face pressed into a clay piece: glossy bead eyes and two blush dots. */
internal fun DrawScope.beadFace(center: Offset, size: Float, blink: Float, happy: Boolean = false, sleepy: Boolean = false) {
    val eyeGap = size * 0.21f
    val eyeW = size * 0.085f
    val eyeH = size * 0.115f
    val blush = Color(0xFFFF8FA3)
    for (side in intArrayOf(-1, 1)) {
        val eye = Offset(center.x + side * eyeGap, center.y)
        if (sleepy || happy) {
            val arc = Path().apply {
                val w = eyeW * 1.15f
                if (sleepy) {
                    moveTo(eye.x - w, eye.y)
                    quadraticTo(eye.x, eye.y + eyeH * 0.9f, eye.x + w, eye.y)
                } else {
                    moveTo(eye.x - w, eye.y + eyeH * 0.3f)
                    quadraticTo(eye.x, eye.y - eyeH * 0.9f, eye.x + w, eye.y + eyeH * 0.3f)
                }
            }
            drawPath(arc, Ink, style = androidx.compose.ui.graphics.drawscope.Stroke(size * 0.035f, cap = androidx.compose.ui.graphics.StrokeCap.Round))
        } else {
            val h = eyeH * (1f - 0.85f * blink)
            drawOval(Ink, Offset(eye.x - eyeW, eye.y - h), androidx.compose.ui.geometry.Size(eyeW * 2, h * 2))
            if (blink < 0.5f) drawCircle(Color.White.copy(alpha = 0.9f), size * 0.024f, Offset(eye.x - eyeW * 0.3f, eye.y - h * 0.4f))
        }
        drawOval(
            Brush.radialGradient(listOf(blush.copy(alpha = 0.75f), blush.copy(alpha = 0f)), Offset(center.x + side * size * 0.36f, center.y + size * 0.13f), size * 0.09f),
            Offset(center.x + side * size * 0.36f - size * 0.09f, center.y + size * 0.13f - size * 0.06f),
            androidx.compose.ui.geometry.Size(size * 0.18f, size * 0.12f),
        )
    }
    val smile = Path().apply {
        moveTo(center.x - size * 0.05f, center.y + size * 0.1f)
        quadraticTo(center.x, center.y + size * 0.15f, center.x + size * 0.05f, center.y + size * 0.1f)
    }
    drawPath(smile, Ink, style = androidx.compose.ui.graphics.drawscope.Stroke(size * 0.028f, cap = androidx.compose.ui.graphics.StrokeCap.Round))
}

// Shapes. Each takes a centre and a size in pixels.

internal fun circlePath(c: Offset, r: Float) = Path().apply { addOval(Rect(c, r)) }

private fun union(paths: List<Path>): Path = paths.reduce { acc, p -> Path().apply { op(acc, p, PathOperation.Union) } }

/** A puffy cloud, [w] wide, centred on [c]. */
internal fun cloudPath(c: Offset, w: Float): Path {
    val u = w / 2f
    return union(
        listOf(
            circlePath(Offset(c.x - u * 0.50f, c.y + u * 0.04f), u * 0.36f),
            circlePath(Offset(c.x - u * 0.02f, c.y - u * 0.16f), u * 0.48f),
            circlePath(Offset(c.x + u * 0.50f, c.y + u * 0.06f), u * 0.34f),
            Path().apply {
                addRoundRect(
                    androidx.compose.ui.geometry.RoundRect(
                        Rect(c.x - u * 0.86f, c.y - u * 0.02f, c.x + u * 0.86f, c.y + u * 0.40f),
                        androidx.compose.ui.geometry.CornerRadius(u * 0.21f),
                    ),
                )
            },
        ),
    )
}

/** A plump teardrop, [h] tall, with its round bottom centred on [c]. */
internal fun dropPath(c: Offset, h: Float): Path = Path().apply {
    val r = h * 0.36f
    val tip = Offset(c.x, c.y - h * 0.64f)
    moveTo(tip.x, tip.y)
    cubicTo(c.x + r * 0.35f, c.y - r * 1.05f, c.x + r, c.y - r * 0.6f, c.x + r, c.y)
    cubicTo(c.x + r, c.y + r * 0.56f, c.x + r * 0.56f, c.y + r, c.x, c.y + r)
    cubicTo(c.x - r * 0.56f, c.y + r, c.x - r, c.y + r * 0.56f, c.x - r, c.y)
    cubicTo(c.x - r, c.y - r * 0.6f, c.x - r * 0.35f, c.y - r * 1.05f, tip.x, tip.y)
    close()
}

/** A soft rounded triangular ray, pointing outward at [angle] radians. */
internal fun rayPath(c: Offset, angle: Float, inner: Float, outer: Float, halfWidth: Float): Path {
    val cos = kotlin.math.cos(angle)
    val sin = kotlin.math.sin(angle)
    fun p(along: Float, across: Float) = Offset(c.x + cos * along - sin * across, c.y + sin * along + cos * across)
    val tipR = halfWidth * 0.42f
    return Path().apply {
        val a = p(inner, -halfWidth)
        val b = p(inner, halfWidth)
        val t1 = p(outer - tipR, tipR)
        val t2 = p(outer - tipR, -tipR)
        val tip = p(outer + tipR * 0.2f, 0f)
        moveTo(a.x, a.y)
        lineTo(t2.x, t2.y)
        quadraticTo(tip.x, tip.y, t1.x, t1.y)
        lineTo(b.x, b.y)
        close()
    }
}

/** A fat crescent moon opening to the upper right. */
internal fun moonPath(c: Offset, r: Float): Path = Path().apply {
    op(circlePath(c, r), circlePath(Offset(c.x + r * 0.62f, c.y - r * 0.46f), r * 0.78f), PathOperation.Difference)
}

/** A chubby five-point star. */
internal fun starPath(c: Offset, r: Float): Path = Path().apply {
    val pts = (0 until 10).map { i ->
        val a = -Math.PI / 2 + i * Math.PI / 5
        val rr = if (i % 2 == 0) r else r * 0.56f
        Offset(c.x + (kotlin.math.cos(a) * rr).toFloat(), c.y + (kotlin.math.sin(a) * rr).toFloat())
    }
    for (i in pts.indices) {
        val prev = pts[(i + 9) % 10]
        val v = pts[i]
        val next = pts[(i + 1) % 10]
        val k = if (i % 2 == 0) 0.22f else 0.12f
        val a = Offset(v.x + (prev.x - v.x) * k, v.y + (prev.y - v.y) * k)
        val b = Offset(v.x + (next.x - v.x) * k, v.y + (next.y - v.y) * k)
        if (i == 0) moveTo(a.x, a.y) else lineTo(a.x, a.y)
        quadraticTo(v.x, v.y, b.x, b.y)
    }
    close()
}

/** A chunky zig-zag lightning bolt, [h] tall, centred on [c]. */
internal fun boltPath(c: Offset, h: Float): Path {
    val u = h / 2f
    val pts = listOf(
        Offset(0.16f, -1f), Offset(0.62f, -1f), Offset(0.26f, -0.18f), Offset(0.58f, -0.18f),
        Offset(-0.34f, 1f), Offset(-0.08f, 0.12f), Offset(-0.44f, 0.12f),
    ).map { Offset(c.x + it.x * u, c.y + it.y * u) }
    val r = h * 0.05f
    return Path().apply {
        val n = pts.size
        for (i in 0 until n) {
            val prev = pts[(i - 1 + n) % n]
            val v = pts[i]
            val next = pts[(i + 1) % n]
            fun toward(o: Offset): Offset {
                val dx = o.x - v.x
                val dy = o.y - v.y
                val len = kotlin.math.hypot(dx, dy)
                return Offset(v.x + dx / len * r, v.y + dy / len * r)
            }
            val a = toward(prev)
            val b = toward(next)
            if (i == 0) moveTo(a.x, a.y) else lineTo(a.x, a.y)
            quadraticTo(v.x, v.y, b.x, b.y)
        }
        close()
    }
}

/** A rounded bar, for fog. */
internal fun barPath(left: Float, top: Float, right: Float, h: Float): Path = Path().apply {
    addRoundRect(androidx.compose.ui.geometry.RoundRect(Rect(left, top, right, top + h), androidx.compose.ui.geometry.CornerRadius(h / 2f)))
}

private class Sprite(val image: ImageBitmap, val offset: Offset)

/** Rendered clay pieces, keyed by shape and pixel size. Blurs are costly; each runs once. */
private val sprites = HashMap<String, Sprite>()

/**
 * Draws a clay piece whose [shape] is built around the origin, centred at [at]. The shaded
 * piece and its shadow are rendered once into a bitmap and reused every frame.
 */
internal fun DrawScope.piece(
    key: String,
    at: Offset,
    color: ClayColor,
    lift: Float = 0.06f,
    shadowAlpha: Float = 0.22f,
    alpha: Float = 1f,
    grain: Boolean = true,
    shape: () -> Path,
) {
    val sprite = sprites.getOrPut(key) {
        val path = shape()
        val b = path.getBounds()
        val pad = maxOf(b.width, b.height) * 0.3f
        val w = (b.width + pad * 2).toInt().coerceAtLeast(1)
        val h = (b.height + pad * 2).toInt().coerceAtLeast(1)
        val image = ImageBitmap(w, h)
        CanvasDrawScope().draw(this, layoutDirection, Canvas(image), Size(w.toFloat(), h.toFloat())) {
            translate(pad - b.left, pad - b.top) { clay(path, color, lift, shadowAlpha, grain) }
        }
        Sprite(image, Offset(b.left - pad, b.top - pad))
    }
    drawImage(sprite.image, Offset(at.x + sprite.offset.x, at.y + sprite.offset.y), alpha = alpha)
}
