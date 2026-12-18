package com.bunnyos.ootd

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import kotlin.math.cos
import kotlin.math.sin

/**
 * Line icons drawn on a 24-unit grid, big and bold for a tiny screen. No text anywhere.
 * `s` is the pixel size of the square the icon fills.
 */
fun DrawScope.icon(kind: String, ink: Color, s: Float, accent: Color = ink) {
    val k = s / 24f
    val line = Stroke(width = 2.4f * k, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val thick = Stroke(width = 3.2f * k, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun p(x: Float, y: Float) = Offset(x * k, y * k)
    fun path(block: Path.() -> Unit) = Path().apply(block)
    fun Path.m(x: Float, y: Float) = moveTo(x * k, y * k)
    fun Path.l(x: Float, y: Float) = lineTo(x * k, y * k)
    fun Path.c(a: Float, b: Float, c: Float, d: Float, e: Float, f: Float) = cubicTo(a * k, b * k, c * k, d * k, e * k, f * k)
    when (kind) {
        "hair" -> {
            drawPath(path {
                m(5f, 20.5f); c(3.8f, 15f, 4f, 10.5f, 5.6f, 8f); c(7f, 5f, 9.5f, 3.2f, 12f, 3.2f); c(14.5f, 3.2f, 17f, 5f, 18.4f, 8f)
                c(20f, 10.5f, 20.2f, 15f, 19f, 20.5f); l(15.5f, 20.5f); l(15.5f, 13f); l(8.5f, 13f); l(8.5f, 20.5f); close()
            }, ink, style = Fill)
            drawPath(path { m(8.5f, 13f); l(8.5f, 9.2f); c(11f, 10.4f, 14f, 10.4f, 15.5f, 8.6f); l(15.5f, 13f); close() }, ink, style = line)
            drawPath(path { m(8.5f, 9.4f); c(11f, 10.6f, 14f, 10.6f, 15.5f, 8.8f); l(15.5f, 13.5f); l(8.5f, 13.5f); close() }, accent, style = Fill)
            drawCircle(ink, 1.1f * k, p(10.4f, 12f))
            drawCircle(ink, 1.1f * k, p(13.6f, 12f))
        }
        "face" -> {
            drawCircle(ink, 9.5f * k, p(12f, 12f), style = line)
            drawCircle(ink, 1.3f * k, p(8.8f, 10.5f))
            drawCircle(ink, 1.3f * k, p(15.2f, 10.5f))
            drawPath(path { m(8.5f, 14.5f); c(10f, 17f, 14f, 17f, 15.5f, 14.5f) }, ink, style = line)
        }
        "top" -> drawPath(path {
            m(8f, 4f); l(3.5f, 7f); l(5.5f, 11.5f); l(8f, 10.2f); l(8f, 20.5f); l(16f, 20.5f); l(16f, 10.2f); l(18.5f, 11.5f); l(20.5f, 7f); l(16f, 4f)
            c(15f, 6.5f, 9f, 6.5f, 8f, 4f); close()
        }, ink, style = line)
        "bottom" -> drawPath(path {
            m(8f, 4.5f); l(16f, 4.5f); l(20f, 20f); l(4f, 20f); close()
            m(8.3f, 8f); l(15.7f, 8f)
        }, ink, style = line)
        "socks" -> drawPath(path {
            m(9f, 3.5f); l(15f, 3.5f); l(15f, 13.5f); l(20f, 16.5f); c(21f, 20f, 18f, 21f, 16f, 20.5f); l(10f, 19f); l(9f, 14f); close()
            m(9f, 7f); l(15f, 7f)
        }, ink, style = line)
        "shoe" -> drawPath(path {
            m(8f, 3.5f); l(14.5f, 3.5f); l(14.5f, 11f); c(14.5f, 13f, 18f, 13.5f, 20f, 15.5f); l(20f, 20f); l(5f, 20f); l(5f, 16f); l(8f, 14f); close()
            m(5f, 16.5f); l(20f, 16.5f)
        }, ink, style = line)
        "glasses" -> {
            drawCircle(ink, 4.6f * k, p(6.6f, 13f), style = line)
            drawCircle(ink, 4.6f * k, p(17.4f, 13f), style = line)
            drawPath(path { m(10.9f, 12f); c(11.7f, 10.8f, 12.3f, 10.8f, 13.1f, 12f) }, ink, style = line)
        }
        "hat" -> {
            drawPath(path { m(4.5f, 15.5f); c(4.5f, 8f, 8f, 5f, 12f, 5f); c(16f, 5f, 19f, 8f, 19.5f, 15.5f); close() }, ink, style = line)
            drawPath(path { m(19f, 15.5f); c(21f, 15.5f, 22.5f, 16f, 22.5f, 17f); c(22.5f, 17.8f, 21f, 17.5f, 19f, 17.5f) }, ink, style = line)
            drawCircle(ink, 1.1f * k, p(12f, 4.8f))
        }
        "ears" -> {
            drawCircle(ink, 4.4f * k, p(7.5f, 13f), style = line)
            drawCircle(ink, 4.4f * k, p(16.5f, 13f), style = line)
            drawCircle(ink, 1.1f * k, p(7.5f, 7.2f))
            drawCircle(ink, 1.1f * k, p(16.5f, 7.2f))
        }
        "bag" -> {
            drawPath(path { m(7f, 9f); l(17f, 9f); l(18.5f, 20f); l(5.5f, 20f); close() }, ink, style = line)
            drawPath(path { m(8.5f, 9f); c(8.5f, 2.5f, 15.5f, 2.5f, 15.5f, 9f) }, ink, style = line)
        }
        "tick" -> drawPath(path { m(5f, 12.5f); l(10f, 17.5f); l(19f, 7f) }, ink, style = thick)
        "camera" -> {
            drawPath(path {
                m(5.5f, 7f); l(7.2f, 7f); c(8.6f, 7f, 8.4f, 4.2f, 10f, 4.2f); l(14f, 4.2f); c(15.6f, 4.2f, 15.4f, 7f, 16.8f, 7f); l(18.5f, 7f)
                c(20.6f, 7f, 22f, 8.4f, 22f, 10.5f); l(22f, 16.5f); c(22f, 18.6f, 20.6f, 20f, 18.5f, 20f)
                l(5.5f, 20f); c(3.4f, 20f, 2f, 18.6f, 2f, 16.5f); l(2f, 10.5f); c(2f, 8.4f, 3.4f, 7f, 5.5f, 7f); close()
            }, ink, style = line)
            drawCircle(ink, 3.6f * k, p(12f, 13.2f), style = line)
        }
        "closet" -> {
            drawPath(path { m(12f, 9f); l(12f, 8f); c(12f, 6.4f, 14f, 6f, 14f, 4.6f); c(14f, 3.4f, 13f, 2.8f, 12f, 2.8f); c(10.8f, 2.8f, 10f, 3.6f, 10f, 4.6f) }, ink, style = line)
            drawPath(path { m(12f, 9f); l(3f, 16.5f); c(2.2f, 17.4f, 2.8f, 19f, 4f, 19f); l(20f, 19f); c(21.2f, 19f, 21.8f, 17.4f, 21f, 16.5f); close() }, ink, style = line)
        }
        "pencil" -> drawPath(path {
            m(15.5f, 4.5f); l(19.5f, 8.5f); l(8.5f, 19.5f); l(4f, 20f); l(4.5f, 15.5f); close()
            m(13f, 7f); l(17f, 11f)
        }, ink, style = line)
        "bin" -> {
            drawPath(path { m(5f, 7f); l(19f, 7f); m(9.5f, 7f); l(9.5f, 4.5f); l(14.5f, 4.5f); l(14.5f, 7f) }, ink, style = line)
            drawPath(path { m(6.5f, 7f); l(7.5f, 20f); l(16.5f, 20f); l(17.5f, 7f) }, ink, style = line)
        }
        "left" -> drawPath(path { m(15f, 4.5f); l(7.5f, 12f); l(15f, 19.5f) }, ink, style = thick)
        "right" -> drawPath(path { m(9f, 4.5f); l(16.5f, 12f); l(9f, 19.5f) }, ink, style = thick)
        "none" -> {
            drawCircle(ink, 8.5f * k, p(12f, 12f), style = thick)
            drawLine(ink, p(6f, 18f), p(18f, 6f), strokeWidth = 3.2f * k, cap = StrokeCap.Round)
        }
        "star" -> {
            val pts = (0 until 10).map {
                val a = -Math.PI / 2 + it * Math.PI / 5
                val r = if (it % 2 == 0) 9.5f else 4.2f
                Offset((12f + r * cos(a).toFloat()) * k, (12.4f + r * sin(a).toFloat()) * k)
            }
            drawPath(Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) }; close() }, ink, style = Fill)
        }
        "hanger" -> icon("closet", ink, s, accent)
    }
}

/** The four pattern swatches, drawn small inside a circle. */
fun DrawScope.patternGlyph(name: String?, ink: Color, s: Float) {
    val k = s / 24f
    when (name) {
        null -> icon("none", ink, s)
        "stripes" -> for (i in 0 until 3) drawLine(ink, Offset(4f * k, (7f + i * 5f) * k), Offset(20f * k, (7f + i * 5f) * k), strokeWidth = 2.6f * k, cap = StrokeCap.Round)
        "dots" -> for ((x, y) in listOf(7f to 7f, 17f to 7f, 12f to 12f, 7f to 17f, 17f to 17f)) drawCircle(ink, 2.1f * k, Offset(x * k, y * k))
        "hearts" -> for ((x, y) in listOf(8f to 8.5f, 16.5f to 15f)) {
            translate(x * k - 5.5f * k, y * k - 5f * k) { heartShape(ink, 11f * k) }
        }
        "flowers" -> for ((x, y) in listOf(8f to 8f, 16.5f to 15.5f)) {
            for (i in 0 until 5) {
                val a = i * 2 * Math.PI / 5 - Math.PI / 2
                drawCircle(ink, 2.1f * k, Offset((x + 2.5f * cos(a).toFloat()) * k, (y + 2.5f * sin(a).toFloat()) * k))
            }
        }
    }
}

fun DrawScope.heartShape(colour: Color, size: Float) {
    val w = size
    val h = size * 0.92f
    drawPath(Path().apply {
        moveTo(w * 0.5f, h)
        cubicTo(-w * 0.25f, h * 0.45f, w * 0.18f, -h * 0.12f, w * 0.5f, h * 0.3f)
        cubicTo(w * 0.82f, -h * 0.12f, w * 1.25f, h * 0.45f, w * 0.5f, h)
        close()
    }, colour)
}
