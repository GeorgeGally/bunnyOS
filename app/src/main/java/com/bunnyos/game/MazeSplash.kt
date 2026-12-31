package com.bunnyos.game

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.CornerPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.provider.Settings
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import com.bunnyos.face.rememberFrames
import com.bunnyos.friends.Figure
import com.bunnyos.friends.LOOK_TURNS
import com.bunnyos.friends.rememberFriendFrames
import com.bunnyos.pages.PageContext
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

internal const val MAZE_TITLE = "A-Maze-zing"

/** A-Maze-zing's splash: the Friend at the way in to a hedge maze, the smiling star waiting at the far side. It stays until it is tapped; the tap starts the game at once. */
@Composable
internal fun MazeSplash(ctx: PageContext, onTap: () -> Unit) {
    val context = LocalContext.current
    val fontScale = LocalDensity.current.fontScale
    remember { MazeSplashArt.load(context) }
    val calm = remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val frames = rememberFriendFrames(Figure.LOOK, 256)
    val shots = remember(frames) { frames?.map { it.asAndroidBitmap() } }
    // animates only while this page is on screen
    val frame = rememberFrames(ctx.active && !calm) { }
    val start by rememberUpdatedState(onTap)
    ComposeCanvas(
        Modifier
            .fillMaxSize()
            .semantics {
                contentDescription = MAZE_TITLE
                onClick(label = "Play $MAZE_TITLE") { start(); true }
            }
            .pointerInput(Unit) { detectTapGestures { start() } }
    ) {
        val t = if (calm) 0f else (frame / 1e9 % 3600.0).toFloat()
        drawIntoCanvas { MazeSplashArt.draw(it.nativeCanvas, size.minDimension, t, fontScale, shots) }
    }
}

/**
 * The hedge maze on the splash: a real little maze on a grid, seen from above and behind the way in.
 * Across is measured in cells from the middle, deep in cells from the near wall; the camera turns
 * those into dial widths.
 */
internal object MazeGarden {
    const val COLS = 5
    const val ROWS = 4
    /** The column of the gap in the near wall, where the Friend stands. */
    const val ENTRY = 2
    /** The column of the gap in the far wall, where the star waits. */
    const val GOAL = 3

    /** One straight piece of hedge on the ground. */
    class Hedge(val x0: Float, val x1: Float, val z0: Float, val z1: Float)

    const val THICK = .34f
    const val HEIGHT = .32f

    // ---- the camera

    private const val HORIZON = 0f
    private const val DROP = .84f
    private const val AWAY = 6f
    private const val CELL = .26f

    /** How big things look [z] cells deep: 1 at the near wall, smaller farther off. */
    fun near(z: Float) = AWAY / (z + AWAY)
    fun x(x: Float, z: Float) = .5f + x * CELL * near(z)
    /** Where the ground is; [up] cells above it. */
    fun y(z: Float, up: Float = 0f) = HORIZON + (DROP - up * CELL) * near(z)

    // ---- the maze

    /** A hedge along the near edge of cell (column, row); row [ROWS] is the far wall. */
    private val across = Array(COLS) { BooleanArray(ROWS + 1) { true } }
    /** A hedge along the left edge of cell (column, row); column [COLS] is the right wall. */
    private val along = Array(COLS + 1) { BooleanArray(ROWS) { true } }

    init {
        // carve a path that visits every cell once, so there is exactly one way through
        val seen = Array(COLS) { BooleanArray(ROWS) }
        val dice = Random(SEED)
        val trail = ArrayDeque<Pair<Int, Int>>()
        trail.addLast(ENTRY to 0)
        seen[ENTRY][0] = true
        while (trail.isNotEmpty()) {
            val (c, r) = trail.last()
            val next = neighbours(c, r).filter { (nc, nr) -> !seen[nc][nr] }
            if (next.isEmpty()) { trail.removeLast(); continue }
            val (nc, nr) = next[dice.nextInt(next.size)]
            when {
                nc > c -> along[nc][r] = false
                nc < c -> along[c][r] = false
                nr > r -> across[c][nr] = false
                else -> across[c][r] = false
            }
            seen[nc][nr] = true
            trail.addLast(nc to nr)
        }
        across[ENTRY][0] = false
        across[GOAL][ROWS] = false
    }

    private fun neighbours(c: Int, r: Int) = listOf(c + 1 to r, c - 1 to r, c to r + 1, c to r - 1)
        .filter { (nc, nr) -> nc in 0 until COLS && nr in 0 until ROWS }

    /** Whether you can walk from cell ([c], [r]) straight into its neighbour ([nc], [nr]). */
    fun open(c: Int, r: Int, nc: Int, nr: Int) = when {
        nc > c -> !along[nc][r]
        nc < c -> !along[c][r]
        nr > r -> !across[c][nr]
        else -> !across[c][r]
    }

    /** The cells walked from the way in to the star, or none if the hedges shut it off. */
    fun route(): List<Pair<Int, Int>> {
        val from = HashMap<Pair<Int, Int>, Pair<Int, Int>?>()
        val queue = ArrayDeque<Pair<Int, Int>>()
        val goal = GOAL to ROWS - 1
        from[ENTRY to 0] = null
        queue.addLast(ENTRY to 0)
        while (queue.isNotEmpty()) {
            val at = queue.removeFirst()
            if (at == goal) return generateSequence(at) { from[it] }.toList().reversed()
            for (next in neighbours(at.first, at.second)) {
                if (next in from || !open(at.first, at.second, next.first, next.second)) continue
                from[next] = at
                queue.addLast(next)
            }
        }
        return emptyList()
    }

    /** Every piece of hedge, the farthest first, so nearer ones are painted over them. */
    val hedges: List<Hedge> = buildList {
        val half = THICK / 2f
        val left = -COLS / 2f
        for (c in 0 until COLS) for (r in 0..ROWS) if (across[c][r])
            add(Hedge(left + c - half, left + c + 1 + half, r - half, r + half))
        for (c in 0..COLS) for (r in 0 until ROWS) if (along[c][r])
            add(Hedge(left + c - half, left + c + half, r - half, r + 1 + half))
    }.sortedByDescending { it.z0 + it.z1 }

    private const val SEED = 5L

    // ---- who stands where, in cells

    val entryX = ENTRY + .5f - COLS / 2f
    val goalX = GOAL + .5f - COLS / 2f
    /** The Friend stands just outside the gap. */
    const val FRIEND_Z = -.42f
    /** The star's pole stands just past the far gap. */
    const val STAR_Z = ROWS + .3f
    const val STAR_UP = .95f

    const val BUTTERFLY_PACE = .5f

    /** The butterfly's lazy sweep from side to side over the hedges and the Friend's ears, in dial widths. */
    fun butterfly(t: Float): Pair<Float, Float> {
        val a = t * BUTTERFLY_PACE
        val side = sin(a)
        return .5f + .3f * side to .445f + .045f * side * side + .012f * sin(3f * a)
    }
}

/**
 * The scene: a pink sky, a cream hill, the mint hedge maze on it and the name above. All of that is
 * painted once per size; a frame only moves the star's glow, the butterfly and the Friend, whose head
 * follows the butterfly.
 */
private object MazeSplashArt {
    private const val INK = 0xFF5E2C32.toInt()
    private const val HAZE = 0xFFFFE6E4.toInt()
    private const val HEDGE_TOP = 0xFFC9F4D6.toInt()
    private const val HEDGE_RIM = 0xFFE4FBE6.toInt()
    private const val HEDGE_LIT = 0xFF6FD2A4.toInt()
    private const val HEDGE_DARK = 0xFF36A283.toInt()
    private const val HEDGE_DEEP = 0xFF2A8A70.toInt()
    private val PETALS = intArrayOf(0xFFFF9DB6.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFB7C9.toInt())

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val picture = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val path = Path()
    private val box = RectF()
    private var type: Typeface = Typeface.DEFAULT_BOLD
    private var loaded = false

    private var back: Bitmap? = null
    private var made = ""

    fun load(context: android.content.Context) {
        if (loaded) return
        loaded = true
        type = runCatching {
            Typeface.Builder(context.assets, "fonts/Fredoka.ttf").setFontVariationSettings("'wght' 700, 'wdth' 100").build()
        }.getOrDefault(Typeface.DEFAULT_BOLD)
    }

    private const val FRIEND_W = .47f
    /** How far down its picture the Friend's feet are. */
    private const val FEET = .954f

    private val starX = MazeGarden.x(MazeGarden.goalX, MazeGarden.STAR_Z)
    private val starY = MazeGarden.y(MazeGarden.STAR_Z, MazeGarden.STAR_UP)

    fun draw(c: Canvas, s: Float, t: Float, fontScale: Float, shots: List<Bitmap>?) {
        val stamp = "${s.toInt()}/${(fontScale * 10).toInt()}/${com.bunnyos.Ground.colour}"
        if (stamp != made || back == null) paintStill(s, fontScale, stamp)
        c.drawBitmap(back!!, 0f, 0f, null)
        star(c, s, t)
        val (bx, by) = MazeGarden.butterfly(t)
        butterfly(c, s, bx, by, t)
        friend(c, s, t, shots, bx)
    }

    private fun paintStill(s: Float, fontScale: Float, stamp: String) {
        made = stamp
        val side = s.toInt().coerceAtLeast(1)
        val a = back?.takeIf { it.width == side } ?: Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        a.eraseColor(0)
        val c = Canvas(a)
        sky(c, s)
        hill(c, s)
        trees(c, s)
        pole(c, s)
        maze(c, s)
        posies(c, s)
        title(c, s, MAZE_TITLE, fontScale)
        back = a
        shapeStar(s)
    }

    private fun sky(c: Canvas, s: Float) {
        // the system colour, paling toward the garden's far hills
        val ground = com.bunnyos.Accent.tints(com.bunnyos.Ground.colour)
        paint.shader = LinearGradient(0f, 0f, 0f, s * .6f, ground.base, ground.lit, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, s, s, paint)
        paint.shader = null
        // far-off rounded hills, one behind the other
        fun far(cx: Float, cy: Float, r: Float, color: Int) {
            paint.color = color
            c.drawCircle(s * cx, s * cy, s * r, paint)
        }
        far(.1f, .78f, .36f, 0xFFF6C4DC.toInt())
        far(.92f, .8f, .4f, 0xFFF9CFE0.toInt())
        // flat-bottomed clouds
        fun cloud(cx: Float, cy: Float, w: Float, alpha: Int) {
            paint.color = Color.WHITE
            paint.alpha = alpha
            val r = w * .26f
            c.drawCircle(s * (cx - w * .24f), s * cy, s * r * .8f, paint)
            c.drawCircle(s * (cx + w * .24f), s * (cy + r * .06f), s * r * .72f, paint)
            c.drawCircle(s * cx, s * (cy - r * .34f), s * r, paint)
            box.set(s * (cx - w * .5f), s * cy, s * (cx + w * .5f), s * (cy + r * .78f))
            c.drawRoundRect(box, s * r * .4f, s * r * .4f, paint)
            paint.alpha = 255
        }
        cloud(.17f, .37f, .17f, 215)
        cloud(.86f, .33f, .13f, 190)
    }

    /** The cream hill the maze stands on; its crest hides the horizon. */
    private fun hill(c: Canvas, s: Float) {
        val crest = MazeGarden.y(MazeGarden.ROWS + .75f)
        val r = 1.7f
        paint.shader = LinearGradient(0f, s * crest, 0f, s, 0xFFFFF6E6.toInt(), 0xFFFFDDC4.toInt(), Shader.TileMode.CLAMP)
        c.drawCircle(s * .5f, s * (crest + r), s * r, paint)
        paint.shader = null
    }

    /** Round trees on the far side of the hill, pale with distance. */
    private fun trees(c: Canvas, s: Float) {
        fun tree(across: Float, deep: Float, r: Float) {
            val x = s * MazeGarden.x(across, deep)
            val foot = s * MazeGarden.y(deep)
            val size = s * r * MazeGarden.near(deep)
            stroke.color = 0xFFE7C2B4.toInt()
            stroke.strokeWidth = size * .3f
            c.drawLine(x, foot, x, foot - size * 1.6f, stroke)
            paint.shader = LinearGradient(0f, foot - size * 3.2f, 0f, foot - size * 1.1f, 0xFFD3F3DC.toInt(), 0xFF9FDDC0.toInt(), Shader.TileMode.CLAMP)
            c.drawCircle(x, foot - size * 2.1f, size, paint)
            paint.shader = null
        }
        tree(-2.6f, MazeGarden.ROWS + .5f, .12f)
        tree(-1.25f, MazeGarden.ROWS + .7f, .085f)
        tree(2.75f, MazeGarden.ROWS + .55f, .1f)
    }

    /** The star's pole, painted with the maze so the far hedge hides its foot. */
    private fun pole(c: Canvas, s: Float) {
        stroke.color = 0xFFFFFBF2.toInt()
        stroke.strokeWidth = s * .014f
        c.drawLine(s * starX, s * MazeGarden.y(MazeGarden.STAR_Z), s * starX, s * starY, stroke)
    }

    private fun maze(c: Canvas, s: Float) {
        // every hedge's shadow lies on the ground, so they all go down first
        paint.color = 0x3D8A4A5C
        paint.maskFilter = BlurMaskFilter(s * .012f, BlurMaskFilter.Blur.NORMAL)
        for (h in MazeGarden.hedges) {
            slab(h, 0f, s, .05f, .12f)
            c.drawPath(path, paint)
        }
        paint.maskFilter = null
        // the same leaves and blossoms every time
        val dice = Random(7)
        for (h in MazeGarden.hedges) hedge(c, s, h, dice)
    }

    /** One hedge: rounded slices stacked from the ground up, darker at the foot, then its pale top, a few leaves and a blossom. */
    private fun hedge(c: Canvas, s: Float, h: MazeGarden.Hedge, dice: Random) {
        val deep = (h.z0 + h.z1) / 2f
        val size = MazeGarden.near(deep)
        val haze = (deep / MazeGarden.ROWS).coerceIn(0f, 1f) * .3f
        paint.pathEffect = CornerPathEffect(s * .034f * size)
        // a slice a pixel, so the front shades smoothly
        val slices = (s * (MazeGarden.y(h.z0) - MazeGarden.y(h.z0, MazeGarden.HEIGHT))).toInt().coerceAtLeast(4)
        for (i in 0..slices) {
            val u = i.toFloat() / slices
            slab(h, MazeGarden.HEIGHT * u, s)
            val front = mix(HEDGE_DARK, HEDGE_LIT, u * u * .85f + .15f)
            // the last few slices catch the light along the top edge
            paint.color = mix(if (u > .9f) mix(front, HEDGE_RIM, (u - .9f) * 10f) else front, HAZE, haze)
            c.drawPath(path, paint)
        }
        slab(h, MazeGarden.HEIGHT, s, inset = .035f)
        paint.color = mix(HEDGE_TOP, HAZE, haze)
        c.drawPath(path, paint)
        paint.pathEffect = null
        // leaves: little tilted ovals on the face towards us, some in shade and some in light
        val wide = h.x1 - h.x0
        repeat((wide * 4.2f).toInt()) {
            val x = h.x0 + .14f + dice.nextFloat() * (wide - .28f)
            val up = MazeGarden.HEIGHT * (.2f + dice.nextFloat() * .55f)
            val r = s * (.011f + dice.nextFloat() * .004f) * size
            val cx = s * MazeGarden.x(x, h.z0)
            val cy = s * MazeGarden.y(h.z0, up)
            paint.color = mix(if (dice.nextBoolean()) HEDGE_DEEP else HEDGE_RIM, HAZE, haze)
            paint.alpha = 120
            c.save()
            c.rotate(if (dice.nextBoolean()) 38f else -38f, cx, cy)
            box.set(cx - r, cy - r * .5f, cx + r, cy + r * .5f)
            c.drawOval(box, paint)
            c.restore()
        }
        paint.alpha = 255
        if (dice.nextInt(5) < 2) blossom(c, s, h, dice, size)
    }

    /** A flower lying on top of a hedge. */
    private fun blossom(c: Canvas, s: Float, h: MazeGarden.Hedge, dice: Random, size: Float) {
        val x = h.x0 + (h.x1 - h.x0) * (.3f + dice.nextFloat() * .4f)
        val z = h.z0 + (h.z1 - h.z0) * (.3f + dice.nextFloat() * .4f)
        flower(c, s * MazeGarden.x(x, z), s * MazeGarden.y(z, MazeGarden.HEIGHT), s * .0125f * size, PETALS[dice.nextInt(PETALS.size)])
    }

    /** Two flowers in the grass either side of the Friend's feet. */
    private fun posies(c: Canvas, s: Float) {
        for ((across, deep, petals) in listOf(Triple(-.66f, -.5f, PETALS[0]), Triple(.6f, -.6f, PETALS[1]))) {
            val x = s * MazeGarden.x(across, deep)
            val y = s * MazeGarden.y(deep)
            stroke.color = HEDGE_LIT
            stroke.strokeWidth = s * .008f
            for (lean in intArrayOf(-1, 1)) c.drawLine(x + lean * s * .014f, y + s * .004f, x + lean * s * .026f, y - s * .012f, stroke)
            c.drawLine(x, y + s * .004f, x, y - s * .02f, stroke)
            flower(c, x, y - s * .024f, s * .014f, petals)
        }
    }

    /** Five petals round a yellow middle, squashed as the camera sees it. */
    private fun flower(c: Canvas, cx: Float, cy: Float, r: Float, petals: Int) {
        paint.color = petals
        for (i in 0 until 5) {
            val a = i * 2f * PI.toFloat() / 5f - PI.toFloat() / 2f
            // seen from the side, so squashed
            c.drawCircle(cx + cos(a) * r, cy + sin(a) * r * .62f, r * .8f, paint)
        }
        paint.color = 0xFFFFD45C.toInt()
        c.drawCircle(cx, cy, r * .6f, paint)
    }

    /** The outline of a hedge's footprint lifted [up] cells, shifted [dx], [dz] cells along the ground. */
    private fun slab(h: MazeGarden.Hedge, up: Float, s: Float, dx: Float = 0f, dz: Float = 0f, inset: Float = 0f) {
        val x0 = h.x0 + dx + inset; val x1 = h.x1 + dx - inset
        val z0 = h.z0 - dz + inset; val z1 = h.z1 - dz - inset
        path.reset()
        path.moveTo(s * MazeGarden.x(x0, z0), s * MazeGarden.y(z0, up))
        path.lineTo(s * MazeGarden.x(x1, z0), s * MazeGarden.y(z0, up))
        path.lineTo(s * MazeGarden.x(x1, z1), s * MazeGarden.y(z1, up))
        path.lineTo(s * MazeGarden.x(x0, z1), s * MazeGarden.y(z1, up))
        path.close()
    }

    private fun mix(a: Int, b: Int, u: Float): Int {
        fun part(shift: Int) = ((a shr shift and 255) * (1f - u) + (b shr shift and 255) * u).toInt() shl shift
        return Color.BLACK or part(16) or part(8) or part(0)
    }

    private fun title(c: Canvas, s: Float, words: String, fontScale: Float) {
        text.typeface = type
        // grows a little with the system font size, but always inside the dial's width
        val grown = (1f + (fontScale - 1f) * .45f).coerceIn(.9f, 1.15f)
        text.textSize = s * .112f * grown
        val room = s * .66f
        val wide = text.measureText(words)
        if (wide > room) text.textSize *= room / wide
        val y = s * .245f
        text.shader = null
        // the colour's own ink, with a soft drop away from it
        val dark = com.bunnyos.Ground.dark
        text.color = if (dark) Color.BLACK else Color.WHITE
        text.alpha = if (dark) 70 else 150
        c.drawText(words, s * .5f + s * .003f, y + s * .007f, text)
        text.alpha = 255
        text.color = com.bunnyos.Ground.ink
        c.drawText(words, s * .5f, y, text)
    }

    // ---- what moves

    /** The smiling star on its pole, in a glow that swells and settles. */
    private fun star(c: Canvas, s: Float, t: Float) {
        val pulse = .5f + .5f * sin(t * 2.1f)
        val r = s * STAR
        c.save()
        c.translate(s * starX, s * starY + sin(t * 1.3f) * s * .004f)
        c.save()
        c.scale(1f + .18f * pulse, 1f + .18f * pulse)
        paint.color = Color.WHITE
        paint.shader = glow
        c.drawCircle(0f, 0f, s * GLOW, paint)
        c.restore()
        c.rotate(sin(t * .9f) * 7f)
        paint.shader = gold
        paint.pathEffect = rounded
        c.drawPath(starShape, paint)
        paint.shader = null
        paint.pathEffect = null
        // its little face
        paint.color = INK
        c.drawCircle(-r * .22f, -r * .02f, r * .085f, paint)
        c.drawCircle(r * .22f, -r * .02f, r * .085f, paint)
        stroke.color = INK
        stroke.strokeWidth = r * .09f
        box.set(-r * .17f, -r * .06f, r * .17f, r * .28f)
        c.drawArc(box, 25f, 130f, false, stroke)
        c.restore()
    }

    private const val STAR = .056f
    private const val GLOW = .105f
    private val starShape = Path()
    private var glow: Shader? = null
    private var gold: Shader? = null
    private var rounded: CornerPathEffect? = null

    /** The star's outline and colours about its own middle, made once per size. */
    private fun shapeStar(s: Float) {
        val r = s * STAR
        starShape.reset()
        for (i in 0 until 10) {
            val rr = if (i % 2 == 0) r else r * .58f
            val a = -PI.toFloat() / 2f + i * PI.toFloat() / 5f
            if (i == 0) starShape.moveTo(rr * cos(a), rr * sin(a)) else starShape.lineTo(rr * cos(a), rr * sin(a))
        }
        starShape.close()
        rounded = CornerPathEffect(r * .28f)
        gold = LinearGradient(0f, -r, 0f, r, 0xFFFFD94A.toInt(), 0xFFFFA01E.toInt(), Shader.TileMode.CLAMP)
        glow = RadialGradient(0f, 0f, s * GLOW, intArrayOf(0xFFFFFCE0.toInt(), 0xB3FFF2A6.toInt(), 0x00FFF2A6), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
    }

    private fun butterfly(c: Canvas, s: Float, x: Float, y: Float, t: Float) {
        val flap = .35f + .65f * abs(sin(t * 8f))
        val r = s * .03f
        c.save()
        c.translate(s * x, s * y + sin(t * 8f) * s * .003f)
        // it leans the way it is flying
        c.rotate(cos(t * MazeGarden.BUTTERFLY_PACE) * 16f)
        for (side in intArrayOf(-1, 1)) {
            paint.color = 0xFF7C72F2.toInt()
            box.set(0f, -r * 1.25f, r * 1.3f * flap, r * .15f)
            if (side < 0) box.set(-box.right, box.top, 0f, box.bottom)
            c.drawOval(box, paint)
            paint.color = 0xFFB3A6FF.toInt()
            box.set(0f, -r * .1f, r * .95f * flap, r * .9f)
            if (side < 0) box.set(-box.right, box.top, 0f, box.bottom)
            c.drawOval(box, paint)
        }
        stroke.color = INK
        stroke.strokeWidth = r * .26f
        c.drawLine(0f, -r * .55f, 0f, r * .55f, stroke)
        c.restore()
    }

    private fun friend(c: Canvas, s: Float, t: Float, shots: List<Bitmap>?, lookAt: Float) {
        val feetX = s * MazeGarden.x(MazeGarden.entryX, MazeGarden.FRIEND_Z)
        val feetY = s * MazeGarden.y(MazeGarden.FRIEND_Z)
        val w = s * FRIEND_W
        // a soft shadow where it stands
        paint.color = 0x4D8A4A5C
        box.set(feetX - w * .2f, feetY - s * .012f, feetX + w * .2f, feetY + s * .014f)
        c.drawOval(box, paint)
        val pics = shots ?: return
        // its head follows the butterfly from side to side
        val turn = ((lookAt - .5f) / .26f).coerceIn(-1f, 1f)
        val look = ((turn * .5f + .5f) * (LOOK_TURNS - 1)).roundToInt()
        val pic = pics[if (blinking(t)) look + LOOK_TURNS else look]
        val h = w * (1f + sin(t * 2.2f) * .008f)
        val top = feetY - h * FEET
        box.set(feetX - w / 2f, top, feetX + w / 2f, top + h)
        c.drawBitmap(pic, null, box, picture)
    }

    private fun blinking(t: Float) = t % 3.7f in 3.45f..3.58f
}
