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
import kotlin.math.roundToInt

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
    /** Cheering with both arms up in a headband and a gold medal: a happy face, then the same with happy closed eyes. */
    CHAMPION,
    /** Puddle Hop's player, turned to run across the screen: [HOP_RUN_FRAMES] of a run, a leap with both arms flung out, then a giggle with happy closed eyes. */
    HOP,
}

/** How many frames of [Figure.HOP] are the run; the leap and the giggle follow. */
internal const val HOP_RUN_FRAMES = 12

private const val WALK_FRAMES = 24
private const val CHEER_ARM = 1.9f
private const val HOP_TURN = .62f
private const val HOP_ARM = 1.15f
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
        val champion = key.figure == Figure.CHAMPION
        val toy = FriendModel(if (champion) key.look.copy(hat = Hat.NONE, accessory = Accessory.NONE, glasses = Glasses.NONE) else key.look)
            .build(champion)
        val rig = Rig()
        rig.fit(key.look.animal)
        if (champion) {
            rig[Part.ARM_L, Ch.RZ] = CHEER_ARM; rig[Part.ARM_R, Ch.RZ] = -CHEER_ARM
            // in front of the head, so the raised hands read beside the face
            rig[Part.ARM_L, Ch.TZ] = .4f; rig[Part.ARM_R, Ch.TZ] = .4f
            rig.solve()
        }
        val side = key.side
        val rgb = IntArray(side * side)
        val depth = FloatArray(rgb.size)
        val closed = key.figure == Figure.ASLEEP
        toy.face?.pose((if (champion) Viseme.SMILE else Viseme.REST).shape.copyOf(), if (closed) 1f else 0f)
        val (from, to) = if (key.figure == Figure.HEAD) HEAD_TOP to HEAD_BOTTOM else FRAME_TOP to FRAME_BOTTOM
        fun shot(): ImageBitmap {
            rig.solve()
            toy.render(rig, side, rgb, depth, from, to)
            return Bitmap.createBitmap(rgb, side, side, Bitmap.Config.ARGB_8888).asImageBitmap()
        }
        if (champion) return listOf(shot(), run { toy.face?.pose(Viseme.SMILE.shape.copyOf(), 1f); shot() })
        if (key.figure == Figure.HOP) {
            val run = List(HOP_RUN_FRAMES) { frame ->
                rig.reset()
                rig[Part.ROOT, Ch.RY] = HOP_TURN
                Gait.apply(rig, frame.toFloat() / HOP_RUN_FRAMES, 1f, sway = .3f)
                shot()
            }
            toy.face?.pose(Viseme.SMILE.shape.copyOf(), 0f)
            rig.reset()
            rig[Part.ROOT, Ch.RY] = HOP_TURN
            rig[Part.ARM_L, Ch.RZ] = HOP_ARM; rig[Part.ARM_R, Ch.RZ] = -HOP_ARM
            rig[Part.FOOT_L, Ch.RX] = .5f; rig[Part.FOOT_R, Ch.RX] = -.5f
            rig[Part.EAR_L, Ch.RZ] = -.16f; rig[Part.EAR_R, Ch.RZ] = .16f
            val leap = shot()
            toy.face?.pose(Viseme.SMILE.shape.copyOf(), 1f)
            rig.reset()
            rig[Part.ARM_L, Ch.RZ] = HOP_ARM; rig[Part.ARM_R, Ch.RZ] = -HOP_ARM
            rig[Part.HEAD, Ch.RZ] = .08f
            return run + leap + shot()
        }
        if (key.figure != Figure.WALK) return listOf(shot())
        return List(WALK_FRAMES) { frame ->
            Gait.stepsPose(rig, frame * 2f * PI.toFloat() / WALK_FRAMES)
            shot()
        }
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

/** One still picture of an animal in a colour, standing or with its eyes closed, for the exported watch face. Slow: off the main thread. */
internal fun friendStill(animal: Animal, fur: Int, asleep: Boolean, side: Int): Bitmap =
    Frames.render(Key(Look(animal, fur and 0xFFFFFF), if (asleep) Figure.ASLEEP else Figure.STILL, side)).first().asAndroidBitmap()
