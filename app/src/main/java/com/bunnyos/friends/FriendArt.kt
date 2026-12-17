package com.bunnyos.friends

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.bunnyos.friends.face.Viseme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/** What the chosen Friend is doing when another page borrows it. */
internal enum class Figure {
    /** Standing, eyes open. */
    STILL,
    /** Eyes closed in a soft curve. */
    ASLEEP,
    /** A looping walk on the spot, as on the steps page. */
    WALK,
    /** Head and ears only, for peeking over something. */
    HEAD,
}

private const val WALK_FRAMES = 24
private const val FRAME_TOP = TOY_TOP - .3f
private const val FRAME_BOTTOM = TOY_BOTTOM + .06f
private const val HEAD_TOP = TOY_TOP - .12f
private const val HEAD_BOTTOM = HEAD_TOP + 2.3f

private data class Key(val look: Look, val figure: Figure, val side: Int)

/** The chosen Friend drawn once per outfit and size, so pages that borrow it never render twice. */
private object Frames {
    private val cache = LinkedHashMap<Key, List<ImageBitmap>>()

    @Synchronized fun peek(key: Key) = cache[key]

    @Synchronized fun put(key: Key, frames: List<ImageBitmap>) {
        cache[key] = frames
        while (cache.size > 12) cache.remove(cache.keys.first())
    }

    /** Rendered off the UI thread. The mesh is built per call and dropped, only the pictures stay. */
    fun render(key: Key): List<ImageBitmap> {
        val toy = FriendModel(key.look).build()
        val rig = Rig()
        val (ex, ey) = earRoot(key.look.animal)
        rig.earRoot(ex, ey)
        val side = key.side
        val rgb = IntArray(side * side)
        val depth = FloatArray(rgb.size)
        val closed = key.figure == Figure.ASLEEP
        toy.face?.pose(Viseme.REST.shape.copyOf(), if (closed) 1f else 0f)
        val (from, to) = if (key.figure == Figure.HEAD) HEAD_TOP to HEAD_BOTTOM else FRAME_TOP to FRAME_BOTTOM
        fun shot(): ImageBitmap {
            rig.solve()
            toy.render(rig, side, rgb, depth, from, to)
            return Bitmap.createBitmap(rgb, side, side, Bitmap.Config.ARGB_8888).asImageBitmap()
        }
        if (key.figure != Figure.WALK) return listOf(shot())
        return List(WALK_FRAMES) { frame ->
            walk(rig, frame * 2f * PI.toFloat() / WALK_FRAMES)
            shot()
        }
    }

    /** One stride: opposite arms and feet swing, the near foot lifts, the body bobs and sways. */
    private fun walk(rig: Rig, phase: Float) {
        rig.reset()
        rig[Part.ROOT, Ch.RY] = .5f
        rig[Part.ROOT, Ch.TY] = -.025f * (1f - cos(2f * phase))
        rig[Part.BODY, Ch.RZ] = .05f * cos(phase)
        for ((i, side) in listOf(Part.FOOT_L to -1f, Part.FOOT_R to 1f).withIndex()) {
            val (foot, s) = side
            val swing = cos(phase) * s
            val lift = max(0f, -sin(phase) * s)
            rig[foot, Ch.RX] = -.55f * swing + .5f * lift
            rig[foot, Ch.TY] = -.22f * lift
            rig[if (i == 0) Part.ARM_L else Part.ARM_R, Ch.RX] = .7f * swing
        }
        rig[Part.EAR_L, Ch.RZ] = .06f * cos(2f * phase - .45f)
        rig[Part.EAR_R, Ch.RZ] = -.06f * cos(2f * phase - .45f)
    }
}

/** The frames of the chosen Friend in this [figure], or null while the first render runs. */
@Composable
internal fun rememberFriendFrames(figure: Figure, side: Int): List<ImageBitmap>? {
    val look = FriendStore.get(LocalContext.current).look
    val key = Key(look, figure, side)
    var frames by remember(key) { mutableStateOf(Frames.peek(key)) }
    LaunchedEffect(key) {
        if (frames == null) {
            val made = withContext(Dispatchers.Default) { Frames.render(key) }
            Frames.put(key, made)
            frames = made
        }
    }
    return frames
}

/**
 * The Friend the child chose, with the system colour and the outfit they dressed it in, for any
 * page that shows a character. Draws nothing for the instant it takes to render the first time.
 */
@Composable
internal fun FriendFigure(
    modifier: Modifier = Modifier,
    figure: Figure = Figure.STILL,
    active: Boolean = true,
    side: Int = 256,
) {
    val frames = rememberFriendFrames(figure, side)
    var frame by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(active, frames, owner) {
        if (active && (frames?.size ?: 0) > 1) owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(50)
                frame = (frame + 1) % (frames?.size ?: 1)
            }
        }
    }
    Canvas(modifier) {
        val list = frames ?: return@Canvas
        drawImage(list[frame % list.size], dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
    }
}

/** The chosen Friend's head and ears as a plain bitmap, for scenes drawn straight onto a canvas. */
internal fun friendHeadBitmap(context: android.content.Context, side: Int = 192): Bitmap {
    val key = Key(FriendStore.get(context).look, Figure.HEAD, side)
    val frames = Frames.peek(key) ?: Frames.render(key).also { Frames.put(key, it) }
    return frames.first().asAndroidBitmap()
}
