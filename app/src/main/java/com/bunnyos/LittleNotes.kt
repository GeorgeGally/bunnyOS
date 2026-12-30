package com.bunnyos

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import com.bunnyos.location.rememberResumed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin

private val plateLit = Color(0xFFFBF8F2)
private val ink = Color(0xFF1E1B19)
internal const val LITTLE_NOTES_PAGE_ID = "little-notes"

internal object LittleNotesDeck {
    /** Opening the page after this long away shows a fresh note. */
    private const val AWAY_MS = 30_000L

    private val shown = mutableIntStateOf(0)
    private var store: AffirmationStore? = null
    private var leftAt = 0L

    fun attach(context: Context) {
        if (store == null) store = AffirmationStore(context)
    }

    val current: Affirmation
        get() {
            shown.intValue
            return store!!.current
        }

    fun step(direction: Int) {
        if (direction >= 0) store?.next() else store?.previous()
        shown.intValue++
    }

    fun entered(now: Long) {
        if (leftAt != 0L && now - leftAt > AWAY_MS) step(1)
        leftAt = 0L
    }

    fun left(now: Long) {
        leftAt = now
    }

    /** Opened from the watch face note: keep the one it showed. */
    fun reset() {
        leftAt = 0L
    }
}

@Composable
@OptIn(ExperimentalTextApi::class)
internal fun LittleNotes(active: Boolean = true) {
    val context = LocalContext.current
    ListenForShake(active && rememberResumed()) { LittleNotesDeck.step(1) }
    val assets = context.assets
    remember(context) { LittleNotesDeck.attach(context) }
    DisposableEffect(Unit) {
        LittleNotesDeck.entered(SystemClock.elapsedRealtime())
        onDispose { LittleNotesDeck.left(SystemClock.elapsedRealtime()) }
    }
    val font = remember(assets) {
        FontFamily(
            Font(
                "fonts/Fredoka.ttf", assets, weight = FontWeight.SemiBold,
                variationSettings = FontVariation.Settings(FontWeight.SemiBold, FontStyle.Normal)
            )
        )
    }

    BoxWithConstraints(
        Modifier.fillMaxSize().background(Color.Black)
            .clickable(role = Role.Button) { LittleNotesDeck.step(1) }
            .semantics { paneTitle = "Little Notes" },
        contentAlignment = Alignment.Center
    ) {
        ClayDial()
        Garland()
        // the words get the middle of the dial; the flowers keep to the rim
        Box(
            Modifier.fillMaxWidth(0.72f).fillMaxHeight(0.52f),
            contentAlignment = Alignment.Center
        ) {
            BasicText(
                LittleNotesDeck.current.words,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = TextStyle(
                    color = Ground.inkColor, fontFamily = font, fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center, lineHeight = 1.0.em,
                    // lines of similar length, so no word is left on its own
                    lineBreak = LineBreak.Heading
                ),
                autoSize = TextAutoSize.StepBased(minFontSize = 14.sp, maxFontSize = 25.sp, stepSize = 1.sp),
                maxLines = 3
            )
        }
    }
}

@Composable
private fun ClayDial() {
    Canvas(Modifier.fillMaxSize()) {
        val radius = size.minDimension / 2f
        // moulded from the system colour itself: lit, the colour, and its shade
        val t = Accent.tints(Ground.colour)
        drawCircle(
            Brush.radialGradient(
                0f to Color(t.lit), 0.5f to Color(t.base), 1f to Color(t.shade),
                center = center - Offset(radius * 0.37f, radius * 0.49f),
                radius = radius * 1.69f
            ),
            radius
        )
        drawCircle(
            Brush.radialGradient(0.88f to Color.Transparent, 1f to ink.copy(alpha = 0.19f), radius = radius),
            radius
        )
    }
}

/** One bloom on the rim: [at] is degrees clockwise from twelve, [out] and [big] are fractions of the radius. */
private class Bloom(val at: Float, val out: Float, val big: Float, val petal: Color, val heart: Color, val petals: Int = 5)

private val pink = Color(0xFFF58FAE)
private val coral = Color(0xFFFF7A52)
private val butter = Color(0xFFFFC94D)
private val lilac = Color(0xFFB99AE0)
private val sky = Color(0xFF86C3DA)
private val leafGreen = Color(0xFF7DAA6A)
private val leafDeep = Color(0xFF5E8C54)

// the bottom arc stays open, where the page dots sit
private val blooms = listOf(
    Bloom(326f, 0.82f, 0.175f, pink, butter),
    Bloom(354f, 0.86f, 0.095f, butter, coral),
    Bloom(27f, 0.84f, 0.135f, lilac, butter, 6),
    Bloom(63f, 0.88f, 0.09f, coral, butter),
    Bloom(103f, 0.89f, 0.125f, butter, coral, 6),
    Bloom(137f, 0.83f, 0.15f, pink, plateLit),
    Bloom(222f, 0.83f, 0.165f, coral, butter, 6),
    Bloom(257f, 0.89f, 0.11f, sky, butter),
    Bloom(292f, 0.87f, 0.115f, lilac, plateLit),
)

/** Angles of the little leaves and berries that join the blooms into a wreath. */
private val leaves = listOf(311f, 341f, 11f, 46f, 80f, 121f, 153f, 207f, 241f, 274f, 307f)
private val berries = listOf(3f, 72f, 118f, 160f, 200f, 249f, 312f)

@Composable
private fun Garland() {
    Canvas(Modifier.fillMaxSize()) {
        val r = size.minDimension / 2f
        fun spot(at: Float, out: Float): Offset {
            val a = Math.toRadians(at.toDouble())
            return center + Offset((sin(a) * out * r).toFloat(), (-cos(a) * out * r).toFloat())
        }
        leaves.forEachIndexed { i, at ->
            val base = spot(at, 0.90f)
            // alternate the two leaves of a sprig inward and outward
            for ((turn, color) in listOf(at + 55f + (i % 2) * 20f to leafGreen, at + 125f to leafDeep)) {
                rotate(turn, base) {
                    val long = r * 0.14f
                    val wide = r * 0.042f
                    val leaf = Path().apply {
                        moveTo(base.x, base.y)
                        quadraticTo(base.x + wide * 1.5f, base.y - long * 0.55f, base.x, base.y - long)
                        quadraticTo(base.x - wide * 1.5f, base.y - long * 0.55f, base.x, base.y)
                    }
                    drawPath(leaf, color)
                }
            }
        }
        berries.forEachIndexed { i, at ->
            val here = spot(at, if (i % 2 == 0) 0.82f else 0.93f)
            drawCircle(if (i % 2 == 0) coral else pink, r * 0.024f, here)
        }
        blooms.forEach { bloom ->
            val c = spot(bloom.at, bloom.out)
            val big = bloom.big * r
            drawCircle(ink.copy(alpha = 0.10f), big * 0.82f, c + Offset(big * 0.08f, big * 0.16f))
            repeat(bloom.petals) { i ->
                rotate(bloom.at + i * 360f / bloom.petals, c) {
                    val petal = c - Offset(0f, big * 0.52f)
                    drawCircle(
                        Brush.radialGradient(
                            listOf(lerp(bloom.petal, plateLit, 0.45f), bloom.petal),
                            center = petal - Offset(big * 0.15f, big * 0.15f), radius = big * 0.75f
                        ),
                        big * 0.46f, petal
                    )
                }
            }
            drawCircle(bloom.heart, big * 0.36f, c)
            drawCircle(plateLit.copy(alpha = 0.7f), big * 0.1f, c - Offset(big * 0.1f, big * 0.11f))
        }
    }
}

/** The accelerometer, only while the page is the visible one and the app is in front. */
@Composable
private fun ListenForShake(on: Boolean, onShake: () -> Unit) {
    val context = LocalContext.current
    val next by rememberUpdatedState(onShake)
    DisposableEffect(on) {
        val sm = context.getSystemService(SensorManager::class.java)
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (!on || sm == null || sensor == null) return@DisposableEffect onDispose {}
        val shake = ShakeToNext()
        val listener = object : SensorEventListener {
            private var last = 0L
            override fun onSensorChanged(e: SensorEvent) {
                val dt = if (last == 0L) 0.02f else ((e.timestamp - last) / 1e9f).coerceIn(0.001f, 0.2f)
                last = e.timestamp
                if (shake.sample(e.values[0], e.values[1], e.values[2], dt)) { Log.i("bunnyOS.notes", "shake -> next"); next() }
            }
            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}
        }
        sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        onDispose { sm.unregisterListener(listener) }
    }
}
