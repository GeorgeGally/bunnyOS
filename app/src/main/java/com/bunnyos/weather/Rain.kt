package com.bunnyos.weather

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.abs
import kotlin.random.Random

/**
 * Falling rain under the cloud: slanted drops at varied speeds, sizes and start offsets, each
 * ending in a small ripple on the ground. The arrays are filled once; a frame only reads them.
 */
internal class RainField(heavy: Boolean, lowPower: Boolean) {
    val count = (if (heavy) 16 else 7) / (if (lowPower) 2 else 1)
    private val phase = FloatArray(count)
    private val speed = FloatArray(count)
    private val x = FloatArray(count)
    private val length = FloatArray(count)
    private val slant = FloatArray(count)
    private val alpha = FloatArray(count)
    private val thin = Stroke(width = 2.4f, cap = StrokeCap.Round)

    init {
        val rnd = Random(if (heavy) 7 else 3)
        for (i in 0 until count) {
            // evenly spread start offsets and columns, nudged so no two lines of drops match
            phase[i] = (i + rnd.nextFloat() * .8f) / count
            x[i] = ((i * 7) % count + .5f) / count * 1.2f - .6f + (rnd.nextFloat() - .5f) * .06f
            speed[i] = (if (heavy) 1.5f else .6f) * (.8f + rnd.nextFloat() * .5f)
            length[i] = (if (heavy) .085f else .07f) * (.75f + rnd.nextFloat() * .5f)
            slant[i] = .07f + rnd.nextFloat() * .06f
            alpha[i] = .75f + rnd.nextFloat() * .25f
        }
    }

    /** [t] seconds; the field spans [s] pixels square, cloud base at [top], ground at [ground] (fractions of [s]). */
    fun draw(scope: DrawScope, t: Float, s: Float, top: Float, ground: Float) = with(scope) {
        val travel = (ground - top) * s
        val unit = s / 100f
        for (i in 0 until count) {
            val cycle = t * speed[i] + phase[i]
            val p = cycle - cycle.toInt()
            // gravity: slow off the cloud, quick at the end
            val fall = p * p * .55f + p * .45f
            val cx = s * (.5f + x[i] * .5f)
            val edge = (1f - abs(x[i]) / .75f).coerceIn(0f, 1f)
            val y = s * top + travel * fall
            if (p < .86f) {
                val fadeIn = (p / .08f).coerceAtMost(1f)
                val a = alpha[i] * fadeIn * edge * (1f - (p / .86f) * (p / .86f) * .35f)
                if (a > .01f) {
                    val len = length[i] * s
                    val dx = slant[i] * len
                    drawLine(
                        Color(0xFF3F94E4).copy(alpha = a),
                        Offset(cx - dx, y - len),
                        Offset(cx, y),
                        strokeWidth = 4.2f * unit * (.75f + length[i] * 4f),
                        cap = StrokeCap.Round,
                    )
                }
            } else {
                // landed: a flat ring widens and fades
                val q = (p - .86f) / .14f
                val a = alpha[i] * edge * (1f - q) * .8f
                if (a > .01f) {
                    val w = (3f + 7f * q) * unit
                    val h = w * .32f
                    drawOval(
                        Color(0xFF3F94E4).copy(alpha = a),
                        Offset(cx - w, s * ground - h),
                        Size(w * 2f, h * 2f),
                        style = thin,
                    )
                }
            }
        }
    }

    companion object {
        /** Under 20% and not charging: fewer drops. */
        fun lowPower(context: Context): Boolean {
            val i: Intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return false
            val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            return !charging && level >= 0 && level * 100 / scale <= 20
        }
    }
}

/**
 * Draws [field]'s rain over a [Modifier]-sized square while [running]: one canvas pass per frame,
 * at most 60 fps (30 on low battery), and no frames at all when paused, in ambient or off screen.
 */
@Composable
internal fun RainLayer(heavy: Boolean, running: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val low = remember { RainField.lowPower(context) }
    val field = remember(heavy) { RainField(heavy, low) }
    var now by remember { mutableLongStateOf(0L) }
    LaunchedEffect(running, lifecycle) {
        if (!running) return@LaunchedEffect
        val gap = if (low) 33_000_000L else 16_000_000L
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var last = 0L
            while (true) {
                withFrameNanos { n ->
                    if (n - last >= gap) { last = n; now = n }
                }
            }
        }
    }
    Canvas(modifier) {
        val t = (now / 1_000_000L) / 1000f
        field.draw(this, t, size.minDimension, RAIN_TOP, RAIN_GROUND)
    }
}

private const val RAIN_TOP = .45f
private const val RAIN_GROUND = .86f
