package com.bunnyos.compass

import android.graphics.BlurMaskFilter
import android.os.VibrationEffect
import android.os.VibratorManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * The bunnyOS compass: one self-contained screen. Drop it anywhere in the bunnyOS world; it
 * owns its sensors and only listens to them while it is on screen.
 */
@Composable
fun CompassScreen(modifier: Modifier = Modifier) {
    val reading by rememberHeading()
    CompassFace(heading = reading.heading, lowAccuracy = reading.lowAccuracy, modifier = modifier)
}

private object Palette {
    val housing = Color(0xFF0E0D0C)
    val seat = Color(0xFF0B0A09)
    val bezel = Color(0xFF1F1C1A)
    val rib = Color(0xFF2A2724)
    val ribLit = Color(0xFF3F3A35)
    val dial = Color(0xFFF2ECE1)
    val dialLit = Color(0xFFFBF8F2)
    val dialShade = Color(0xFFDCD3C4)
    val ink = Color(0xFF1E1B19)
    val inkLit = Color(0xFF4A443E)
    val orange = Color(0xFFFF5A1F)
    val orangeLit = Color(0xFFFF8A52)
    val orangeShade = Color(0xFFD23F0B)
    val lime = Color(0xFFC5F23C)
    val ledOff = Color(0xFF3A3632)
}

/** Needle springs: light, quick and a touch bouncy. */
private val needleSpring = spring<Float>(dampingRatio = 0.58f, stiffness = 150f)

/** Dial springs: heavy and calm, so the card trails the needle like a liquid-damped compass. */
private val dialSpring = spring<Float>(dampingRatio = 0.86f, stiffness = 52f)

@Composable
internal fun CompassFace(heading: Float?, lowAccuracy: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val needle = remember { Animatable(0f) }
    val dial = remember { Animatable(0f) }
    val currentHeading by rememberUpdatedState(heading)

    LaunchedEffect(needle, dial) {
        snapshotFlow { currentHeading }.collectLatest { target ->
            if (target == null) return@collectLatest
            coroutineScope {
                launch { needle.animateTo(needle.value + CompassMath.shortestDelta(needle.value, -target), needleSpring) }
                launch { dial.animateTo(dial.value + CompassMath.shortestDelta(dial.value, -target), dialSpring) }
            }
        }
    }

    var isNorth by remember { mutableStateOf(false) }
    LaunchedEffect(dial) {
        val latch = NorthLatch(enterDegrees = 4f, exitDegrees = 9f)
        snapshotFlow { dial.value }.collect { isNorth = currentHeading != null && latch.update(-it) }
    }

    val glow by animateFloatAsState(if (isNorth) 1f else 0f, tween(if (isNorth) 260 else 520), label = "glow")
    val pop by animateFloatAsState(
        if (isNorth) 1f else 0f,
        spring(dampingRatio = 0.42f, stiffness = Spring.StiffnessMediumLow),
        label = "pop",
    )
    val pulse = remember { Animatable(1f) }
    var breath by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isNorth) {
        if (!isNorth) return@LaunchedEffect
        tick(context)
        launch {
            pulse.snapTo(0f)
            pulse.animateTo(1f, tween(1100, easing = LinearOutSlowInEasing))
        }
        val start = withFrameNanos { it }
        while (true) {
            withFrameNanos { breath = ((it - start) / 1e9f / 2.4f) % 1f }
        }
    }

    var showHint by remember { mutableStateOf(false) }
    LaunchedEffect(lowAccuracy) {
        if (lowAccuracy) delay(1500)
        showHint = lowAccuracy
    }
    val hint by animateFloatAsState(if (showHint) 1f else 0f, tween(420), label = "hint")
    var hintPhase by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(showHint) {
        if (!showHint) return@LaunchedEffect
        val start = withFrameNanos { it }
        while (true) {
            withFrameNanos { hintPhase = ((it - start) / 1e9f / 2.6f) % 1f }
        }
    }

    Spacer(
        modifier
            .fillMaxSize()
            .drawWithCache {
                val geometry = CompassGeometry(size)
                onDrawBehind {
                    drawCompass(
                        g = geometry,
                        needleDegrees = needle.value,
                        dialDegrees = dial.value,
                        glow = glow,
                        pop = pop,
                        pulse = pulse.value,
                        breath = breath,
                        hint = hint,
                        hintPhase = hintPhase,
                    )
                }
            }
    )
}

/** Everything that depends only on the screen size, built once per size. */
private class CompassGeometry(size: Size) {
    val r = size.minDimension / 2f
    val c = Offset(size.width / 2f, size.height / 2f)
    val plate = r * 0.86f
    val dotRing = r * 0.79f
    val letterRing = r * 0.625f
    val tickInner = r * 0.575f
    val tickOuter = r * 0.67f
    val tickWidth = r * 0.038f
    val letterHeight = r * 0.14f
    val letterStroke = r * 0.044f
    val needleLength = r * 0.42f
    val needleHalfWidth = r * 0.105f
    val hub = r * 0.1f

    val glyphs = mapOf(
        0 to glyphN(letterHeight),
        1 to glyphE(letterHeight),
        2 to glyphS(letterHeight),
        3 to glyphW(letterHeight),
    )

    val needleOutline = roundedPolygon(
        listOf(
            Offset(c.x, c.y - needleLength),
            Offset(c.x + needleHalfWidth, c.y),
            Offset(c.x, c.y + needleLength),
            Offset(c.x - needleHalfWidth, c.y),
        ),
        radius = r * 0.05f,
    )
    val needleShadowPath = needleOutline.asAndroidPath()
    val shadowPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.Black.copy(alpha = 0.26f).toArgb()
        maskFilter = BlurMaskFilter(r * 0.035f, BlurMaskFilter.Blur.NORMAL)
    }
    val lemniscate = Path().apply {
        val a = r * 0.46f
        for (i in 0..160) {
            val t = i / 160f * 2f * PI.toFloat()
            val p = lemniscatePoint(t, a, c)
            if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
        }
        close()
    }
}

private fun lemniscatePoint(t: Float, a: Float, c: Offset): Offset {
    val s = sin(t)
    val d = 1f + s * s
    return Offset(c.x + a * cos(t) / d, c.y + a * s * cos(t) / d)
}

/** Polygon with every corner softened by a quadratic curve, for a moulded-plastic edge. */
private fun roundedPolygon(points: List<Offset>, radius: Float): Path = Path().apply {
    val n = points.size
    for (i in 0 until n) {
        val prev = points[(i - 1 + n) % n]
        val vertex = points[i]
        val next = points[(i + 1) % n]
        val a = vertex + (prev - vertex).unit() * radius
        val b = vertex + (next - vertex).unit() * radius
        if (i == 0) moveTo(a.x, a.y) else lineTo(a.x, a.y)
        quadraticTo(vertex.x, vertex.y, b.x, b.y)
    }
    close()
}

private fun Offset.unit(): Offset {
    val length = hypot(x, y)
    return if (length == 0f) Offset.Zero else Offset(x / length, y / length)
}

// Monoline glyphs centred on the origin, drawn with round caps and joins.

private fun glyphN(h: Float) = Path().apply {
    val w = h * 0.8f
    moveTo(-w / 2, h / 2); lineTo(-w / 2, -h / 2); lineTo(w / 2, h / 2); lineTo(w / 2, -h / 2)
}

private fun glyphE(h: Float) = Path().apply {
    val w = h * 0.62f
    moveTo(w / 2, -h / 2); lineTo(-w / 2, -h / 2); lineTo(-w / 2, h / 2); lineTo(w / 2, h / 2)
    moveTo(-w / 2, 0f); lineTo(w * 0.36f, 0f)
}

private fun glyphS(h: Float) = Path().apply {
    val w = h * 0.68f
    arcTo(Rect(-w / 2, -h / 2, w / 2, 0f), -20f, -250f, forceMoveTo = true)
    arcTo(Rect(-w / 2, 0f, w / 2, h / 2), -90f, 250f, forceMoveTo = false)
}

private fun glyphW(h: Float) = Path().apply {
    val w = h * 1.08f
    moveTo(-w / 2, -h / 2); lineTo(-w / 4, h / 2); lineTo(0f, -h * 0.1f); lineTo(w / 4, h / 2); lineTo(w / 2, -h / 2)
}

private fun polar(c: Offset, radius: Float, degrees: Float): Offset {
    val radians = Math.toRadians(degrees.toDouble())
    return Offset(c.x + radius * sin(radians).toFloat(), c.y - radius * cos(radians).toFloat())
}

private fun DrawScope.drawCompass(
    g: CompassGeometry,
    needleDegrees: Float,
    dialDegrees: Float,
    glow: Float,
    pop: Float,
    pulse: Float,
    breath: Float,
    hint: Float,
    hintPhase: Float,
) {
    val r = g.r
    val c = g.c
    drawRect(Palette.housing)

    // Rubber bezel: a darker ring with moulded grip ribs, like a turnable toy dial.
    drawCircle(
        Brush.radialGradient(
            0.8f to Palette.bezel,
            1f to Palette.housing,
            center = c,
            radius = r,
        ),
        radius = r,
        center = c,
    )
    for (i in 0 until 60) {
        if (i == 0) continue
        val angle = i * 6f
        val light = ((cos(Math.toRadians((angle + 40f).toDouble())) + 1.0) / 2.0).toFloat()
        drawLine(
            lerp(Palette.rib, Palette.ribLit, light),
            start = polar(c, r * 0.905f, angle),
            end = polar(c, r * 0.955f, angle),
            strokeWidth = r * 0.02f,
            cap = StrokeCap.Round,
        )
    }

    // Moulded dial plate: a seat ring in the housing, a convex cream face lit from the top left,
    // a soft shadow pooling at the rim and a thin gleam on the upper edge.
    drawCircle(Palette.seat, radius = g.plate + r * 0.022f, center = c)
    drawCircle(
        Brush.radialGradient(
            0f to Palette.dialLit,
            0.5f to Palette.dial,
            1f to Palette.dialShade,
            center = Offset(c.x - r * 0.32f, c.y - r * 0.42f),
            radius = r * 1.45f,
        ),
        radius = g.plate,
        center = c,
    )
    drawCircle(
        Brush.radialGradient(
            0.84f to Color.Transparent,
            1f to Palette.ink.copy(alpha = 0.24f),
            center = c,
            radius = g.plate,
        ),
        radius = g.plate,
        center = c,
    )
    drawArc(
        Color.White.copy(alpha = 0.7f),
        startAngle = 198f,
        sweepAngle = 56f,
        useCenter = false,
        topLeft = Offset(c.x - g.plate + r * 0.02f, c.y - g.plate + r * 0.02f),
        size = Size((g.plate - r * 0.02f) * 2, (g.plate - r * 0.02f) * 2),
        style = Stroke(width = r * 0.012f, cap = StrokeCap.Round),
    )

    // Rotating card: pixel-dot ring and chunky ticks.
    rotate(dialDegrees, pivot = c) {
        for (i in 0 until 72) {
            if (i % 6 == 0) continue
            drawCircle(Palette.ink.copy(alpha = 0.5f), radius = r * 0.0105f, center = polar(c, g.dotRing, i * 5f))
        }
        drawCircle(Palette.orange, radius = r * 0.026f, center = polar(c, g.dotRing, 0f))
        for (i in 0 until 12) {
            if (i % 3 == 0) continue
            drawLine(
                Palette.ink,
                start = polar(c, g.tickInner, i * 30f),
                end = polar(c, g.tickOuter, i * 30f),
                strokeWidth = g.tickWidth,
                cap = StrokeCap.Round,
            )
        }
    }

    // North glow and the single pulse ring that greets her when she finds north.
    val northAt = polar(c, g.letterRing, dialDegrees)
    if (glow > 0f) {
        val breathe = 0.85f + 0.15f * sin(breath * 2f * PI.toFloat())
        drawCircle(
            Brush.radialGradient(
                0f to Palette.orange.copy(alpha = 0.34f * glow * breathe),
                1f to Palette.orange.copy(alpha = 0f),
                center = northAt,
                radius = r * 0.2f,
            ),
            radius = r * 0.2f,
            center = northAt,
        )
    }
    if (pulse < 1f) {
        drawCircle(
            Palette.orange.copy(alpha = 0.55f * (1f - pulse)),
            radius = r * (0.1f + 0.16f * pulse),
            center = northAt,
            style = Stroke(width = r * (0.022f * (1f - pulse) + 0.004f)),
        )
    }

    // Upright letters riding the card.
    val letterStroke = Stroke(width = g.letterStroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
    for (i in 0 until 4) {
        val at = polar(c, g.letterRing, dialDegrees + i * 90f)
        val color = if (i == 0) lerp(Palette.ink, Palette.orange, glow) else Palette.ink
        val s = if (i == 0) 1f + 0.14f * pop else 1f
        translate(at.x, at.y) {
            scale(s, pivot = Offset.Zero) {
                drawPath(g.glyphs.getValue(i), color, style = letterStroke)
            }
        }
    }

    drawNeedle(g, needleDegrees)

    // Lubber mark in the housing: an LED that lights lime when she faces north.
    val ledSize = Size(r * 0.036f, r * 0.064f)
    val ledTop = c.y - r * 0.93f - ledSize.height / 2
    if (glow > 0f) {
        drawCircle(
            Brush.radialGradient(
                0f to Palette.lime.copy(alpha = 0.5f * glow),
                1f to Palette.lime.copy(alpha = 0f),
                center = Offset(c.x, ledTop + ledSize.height / 2),
                radius = r * 0.09f,
            ),
            radius = r * 0.09f,
            center = Offset(c.x, ledTop + ledSize.height / 2),
        )
    }
    drawRoundRect(
        lerp(Palette.ledOff, Palette.lime, glow),
        topLeft = Offset(c.x - ledSize.width / 2, ledTop),
        size = ledSize,
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(ledSize.width / 2),
    )

    if (hint > 0f) drawCalibrationHint(g, hint, hintPhase)
}

private fun DrawScope.drawNeedle(g: CompassGeometry, degrees: Float) {
    val r = g.r
    val c = g.c
    // Soft cast shadow; the light is fixed top-left, so the offset is in screen space.
    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas
        native.save()
        native.translate(r * 0.02f, r * 0.034f)
        native.rotate(degrees, c.x, c.y)
        native.drawPath(g.needleShadowPath, g.shadowPaint)
        native.drawCircle(c.x, c.y, g.hub, g.shadowPaint)
        native.restore()
    }

    // Each half is a ridge: the facet turned toward the light is brighter, and that swaps
    // sides naturally as the needle spins.
    val theta = Math.toRadians(degrees.toDouble())
    val leftLight = ((0.6 * cos(theta) + 0.8 * sin(theta) + 1.0) / 2.0).toFloat()
    rotate(degrees, pivot = c) {
        val top = c.y - g.needleLength - r * 0.05f
        val bottom = c.y + g.needleLength + r * 0.05f
        val left = c.x - g.needleHalfWidth - r * 0.05f
        val right = c.x + g.needleHalfWidth + r * 0.05f
        clipRect(left, top, c.x, c.y) { drawPath(g.needleOutline, lerp(Palette.orangeShade, Palette.orangeLit, leftLight)) }
        clipRect(c.x, top, right, c.y) { drawPath(g.needleOutline, lerp(Palette.orangeShade, Palette.orangeLit, 1f - leftLight)) }
        clipRect(left, c.y, c.x, bottom) { drawPath(g.needleOutline, lerp(Palette.ink, Palette.inkLit, leftLight)) }
        clipRect(c.x, c.y, right, bottom) { drawPath(g.needleOutline, lerp(Palette.ink, Palette.inkLit, 1f - leftLight)) }
    }

    // Cream rivet capping the pivot.
    drawCircle(
        Brush.radialGradient(
            0f to Palette.dialLit,
            1f to Palette.dialShade,
            center = Offset(c.x - g.hub * 0.4f, c.y - g.hub * 0.5f),
            radius = g.hub * 1.6f,
        ),
        radius = g.hub,
        center = c,
    )
    drawCircle(Palette.ink.copy(alpha = 0.18f), radius = g.hub, center = c, style = Stroke(width = r * 0.008f))
    drawCircle(Palette.ink, radius = r * 0.02f, center = c)
}

private fun DrawScope.drawCalibrationHint(g: CompassGeometry, hint: Float, phase: Float) {
    val r = g.r
    val c = g.c
    drawCircle(Palette.dial.copy(alpha = 0.86f * hint), radius = g.plate - r * 0.01f, center = c)
    drawPath(
        g.lemniscate,
        Palette.ink.copy(alpha = 0.85f * hint),
        style = Stroke(width = r * 0.034f, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
    val dot = lemniscatePoint(phase * 2f * PI.toFloat(), r * 0.46f, c)
    drawCircle(Palette.orange.copy(alpha = hint), radius = r * 0.052f, center = dot)
}

private fun tick(context: android.content.Context) {
    val vibrator = context.getSystemService(VibratorManager::class.java)?.defaultVibrator ?: return
    if (vibrator.hasVibrator()) vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
}
