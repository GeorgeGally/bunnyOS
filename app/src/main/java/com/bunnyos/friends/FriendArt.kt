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
import androidx.compose.ui.geometry.Offset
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
    /** Sleepy, for breathing and the odd yawn: eyes closed at rest, then [YAWN_FRAMES] of a mouth opening wide with an arm stretching up, then a sleepy smile with both arms out. */
    YAWN,
    /** Looking down with both arms forward, to hold something drawn over the tummy; the second picture blinks. */
    READ,
    /** Looking about with a smile: [LOOK_TURNS] pictures as the head turns from one side to the other, then the same again mid-blink. */
    LOOK,
}

/** How many frames of [Figure.HOP] are the run; the leap and the giggle follow. */
internal const val HOP_RUN_FRAMES = 12

/** How many frames of [Figure.YAWN] are the yawn after the resting one; the sleepy smile follows. */
internal const val YAWN_FRAMES = 6
/** How many pictures [Figure.LOOK] takes to turn its head from one side to the other. */
internal const val LOOK_TURNS = 7

internal const val WALK_FRAMES = 24
private const val LOOK_YAW = .5f
private const val CHEER_ARM = 1.9f
private const val HOP_TURN = .62f
private const val HOP_ARM = 1.15f
private const val FRAME_TOP = TOY_TOP - .3f
private const val FRAME_BOTTOM = TOY_BOTTOM + .06f
private const val HEAD_TOP = TOY_TOP - .12f
private const val HEAD_BOTTOM = HEAD_TOP + 2.3f

private data class Key(val look: Look, val figure: Figure, val side: Int)

/**
 * Where a medal hangs on the walking Friend in one picture of [Figure.WALK], as parts of the picture's side:
 * the ribbon's two ends at the neck, the middle of the tummy, and how long one model unit is.
 */
internal class MedalSpot(val left: Offset, val right: Offset, val tummy: Offset, val unit: Float)

/** One [MedalSpot] for each of the [WALK_FRAMES] pictures, so the medal rides on the chest as it walks. */
internal fun walkMedalSpots(animal: Animal): List<MedalSpot> {
    val rig = Rig().also { it.fit(animal) }
    val unit = .94f / (FRAME_BOTTOM - FRAME_TOP)
    return List(WALK_FRAMES) { frame ->
        Gait.stepsFrame(rig, frame, WALK_FRAMES)
        rig.solve()
        fun at(x: Float, y: Float, z: Float): Offset {
            val p = ToyMesh.Point(x, y, z, 0).apply { project(rig.world, Part.BODY * 12, unit, .5f, .5f - (FRAME_TOP + FRAME_BOTTOM) * .5f * unit) }
            return Offset(p.sx, p.sy)
        }
        MedalSpot(at(-.3f, .74f, .3f), at(.3f, .74f, .3f), at(0f, 1.24f, .46f), unit)
    }
}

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
        if (key.figure == Figure.YAWN) {
            val yawn = List(YAWN_FRAMES + 1) { frame ->
                val k = frame.toFloat() / YAWN_FRAMES
                val mouth = FloatArray(Viseme.REST.shape.size)
                com.bunnyos.friends.face.Mouth.blend(Viseme.REST.shape, Viseme.O.shape, k, mouth)
                toy.face?.pose(mouth, 1f)
                rig.reset()
                rig[Part.HEAD, Ch.RX] = -.16f * k
                rig[Part.HEAD, Ch.RZ] = .1f * (1f - k)
                rig[Part.ARM_R, Ch.RZ] = -1.9f * k
                rig[Part.ARM_R, Ch.TZ] = .4f * k
                shot()
            }
            toy.face?.pose(Viseme.SMILE.shape.copyOf(), 1f)
            rig.reset()
            rig[Part.HEAD, Ch.RZ] = .1f
            rig[Part.ARM_L, Ch.RZ] = .8f; rig[Part.ARM_R, Ch.RZ] = -.8f
            return yawn + shot()
        }
        if (key.figure == Figure.READ) return List(2) { frame ->
            toy.face?.pose(Viseme.SMILE.shape.copyOf(), frame.toFloat())
            rig.reset()
            rig[Part.HEAD, Ch.RX] = .14f
            rig[Part.ARM_L, Ch.RZ] = .35f; rig[Part.ARM_R, Ch.RZ] = -.35f
            rig[Part.ARM_L, Ch.TZ] = .3f; rig[Part.ARM_R, Ch.TZ] = .3f
            shot()
        }
        if (key.figure == Figure.LOOK) {
            fun turns(closed: Float) = List(LOOK_TURNS) { i ->
                val side = i * 2f / (LOOK_TURNS - 1) - 1f
                toy.face?.pose(Viseme.SMILE.shape.copyOf(), closed)
                rig.reset()
                // the head leads and the body follows a little
                rig[Part.HEAD, Ch.RY] = LOOK_YAW * side
                rig[Part.ROOT, Ch.RY] = LOOK_YAW * .3f * side
                rig[Part.HEAD, Ch.RZ] = .06f * side
                shot()
            }
            return turns(0f) + turns(1f)
        }
        if (key.figure != Figure.WALK) return listOf(shot())
        return List(WALK_FRAMES) { frame ->
            Gait.stepsFrame(rig, frame, WALK_FRAMES)
            shot()
        }
    }
}

/** The frames of the chosen Friend in this [figure], or null while the first render runs. */
@Composable
internal fun rememberFriendFrames(
    figure: Figure, side: Int, look: Look = FriendStore.get(LocalContext.current).look,
): List<ImageBitmap>? {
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

/** The chosen Friend in headphones at each volume step, drawn one picture at a time so the step on show never waits for the rest. */
private object LoudFrames {
    private val one = Dispatchers.Default.limitedParallelism(1)
    private var look: Look? = null
    private var side = 0
    private var toy: ToyMesh? = null
    private val rig = Rig()
    /** The pictures so far, by step; Compose state, so a reader repaints as each one arrives. */
    val shots = androidx.compose.runtime.mutableStateMapOf<Int, ImageBitmap>()

    /** Draws what is missing for [want], the picture for [first] before the others. */
    suspend fun fill(want: Look, size: Int, first: Int) {
        val order = listOf(first.coerceIn(1, LoudPose.STEPS)) + (1..LoudPose.STEPS)
        for (step in order) withContext(one) {
            if (look != want || side != size) {
                look = want; side = size; shots.clear()
                toy = FriendModel(want.copy(hat = Hat.NONE, accessory = Accessory.HEADPHONES)).build()
                rig.fit(want.animal)
            }
            if (step in shots) return@withContext
            val mesh = toy ?: return@withContext
            LoudPose.apply(rig, mesh.face, step)
            val rgb = IntArray(size * size)
            mesh.render(rig, size, rgb, FloatArray(rgb.size), FRAME_TOP, FRAME_BOTTOM)
            shots[step] = Bitmap.createBitmap(rgb, size, size, Bitmap.Config.ARGB_8888).asImageBitmap()
        }
    }
}

/** The chosen Friend for volume [level], or null for the moment before it is drawn. */
@Composable
internal fun rememberLoudFriend(level: Int, side: Int = 256): ImageBitmap? {
    val look = FriendStore.get(LocalContext.current).look
    LaunchedEffect(look, side) { LoudFrames.fill(look, side, level) }
    return LoudFrames.shots[level]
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

/** A picture as ARGB pixels, row by row. */
internal class Layer(val width: Int, val height: Int, val pixels: IntArray)

/**
 * One animal in one colour as the watch face shows it, standing behind a sign it holds up: the [body] without its arms
 * (they are behind the sign), its [eyes] closed in a grin to lay over the open ones, the right [arm] raised for a wave,
 * the two mitts that rest on the sign's edge, and a thin [outline] of it for the always-on screen.
 */
internal class SignFriend(val body: Layer, val eyes: Layer, val arm: Layer, val pawLeft: Layer, val pawRight: Layer, val outline: Layer)

/**
 * Draws [SignFriend]. The smaller pictures are cut from the body's own frame at the boxes below, in model units;
 * tools/generate-watchface-styles.py places them from the same numbers.
 */
internal object SignPose {
    const val EYES_LEFT = -.62f
    const val EYES_TOP = -.16f
    const val EYES_RIGHT = .62f
    const val EYES_BOTTOM = .3f
    /** The arm's picture is a square about the shoulder, so the face can turn it there. */
    const val SHOULDER_X = .38f
    const val SHOULDER_Y = .74f
    const val ARM_REACH = .95f
    const val PAW_CELL = .56f
    private const val RAISED = -1.8f
    private const val GREY = 0xFF8C8C8C.toInt()

    /** Slow: off the main thread. Drawn at twice [side] and halved, so every edge is soft. */
    fun render(animal: Animal, fur: Int, side: Int): SignFriend {
        val big = side * 2
        val toy = FriendModel(Look(animal, fur and 0xFFFFFF)).build()
        val rig = Rig().also { it.fit(animal) }
        val all = (0 until Part.COUNT).flatMap { toy.surfaces(it) }
        val rgb = IntArray(big * big)
        val depth = FloatArray(big * big)
        val scale = .94f * side / (FRAME_BOTTOM - FRAME_TOP)
        fun px(x: Float) = (side * .5f + x * scale).roundToInt()
        fun py(y: Float) = (side * .5f + (y - (FRAME_TOP + FRAME_BOTTOM) * .5f) * scale).roundToInt()

        /** The toy with only the surfaces [keep] picks, at twice the size. */
        fun shot(keep: (ToyMesh.Surface) -> Boolean): IntArray {
            val shown = all.map { it.visible }
            for (s in all) s.visible = s.visible && keep(s)
            rig.solve()
            toy.render(rig, big, rgb, depth, FRAME_TOP, FRAME_BOTTOM)
            all.forEachIndexed { i, s -> s.visible = shown[i] }
            return rgb
        }
        fun mitt(part: Int) = toy.surfaces(part).drop(1).take(if (animal == Animal.SPROUT && part == Part.ARM_R) 2 else 1)
        fun paw(part: Int): Layer {
            val own = mitt(part)
            val whole = halve(shot { it in own }, big)
            var left = side; var right = 0; var top = side; var bottom = 0
            for (i in whole.pixels.indices) if (whole.pixels[i] != 0) {
                left = minOf(left, i % side); right = maxOf(right, i % side); top = minOf(top, i / side); bottom = maxOf(bottom, i / side)
            }
            val cell = (PAW_CELL * scale).roundToInt()
            return whole.cut((left + right + 1 - cell) / 2, (top + bottom + 1 - cell) / 2, cell, cell)
        }

        val arms = toy.surfaces(Part.ARM_L) + toy.surfaces(Part.ARM_R)
        toy.face?.pose(Viseme.REST.shape.copyOf(), 0f)
        val body = halve(shot { it !in arms }, big)
        val pawLeft = paw(Part.ARM_L)
        val pawRight = paw(Part.ARM_R)
        val armRight = toy.surfaces(Part.ARM_R)
        // Sprout's arm is sculpted half raised already
        rig[Part.ARM_R, Ch.RZ] = if (animal == Animal.SPROUT) RAISED * .3f else RAISED
        val reach = px(SHOULDER_X + ARM_REACH) - px(SHOULDER_X - ARM_REACH)
        val arm = halve(shot { it in armRight }, big).cut(px(SHOULDER_X - ARM_REACH), py(SHOULDER_Y - ARM_REACH), reach, reach)
        rig[Part.ARM_R, Ch.RZ] = 0f
        toy.face?.pose(Viseme.REST.shape.copyOf(), 1f)
        val closed = shot { it !in arms }
        val eyes = halve(closed, big).cut(px(EYES_LEFT), py(EYES_TOP), px(EYES_RIGHT) - px(EYES_LEFT), py(EYES_BOTTOM) - py(EYES_TOP))
        return SignFriend(body, eyes, arm, pawLeft, pawRight, halve(outline(closed, big), big))
    }

    /** The silhouette's edge and the inked lines of the face, in the always-on grey. */
    private fun outline(rgb: IntArray, big: Int): IntArray {
        val out = IntArray(rgb.size)
        val reach = 3
        for (y in reach until big - reach) for (x in reach until big - reach) {
            val at = y * big + x
            val c = rgb[at]
            if (c == 0) continue
            val edge = rgb[at - reach] == 0 || rgb[at + reach] == 0 || rgb[at - reach * big] == 0 || rgb[at + reach * big] == 0 ||
                rgb[at - 2 - 2 * big] == 0 || rgb[at + 2 - 2 * big] == 0 || rgb[at - 2 + 2 * big] == 0 || rgb[at + 2 + 2 * big] == 0
            val luma = (c shr 16 and 255) * 3 + (c shr 8 and 255) * 6 + (c and 255)
            if (edge || luma < 620) out[at] = GREY
        }
        return out
    }

    /** Half the size, each pixel the mean of four. */
    private fun halve(rgb: IntArray, big: Int): Layer {
        val side = big / 2
        val out = IntArray(side * side)
        for (y in 0 until side) for (x in 0 until side) {
            var a = 0; var r = 0; var g = 0; var b = 0
            for (k in 0..3) {
                val c = rgb[(y * 2 + k / 2) * big + x * 2 + k % 2]
                if (c == 0) continue
                a++; r += c shr 16 and 255; g += c shr 8 and 255; b += c and 255
            }
            if (a > 0) out[y * side + x] = (a * 255 / 4 shl 24) or (r / a shl 16) or (g / a shl 8) or b / a
        }
        return Layer(side, side, out)
    }

    private fun Layer.cut(left: Int, top: Int, w: Int, h: Int): Layer {
        val out = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val sx = left + x; val sy = top + y
            if (sx in 0 until width && sy in 0 until height) out[y * w + x] = pixels[sy * width + sx]
        }
        return Layer(w, h, out)
    }
}
