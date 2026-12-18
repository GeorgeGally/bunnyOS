package com.bunnyos.music

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.CornerPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import com.bunnyos.face.ClockDial
import com.bunnyos.face.ClockPalette.DIAL
import com.bunnyos.face.ClockPalette.DIAL_LIT
import com.bunnyos.face.ClockPalette.DIAL_SHADE
import com.bunnyos.face.ClockPalette.INK
import com.bunnyos.face.ClockPalette.INK_LIT
import com.bunnyos.face.ClockPalette.ORANGE
import com.bunnyos.face.ClockPalette.ORANGE_LIT
import com.bunnyos.face.ClockPalette.ORANGE_SHADE
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** A critically-ish damped spring on one float. */
internal class Spring(var x: Float = 0f) {
    var v = 0f
    fun update(target: Float, dt: Float, k: Float = 170f, z: Float = 0.8f): Float {
        var rem = dt
        while (rem > 0f) {
            val st = min(rem, 1f / 240f)
            v += (k * (target - x) - 2f * z * sqrt(k) * v) * st
            x += v * st
            rem -= st
        }
        return x
    }
    fun snap(to: Float) { x = to; v = 0f }
    /** True once it has come to rest on [target]. */
    fun at(target: Float) = abs(x - target) < 0.002f && abs(v) < 0.02f
}

/**
 * The music page, drawn on one moulded cream plate (see docs/design/music-art-direction.md):
 * a turning record, fat rounded title and artist, an inflated orange play button between cream
 * previous/next buttons, and a solid orange progress ring just inside the edge of the full-bleed plate.
 * While a song plays the record sounds: the system colour blooms on the plate under it and slow rings go out.
 * The crown scrolls a wheel of the songs; tapping the record reveals the volume arc.
 */
class MusicScene {
    /** Volume, 0..1, and a setter; provided by [MusicWorld] (system media volume). */
    var readVolume: () -> Float = { 0.5f }
    var writeVolume: (Float) -> Unit = {}
    /** The Friend in headphones at each volume step, quietest first, to stand under the volume arc; null until drawn. */
    var volumeFriend: List<Bitmap>? = null
    var haptic: (strong: Boolean) -> Unit = {}

    // ---- state the input changes
    private var queueOpen = false
    /** Song of the queue the wheel is on. */
    internal var cursor = 0
        private set
    /** The queue and the playing song at the last [update], to keep the wheel on its song when either changes. */
    private var queueWas: List<Track> = emptyList()
    private var playingWas: String? = null
    private var volumeOpen = false
    private var idle = 0f
    private var pressed = NONE
    private var lastAction = 1

    // ---- springs and clocks
    private val qp = Spring()
    private val cur = Spring()
    private val vp = Spring()
    private val vol = Spring(0.5f)
    private val squish = Spring()
    private val sidePress = Spring()
    private val discPress = Spring()
    private val slide = Spring()
    private val bounce = Spring()
    private val arm = Spring()
    private var t = 0f
    private var angle = 0f
    private var spin = 0f
    private var titleAge = 0f
    private var leaving: Track? = null
    private var shownId: String? = null
    private var stateNow = MusicState()
    private var progress = Spring()
    private var noteShown = ""
    private var noteWas = ""
    /** How much the record is sounding, 0 (stopped, or the arm is up) to 1; it rises and falls with the record's turning. */
    private var live = 0f
    /** Where the rings going out from the record are, in turns; it only moves while the record sounds. */
    private var wave = 0f
    /**
     * True once a paused song has settled and nothing on the page is moving: the page is then not drawn
     * again until something changes. See [com.bunnyos.face.rememberFrames].
     */
    var still = false
        private set

    // ---- paints
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
    private val artPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val oval = RectF()
    private val path = Path()
    private val m = Matrix()
    private val dial = ClockDial()
    private var sized = -1f
    private var blur: BlurMaskFilter? = null
    private var softBlur: BlurMaskFilter? = null
    private var corner: CornerPathEffect? = null
    private var plateShader: Shader? = null
    private var rimShader: Shader? = null
    private var glowShader: Shader? = null
    private var glowColor = 0
    private val artShaders = HashMap<Bitmap, BitmapShader>()

    /** Which source is showing, and the name of the one the switch text leads to; set by [MusicWorld]. */
    var mode = MusicMode.DEMO
    var nextLabel = ""
    var onSwitch: () -> Unit = {}
    /** The calm line at the top: songs arriving from a parent, or how many came; empty when there is none. Set by [MusicWorld]. */
    var note: () -> String = { "" }
    var onNote: () -> Unit = {}

    val isQueueOpen get() = queueOpen
    val isVolumeOpen get() = volumeOpen

    // ------------------------------------------------------------------ input

    /**
     * Crown detent or vertical swipe. The first one, either way, opens the wheel on the song that is
     * playing; then +1 goes down the songs and -1 up. Past either end comes the now-playing view again.
     * Silent: a buzz for every song on the way to one is too much.
     */
    fun scroll(dir: Int, state: MusicState) {
        idle = 0f
        if (volumeOpen) volumeOpen = false
        val rows = rows(state)
        if (rows <= 1) return
        if (!queueOpen) {
            queueOpen = true
            cursor = state.playingIndex().coerceAtLeast(0)
            cur.snap(cursor.toFloat())
            return
        }
        val next = cursor + dir
        if (next in 0 until rows) cursor = next else queueOpen = false
    }

    private fun rows(state: MusicState) = if (state.track == null || state.status != SourceStatus.READY) 0 else state.queue.size

    /** The now-playing view and the songs, as one looping vertical stack. */
    fun vertical(state: MusicState): com.bunnyos.pages.Vertical? {
        val rows = rows(state)
        if (rows <= 1) return null
        return com.bunnyos.pages.Vertical(rows + 1, if (queueOpen) cursor + 1 else 0)
    }

    /** Finger down: which part is under it (for the squishy press). Silent, since it may be the start of a swipe. */
    fun down(x: Float, y: Float, size: Float): Int {
        idle = 0f
        pressed = hit(x, y, size)
        return pressed
    }

    fun cancel() { pressed = NONE }

    /** A completed tap. */
    fun tap(x: Float, y: Float, size: Float, source: MusicSource, context: android.content.Context) {
        val target = hit(x, y, size)
        pressed = NONE
        idle = 0f
        val s = source.state
        when (target) {
            PLAY -> { source.playPause(); haptic(true) }
            PREV -> if (s.canPrevious) { lastAction = -1; source.previous(); haptic(false) }
            NEXT -> if (s.canNext) { lastAction = 1; source.next(); haptic(false) }
            DISC -> { volumeOpen = true; vol.snap(readVolume()); haptic(false) }
            PILL -> { source.openMusic(context); haptic(true) }
            SWITCH -> { onSwitch(); haptic(true) }
            NOTE -> { onNote(); haptic(false) }
            VOLUME -> setVolumeAt(x, y, size)
            VOLUME_CLOSE -> volumeOpen = false
            ROW -> {
                val row = rowAt(y, size)
                if (row !in s.queue.indices) return
                if (row != cursor) { cursor = row; return }
                queueOpen = false
                val playing = s.playingIndex()
                if (row != playing) {
                    lastAction = if (row < playing) -1 else 1
                    source.playQueueItem(row)
                    haptic(false)
                } else if (!s.playing) { source.playPause(); haptic(false) } // the song already playing just carries on
            }
        }
    }

    /** Debug staging: open or close the volume arc and keep it open. */
    fun debugVolume(open: Boolean) { volumeOpen = open; idle = -1e6f; if (open) vol.snap(readVolume()) }

    /** Debug staging: open the wheel on a song and keep it open. */
    fun debugQueue(row: Int) {
        queueOpen = row > 0; cursor = row.coerceAtLeast(0); idle = -1e6f
        cur.snap(cursor.toFloat()); qp.snap(if (queueOpen) 1f else 0f)
    }

    /** Dragging round the volume arc. */
    fun drag(x: Float, y: Float, size: Float) { idle = 0f; setVolumeAt(x, y, size) }

    private fun setVolumeAt(x: Float, y: Float, size: Float) {
        val c = size / 2f
        var deg = Math.toDegrees(atan2((y - c).toDouble(), (x - c).toDouble())).toFloat()
        if (deg < 0f) deg += 360f
        var rel = (deg - VOL_START + 360f) % 360f
        if (rel > VOL_SWEEP) rel = if (rel > VOL_SWEEP + (360f - VOL_SWEEP) / 2f) 0f else VOL_SWEEP
        val f = rel / VOL_SWEEP
        val before = (vol.x * 10).roundToInt()
        vol.snap(f)
        writeVolume(f)
        if ((f * 10).roundToInt() != before) haptic(false)
    }

    private fun hit(x: Float, y: Float, size: Float): Int {
        val r = size / 2f
        val c = size / 2f
        val s = stateNow
        if (volumeOpen) {
            val d = hypot(x - c, y - c)
            return if (d > r * 0.48f && d < r * 0.86f) VOLUME else VOLUME_CLOSE
        }
        if (queueOpen) return ROW
        if (noteShown.isNotEmpty() && abs(y - (c + r * NOTE_Y)) < r * 0.1f && abs(x - c) < r * 0.45f) return NOTE
        if (s.status != SourceStatus.READY || s.track == null) {
            return when {
                s.status != SourceStatus.NO_FILES && abs(y - (c + r * PILL_Y)) < r * 0.2f && abs(x - c) < r * 0.5f -> PILL
                abs(y - (c + r * SWITCH_Y)) < r * 0.1f && abs(x - c) < r * 0.42f -> SWITCH
                else -> NONE
            }
        }
        fun near(px: Float, py: Float, rad: Float) = hypot(x - px, y - py) < rad
        return when {
            near(c, c + r * ROW_Y, r * 0.22f) -> PLAY
            near(c - r * SIDE_X, c + r * ROW_Y, r * 0.17f) -> PREV
            near(c + r * SIDE_X, c + r * ROW_Y, r * 0.17f) -> NEXT
            near(c, c + r * DISC_Y, r * (DISC_R + 0.05f)) -> DISC
            else -> NONE
        }
    }

    private fun rowAt(y: Float, size: Float): Int {
        val r = size / 2f
        val c = size / 2f
        return (cur.x + (y - c) / (r * ROW_GAP)).roundToInt()
    }

    /** Songs came, went or moved: the wheel stays on the song it was on, or goes with the playing one when that changes. */
    private fun follow(s: MusicState) {
        val playing = s.playingIndex()
        val playingId = s.queue.getOrNull(playing)?.id
        val here = queueWas.getOrNull(cursor)?.id
        val to = if (here != null && here == playingWas && playingId != null) playing
            else if (here != null && s.queue.getOrNull(cursor)?.id != here) s.queue.indexOfFirst { it.id == here }
            else cursor
        if (to >= 0 && to != cursor) {
            // the same song in a new place does not roll the wheel
            if (s.queue[to].id == here) cur.snap(cur.x + to - cursor)
            cursor = to
        }
        queueWas = s.queue
        playingWas = playingId
    }

    // ------------------------------------------------------------------ time

    fun update(dt: Float, s: MusicState) {
        val was = stateNow
        stateNow = s
        t += dt
        idle += dt
        // a paused song lets a long title finish its trip, then holds it at its start
        val r = sized / 2f
        val titleRests = !s.playing && s.track != null && r > 0f && MusicType.glideResting(s.track.title, r * TITLE_SIZE, r * TITLE_W, titleAge)
        if (!titleRests) titleAge += dt
        if (volumeOpen && idle > 3f && pressed == NONE) volumeOpen = false
        if (queueOpen && idle > 8f) queueOpen = false
        if (queueOpen) follow(s) else { queueWas = s.queue; playingWas = s.queue.getOrNull(s.playingIndex())?.id }
        val rows = s.queue.size
        if (cursor >= rows) cursor = max(0, rows - 1)
        if (queueOpen && rows <= 1) queueOpen = false
        // nothing playing: the wheel and the volume arc have nothing to belong to
        if (s.track == null || s.status != SourceStatus.READY) { queueOpen = false; volumeOpen = false }

        val id = s.track?.id
        if (id != shownId) {
            if (shownId != null && id != null) {
                slide.snap(lastAction.toFloat())
                titleAge = 0f
            } else slide.snap(0f)
            leaving = if (shownId != null) lastTrack else null
            shownId = id
            lastTrack = s.track
            progress.snap(s.progress())
        }
        if (s.track != null && s.track.title != lastTrack?.title) titleAge = 0f
        lastTrack = s.track ?: lastTrack

        qp.update(if (queueOpen) 1f else 0f, dt, 140f, 0.86f)
        cur.update(cursor.toFloat(), dt, 190f, 0.78f)
        vp.update(if (volumeOpen) 1f else 0f, dt, 220f, 0.8f)
        if (!volumeOpen || pressed != VOLUME) vol.update(readVolumeCached(dt), dt, 120f, 0.9f)
        squish.update(if (pressed == PLAY) 1f else 0f, dt, 900f, 0.32f)
        sidePress.update(if (pressed == PREV || pressed == NEXT) 1f else 0f, dt, 900f, 0.36f)
        discPress.update(if (pressed == DISC || pressed == PILL) 1f else 0f, dt, 700f, 0.4f)
        slide.update(0f, dt, 120f, 0.9f)
        bounce.update(0f, dt, 300f, 0.5f)
        // the arm lifts while records swap and drops back onto the new one
        arm.update(if (s.playing && abs(slide.x) < 0.12f) 1f else 0f, dt, if (abs(slide.x) > 0.12f) 160f else 40f, 0.75f)
        val p = s.progress()
        progress.update(p, dt, 60f, 1f)
        if (abs(p - progress.x) > 0.2f) progress.snap(p)
        val targetSpin = if (s.playing) 60f else 0f
        spin += (targetSpin - spin) * (1f - exp(-dt * if (s.playing) 1.6f else 2.4f))
        if (!s.playing && spin < 0.02f) spin = 0f
        angle = (angle + spin * dt) % 360f
        live = (spin / 60f).coerceIn(0f, 1f) * arm.x.coerceIn(0f, 1f)
        if (live > 0f) wave = (wave + dt * WAVE_TURNS) % 1f

        val noteNow = note()
        val same = was.track == s.track && was.playing == s.playing && was.status == s.status &&
            was.canPrevious == s.canPrevious && was.canNext == s.canNext && noteNow == noteWas
        noteWas = noteNow
        still = same && titleRests && s.status == SourceStatus.READY && spin == 0f &&
            !queueOpen && !volumeOpen && pressed == NONE &&
            qp.at(0f) && vp.at(0f) && squish.at(0f) && sidePress.at(0f) && discPress.at(0f) &&
            slide.at(0f) && bounce.at(0f) && arm.at(0f) && progress.at(p)
    }

    private var lastTrack: Track? = null
    private var volAge = 1f
    private var volCache = 0.5f
    private fun readVolumeCached(dt: Float): Float {
        volAge += dt
        if (volAge > 0.4f) { volAge = 0f; volCache = readVolume() }
        return volCache
    }

    // ------------------------------------------------------------------ drawing

    private fun ensure(size: Float) {
        if (sized == size) return
        sized = size
        val r = size / 2f
        val c = size / 2f
        val plate = r * PLATE
        plateShader = RadialGradient(c - r * 0.32f, c - r * 0.42f, r * 1.45f, intArrayOf(DIAL_LIT, DIAL, DIAL_SHADE), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        rimShader = RadialGradient(c, c, plate, intArrayOf(0x00000000, 0x00000000, 0x331E1B19), floatArrayOf(0f, 0.88f, 1f), Shader.TileMode.CLAMP)
        blur = BlurMaskFilter(r * 0.035f, BlurMaskFilter.Blur.NORMAL)
        softBlur = BlurMaskFilter(r * 0.016f, BlurMaskFilter.Blur.NORMAL)
        corner = CornerPathEffect(r * 0.03f)
    }

    fun draw(canvas: Canvas, size: Float) {
        ensure(size)
        val r = size / 2f
        val c = size / 2f
        val s = stateNow
        drawPlate(canvas, r, c, s)

        canvas.save()
        path.reset(); path.addCircle(c, c, r * PLATE, Path.Direction.CW)
        canvas.clipPath(path)
        val q = qp.x
        val v = vp.x
        val ready = s.status == SourceStatus.READY && s.track != null
        // now-playing clears out in the first half of the move, the wheel arrives in the second
        val qq = q.coerceIn(0f, 1f)
        val main = ((1f - qq * 1.8f).coerceIn(0f, 1f)) * (1f - v.coerceIn(0f, 1f))
        canvas.save()
        canvas.translate(0f, -q * r * 1.35f + bounce.x * r * 0.01f)
        if (ready) drawNowPlaying(canvas, r, c, s, main, (1f - v).coerceIn(0f, 1f))
        else drawIdle(canvas, r, c, s, 1f - v.coerceIn(0f, 1f))
        canvas.restore()
        noteShown = if (q < 0.01f && v < 0.01f) note() else ""
        if (noteShown.isNotEmpty()) MusicType.draw(canvas, noteShown, c, c + r * NOTE_Y, r * 0.08f, MusicType.Tone.SOFT, main, r * 1.0f)
        if (q > 0.01f) drawQueue(canvas, r, c, s, q)
        if (v > 0.01f) drawVolume(canvas, size, r, c, v)
        canvas.restore()
    }

    private fun polarX(c: Float, rad: Float, deg: Float) = c + rad * sin(Math.toRadians(deg.toDouble())).toFloat()
    private fun polarY(c: Float, rad: Float, deg: Float) = c - rad * cos(Math.toRadians(deg.toDouble())).toFloat()

    /** The cream plate, full-bleed like the clock, and the progress ring just inside its edge. */
    private fun drawPlate(canvas: Canvas, r: Float, c: Float, s: MusicState) {
        canvas.drawColor(Color.BLACK)
        fill.reset(); fill.isAntiAlias = true
        fill.shader = plateShader
        canvas.drawCircle(c, c, r, fill)
        fill.shader = rimShader
        canvas.drawCircle(c, c, r, fill)
        fill.shader = null
        // a soft gloss on the top-left shoulder of the dome
        stroke.reset(); stroke.isAntiAlias = true; stroke.style = Paint.Style.STROKE; stroke.strokeCap = Paint.Cap.ROUND
        stroke.color = Color.WHITE; stroke.alpha = 150; stroke.strokeWidth = r * 0.012f
        val gi = r - r * 0.035f
        oval.set(c - gi, c - gi, c + gi, c + gi)
        canvas.drawArc(oval, 198f, 56f, false, stroke)
        stroke.alpha = 255

        // progress: a solid orange band from the bottom round, leaving a gap for the page dots
        // the volume arc takes over while it is open, so the two never stack
        val ringA = (1f - vp.x).coerceIn(0f, 1f)
        if (s.status == SourceStatus.READY && s.track != null && ringA > 0.01f) {
            val rr = r * RING_R
            val w = r * 0.052f
            oval.set(c - rr, c - rr, c + rr, c + rr)
            stroke.color = INK; stroke.alpha = (16 * ringA).toInt(); stroke.strokeWidth = w
            canvas.drawArc(oval, RING_START, RING_SWEEP, false, stroke)
            stroke.alpha = 255
            val sweep = RING_SWEEP * progress.x.coerceIn(0f, 1f)
            if (sweep > 0.3f) {
                shade.reset(); shade.isAntiAlias = true; shade.style = Paint.Style.STROKE; shade.strokeCap = Paint.Cap.ROUND
                shade.maskFilter = softBlur; shade.color = Color.BLACK; shade.alpha = (115 * ringA).toInt(); shade.strokeWidth = w
                canvas.save(); canvas.translate(r * 0.008f, r * 0.016f); canvas.drawArc(oval, RING_START, sweep, false, shade); canvas.restore()
                shade.maskFilter = null
                shade.color = ORANGE; shade.alpha = (255 * ringA).toInt()
                canvas.drawArc(oval, RING_START, sweep, false, shade)
                shade.color = ORANGE_LIT; shade.alpha = (204 * ringA).toInt(); shade.strokeWidth = w * 0.3f
                val ri = rr - w * 0.18f
                oval.set(c - ri, c - ri, c + ri, c + ri)
                canvas.drawArc(oval, RING_START, sweep, false, shade)
                // a bead of light on the band's leading end
                val head = Math.toRadians((RING_START + sweep).toDouble())
                val bead = (sweep / 8f).coerceIn(0f, 1f)
                shade.style = Paint.Style.FILL
                shade.color = Color.WHITE; shade.alpha = (225 * ringA * bead).toInt()
                canvas.drawCircle(c + rr * cos(head).toFloat() - w * 0.08f, c + rr * sin(head).toFloat() - w * 0.12f, w * 0.17f, shade)
                shade.alpha = 255
            }
        }
    }

    // ---- now playing

    private fun drawNowPlaying(canvas: Canvas, r: Float, c: Float, s: MusicState, a: Float, discAlpha: Float) {
        val track = s.track ?: return
        val sl = slide.x
        val w = r * 1.9f
        val bob = sin(t * Math.PI.toFloat()) * r * 0.012f * (spin / 60f)
        val dy = c + r * DISC_Y + bob
        val press = discPress.x
        val dr = r * DISC_R * (1f - 0.05f * press)
        val old = leaving
        if (old != null && abs(sl) > 0.01f) {
            val ox = c + (sl - lastAction) * w
            drawDisc(canvas, r, ox, dy, dr, old.art, angle, discAlpha * a.coerceAtLeast(0f), sleepy = false)
            drawTitles(canvas, r, ox, c, old, a)
        }
        val nx = c + sl * w
        drawSound(canvas, r, nx, c + r * DISC_Y, r * DISC_R, discAlpha * a.coerceIn(0f, 1f))
        drawDisc(canvas, r, nx, dy, dr, track.art, angle, discAlpha * a.coerceIn(0f, 1f), sleepy = false)
        drawArm(canvas, r, c, c + r * DISC_Y, arm.x, discAlpha * a.coerceIn(0f, 1f))
        drawTitles(canvas, r, nx, c, track, a)
        drawTransport(canvas, r, c, s, a)
    }

    /**
     * The record sounding: a soft bloom of the system colour on the plate under it, breathing with the
     * record's bob, and slow rings going out from it like a speaker's. Nothing is drawn once it stops.
     */
    private fun drawSound(canvas: Canvas, r: Float, cx: Float, cy: Float, dr: Float, alpha: Float) {
        val lv = live * alpha.coerceIn(0f, 1f)
        if (lv < 0.01f) return
        // a pale system colour would not show on the cream plate: its shade does
        val color = if (com.bunnyos.Accent.onBase == Color.WHITE) ORANGE else ORANGE_SHADE
        if (glowShader == null || glowColor != color) {
            glowColor = color
            val rgb = color and 0xFFFFFF
            glowShader = RadialGradient(0f, 0f, 1f, intArrayOf(rgb or (0x66 shl 24), rgb or (0x66 shl 24), rgb or (0x22 shl 24), rgb),
                floatArrayOf(0f, 1f / GLOW_R, 0.5f + 0.5f / GLOW_R, 1f), Shader.TileMode.CLAMP)
        }
        val glow = dr * GLOW_R
        m.reset(); m.setScale(glow, glow); m.postTranslate(cx, cy)
        glowShader?.setLocalMatrix(m)
        fill.reset(); fill.isAntiAlias = true
        fill.shader = glowShader
        fill.alpha = (255 * lv * (0.8f + 0.2f * sin(t * Math.PI.toFloat()))).toInt()
        canvas.drawCircle(cx, cy, glow, fill)
        fill.shader = null; fill.alpha = 255

        stroke.reset(); stroke.isAntiAlias = true; stroke.style = Paint.Style.STROKE
        for (k in 0 until WAVES) {
            val p = (wave + k.toFloat() / WAVES) % 1f
            // out fast, then slowing, fading as it goes
            val rad = dr * (1.03f + (WAVE_R - 1.03f) * (1f - (1f - p) * (1f - p)))
            val fade = (p * 5f).coerceAtMost(1f) * (1f - p) * (1f - p) * lv
            stroke.color = color; stroke.alpha = (150 * fade).toInt(); stroke.strokeWidth = r * 0.02f * (1f - 0.45f * p)
            canvas.drawCircle(cx, cy, rad, stroke)
        }
        stroke.alpha = 255
    }

    /**
     * The tonearm: a charcoal arm on a cream pivot at the record's top right with an orange
     * head. It swings onto the record when the song plays and lifts off when it pauses.
     * `on` is 0 (resting off the record) to 1 (playing).
     */
    private fun drawArm(canvas: Canvas, r: Float, c: Float, discY: Float, on: Float, alpha: Float) {
        val ai = (alpha.coerceIn(0f, 1f) * 255).toInt()
        if (ai < 3) return
        val px = c + r * 0.42f
        val py = discY - r * 0.25f
        val len = r * 0.42f
        // angle measured from straight down, clockwise positive = towards the record (left)
        val deg = 6f + 26f * on
        val lift = (1f - on) * r * 0.012f
        canvas.save()
        canvas.translate(px, py)
        // shadow
        fill.reset(); fill.isAntiAlias = true
        fill.maskFilter = softBlur; fill.color = Color.BLACK; fill.alpha = (ai * 0.3f).toInt()
        canvas.save(); canvas.translate(r * 0.012f + lift, r * 0.03f + lift * 2f); canvas.rotate(deg); armShape(canvas, r, len, fill, shadowOnly = true); canvas.restore()
        fill.maskFilter = null
        canvas.save(); canvas.translate(0f, -lift); canvas.rotate(deg)
        armShape(canvas, r, len, fill, shadowOnly = false, a = ai)
        canvas.restore()
        // pivot base on top
        fill.shader = RadialGradient(-r * 0.03f, -r * 0.035f, r * 0.13f, DIAL_LIT, DIAL_SHADE, Shader.TileMode.CLAMP)
        fill.alpha = ai
        canvas.drawCircle(0f, 0f, r * 0.068f, fill)
        fill.shader = null
        stroke.color = INK; stroke.alpha = (ai * 0.16f).toInt(); stroke.strokeWidth = r * 0.007f; stroke.maskFilter = null
        canvas.drawCircle(0f, 0f, r * 0.068f, stroke)
        fill.color = INK; fill.alpha = ai
        canvas.drawCircle(0f, 0f, r * 0.022f, fill)
        canvas.restore()
        fill.alpha = 255; stroke.alpha = 255
    }

    private fun armShape(canvas: Canvas, r: Float, len: Float, p: Paint, shadowOnly: Boolean, a: Int = 255) {
        val w = r * 0.042f
        if (!shadowOnly) { p.shader = android.graphics.LinearGradient(-w, 0f, w, 0f, INK_LIT, INK, Shader.TileMode.CLAMP); p.alpha = a }
        oval.set(-w / 2f, 0f, w / 2f, len)
        canvas.drawRoundRect(oval, w / 2f, w / 2f, p)
        // counterweight behind the pivot
        oval.set(-w * 1.05f, -w * 3.1f, w * 1.05f, -w * 0.6f)
        canvas.drawRoundRect(oval, w * 0.7f, w * 0.7f, p)
        // the head, angled a little like a real cartridge
        canvas.save()
        canvas.translate(0f, len)
        canvas.rotate(18f)
        if (!shadowOnly) { p.shader = RadialGradient(-w * 0.5f, -w * 0.4f, w * 3f, ORANGE_LIT, ORANGE_SHADE, Shader.TileMode.CLAMP); p.alpha = a }
        oval.set(-w * 0.95f, -w * 0.4f, w * 0.95f, w * 1.7f)
        canvas.drawRoundRect(oval, w * 0.5f, w * 0.5f, p)
        canvas.restore()
        p.shader = null
    }

    private fun drawTitles(canvas: Canvas, r: Float, cx: Float, c: Float, track: Track, a: Float) {
        MusicType.draw(canvas, track.title, cx, c + r * TITLE_Y, r * TITLE_SIZE, MusicType.Tone.INK, a, r * TITLE_W, titleAge)
        MusicType.draw(canvas, track.artist, cx, c + r * ARTIST_Y, r * 0.095f, MusicType.Tone.SOFT, a, r * 1.2f)
    }

    private fun drawTransport(canvas: Canvas, r: Float, c: Float, s: MusicState, a: Float) {
        val y = c + r * ROW_Y
        val side = sidePress.x
        button(canvas, r, c - r * SIDE_X, y, r * SIDE_R, false, ICON_PREV, a * (if (s.canPrevious) 1f else 0.35f), if (pressed == PREV) side else 0f)
        button(canvas, r, c + r * SIDE_X, y, r * SIDE_R, false, ICON_NEXT, a * (if (s.canNext) 1f else 0.35f), if (pressed == NEXT) side else 0f)
        button(canvas, r, c, y, r * PLAY_R, true, if (s.playing) ICON_PAUSE else ICON_PLAY, a, squish.x)
    }

    /** A moulded round button that squashes when pressed and puffs back on a spring. */
    private fun button(canvas: Canvas, r: Float, cx: Float, cy: Float, radius: Float, primary: Boolean, icon: Int, alpha: Float, press: Float) {
        val ai = (alpha.coerceIn(0f, 1f) * 255).toInt()
        if (ai < 3) return
        val sx = 1f + 0.05f * press
        val sy = 1f - 0.09f * press
        val sink = press * radius * 0.07f
        canvas.save()
        canvas.translate(cx, cy + sink)
        // soft shadow, tightening as it presses into the plate
        fill.reset(); fill.isAntiAlias = true
        fill.maskFilter = blur; fill.color = Color.BLACK; fill.alpha = (ai * (0.32f - 0.14f * press.coerceIn(0f, 1f))).toInt()
        canvas.drawOval(-radius * sx + r * 0.012f, -radius * sy + r * 0.035f * (1f - 0.6f * press), radius * sx + r * 0.012f, radius * sy + r * 0.035f * (1f - 0.6f * press), fill)
        // the play button glows in its own colour while the song sounds
        if (primary && live > 0.01f) {
            fill.color = ORANGE; fill.alpha = (ai * 0.5f * live).toInt()
            canvas.drawCircle(0f, r * 0.022f, radius * 1.1f, fill)
        }
        fill.maskFilter = null
        canvas.scale(sx, sy)
        val lit = if (primary) ORANGE_LIT else DIAL_LIT
        val dark = if (primary) ORANGE_SHADE else DIAL_SHADE
        fill.shader = RadialGradient(-radius * 0.38f, -radius * 0.5f, radius * 1.75f, intArrayOf(lit, if (primary) ORANGE else DIAL, dark), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        fill.alpha = ai
        canvas.drawCircle(0f, 0f, radius, fill)
        fill.shader = null
        // gloss on the upper-left shoulder
        stroke.shader = null; stroke.maskFilter = softBlur; stroke.color = Color.WHITE; stroke.alpha = (ai * (if (primary) 0.6f else 0.8f)).toInt()
        stroke.strokeWidth = radius * 0.09f
        oval.set(-radius * 0.74f, -radius * 0.74f, radius * 0.74f, radius * 0.74f)
        canvas.drawArc(oval, 196f, 64f, false, stroke)
        stroke.maskFilter = null
        stroke.color = INK; stroke.alpha = (ai * 0.14f).toInt(); stroke.strokeWidth = r * 0.008f
        canvas.drawCircle(0f, 0f, radius, stroke)
        val ic = if (primary) com.bunnyos.Accent.onBase else INK
        drawIcon(canvas, icon, radius * (if (primary) 0.4f else 0.46f), ic, ai, primary)
        canvas.restore()
        stroke.alpha = 255; fill.alpha = 255
    }

    private fun drawIcon(canvas: Canvas, which: Int, s: Float, color: Int, a: Int, primary: Boolean) {
        // a faint debossed shadow under the icon so it reads as moulded in
        for (pass in 0..1) {
            fill.reset(); fill.isAntiAlias = true; fill.pathEffect = corner
            if (pass == 0) { fill.color = if (primary) ORANGE_SHADE else DIAL_SHADE; fill.alpha = (a * 0.9f).toInt() } else { fill.color = color; fill.alpha = a }
            canvas.save()
            if (pass == 0) canvas.translate(s * 0.05f, s * 0.1f)
            path.reset()
            when (which) {
                ICON_PLAY -> {
                    path.moveTo(-s * 0.62f, -s * 0.95f); path.lineTo(s * 1.0f, 0f); path.lineTo(-s * 0.62f, s * 0.95f); path.close()
                    canvas.translate(s * 0.08f, 0f)
                    canvas.drawPath(path, fill)
                }
                ICON_PAUSE -> {
                    oval.set(-s * 0.72f, -s * 0.85f, -s * 0.16f, s * 0.85f); canvas.drawRoundRect(oval, s * 0.24f, s * 0.24f, fill)
                    oval.set(s * 0.16f, -s * 0.85f, s * 0.72f, s * 0.85f); canvas.drawRoundRect(oval, s * 0.24f, s * 0.24f, fill)
                }
                ICON_NEXT, ICON_PREV -> {
                    if (which == ICON_PREV) canvas.scale(-1f, 1f)
                    path.moveTo(-s * 0.78f, -s * 0.72f); path.lineTo(s * 0.42f, 0f); path.lineTo(-s * 0.78f, s * 0.72f); path.close()
                    canvas.drawPath(path, fill)
                    oval.set(s * 0.42f, -s * 0.72f, s * 0.78f, s * 0.72f); canvas.drawRoundRect(oval, s * 0.18f, s * 0.18f, fill)
                }
            }
            canvas.restore()
        }
        fill.pathEffect = null
    }

    /**
     * A record: the cover printed on a picture disc with a cream centre label, or, with no
     * cover, a charcoal record with an orange label and a little face. Light sheen stays put
     * while the record turns underneath it.
     */
    private fun drawDisc(canvas: Canvas, r: Float, cx: Float, cy: Float, dr: Float, art: Bitmap?, deg: Float, alpha: Float, sleepy: Boolean) {
        val a = (alpha.coerceIn(0f, 1f) * 255).toInt()
        if (a < 3) return
        // shadow on the plate
        fill.reset(); fill.isAntiAlias = true
        fill.maskFilter = blur; fill.color = Color.BLACK; fill.alpha = (a * 0.34f).toInt()
        canvas.drawCircle(cx + r * 0.014f, cy + r * 0.04f, dr * 0.98f, fill)
        fill.maskFilter = null
        canvas.save()
        canvas.rotate(deg, cx, cy)
        if (art != null) {
            val sh = artShaders.getOrPut(art) { BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
            val sc = dr * 1.8f / min(art.width, art.height)
            m.reset(); m.setScale(sc, sc); m.postTranslate(cx - art.width * sc / 2f, cy - art.height * sc / 2f)
            sh.setLocalMatrix(m)
            fill.color = INK; fill.alpha = a
            canvas.drawCircle(cx, cy, dr, fill)
            artPaint.shader = sh; artPaint.alpha = a
            canvas.drawCircle(cx, cy, dr * 0.9f, artPaint)
            artPaint.shader = null
        } else {
            fill.shader = RadialGradient(cx - dr * 0.3f, cy - dr * 0.4f, dr * 1.6f, INK_LIT, INK, Shader.TileMode.CLAMP)
            fill.alpha = a
            canvas.drawCircle(cx, cy, dr, fill)
            fill.shader = null
        }
        // grooves
        stroke.shader = null; stroke.maskFilter = null
        stroke.strokeWidth = r * 0.004f
        var k = 0
        var gr = dr * 0.5f
        while (gr < dr * 0.95f) {
            stroke.color = if (art != null) Color.BLACK else Color.WHITE
            stroke.alpha = (a * (if (art != null) 0.08f else 0.06f) * (if (k % 2 == 0) 1f else 0.5f)).toInt()
            canvas.drawCircle(cx, cy, gr, stroke)
            gr += dr * 0.055f; k++
        }
        // label
        if (art != null) {
            val lr = dr * 0.3f
            fill.shader = RadialGradient(cx - lr * 0.4f, cy - lr * 0.5f, lr * 1.8f, DIAL_LIT, DIAL_SHADE, Shader.TileMode.CLAMP)
            fill.alpha = a
            canvas.drawCircle(cx, cy, lr, fill)
            fill.shader = null
            stroke.color = INK; stroke.alpha = (a * 0.12f).toInt(); stroke.strokeWidth = r * 0.006f
            canvas.drawCircle(cx, cy, lr, stroke)
        } else {
            val lr = dr * 0.46f
            fill.shader = RadialGradient(cx - lr * 0.4f, cy - lr * 0.5f, lr * 1.8f, ORANGE_LIT, ORANGE_SHADE, Shader.TileMode.CLAMP)
            fill.alpha = a
            canvas.drawCircle(cx, cy, lr, fill)
            fill.shader = null
            // little face on the label
            fill.color = INK; fill.alpha = a
            val ey = cy - lr * 0.12f
            if (sleepy) {
                stroke.color = INK; stroke.alpha = a; stroke.strokeWidth = lr * 0.1f
                oval.set(cx - lr * 0.5f, ey - lr * 0.14f, cx - lr * 0.18f, ey + lr * 0.14f); canvas.drawArc(oval, 20f, 140f, false, stroke)
                oval.set(cx + lr * 0.18f, ey - lr * 0.14f, cx + lr * 0.5f, ey + lr * 0.14f); canvas.drawArc(oval, 20f, 140f, false, stroke)
            } else {
                canvas.drawCircle(cx - lr * 0.34f, ey, lr * 0.1f, fill)
                canvas.drawCircle(cx + lr * 0.34f, ey, lr * 0.1f, fill)
            }
            stroke.color = INK; stroke.alpha = a; stroke.strokeWidth = lr * 0.09f
            oval.set(cx - lr * 0.16f, ey + lr * 0.08f, cx + lr * 0.16f, ey + lr * 0.34f)
            canvas.drawArc(oval, 20f, 140f, false, stroke)
            fill.color = 0xFFFF9C8A.toInt(); fill.alpha = (a * 0.55f).toInt()
            canvas.drawCircle(cx - lr * 0.56f, ey + lr * 0.22f, lr * 0.1f, fill)
            canvas.drawCircle(cx + lr * 0.56f, ey + lr * 0.22f, lr * 0.1f, fill)
        }
        canvas.restore()
        // spindle (doesn't need to turn)
        if (art != null) {
            fill.color = ORANGE; fill.alpha = a
            canvas.drawCircle(cx, cy, dr * 0.075f, fill)
            fill.color = ORANGE_LIT; fill.alpha = a
            canvas.drawCircle(cx - dr * 0.02f, cy - dr * 0.024f, dr * 0.03f, fill)
        }
        // fixed sheen
        fill.shader = SweepGradient(cx, cy, intArrayOf(0x00FFFFFF, 0x30FFFFFF, 0x00FFFFFF, 0x00FFFFFF, 0x24FFFFFF, 0x00FFFFFF, 0x00FFFFFF),
            floatArrayOf(0f, 0.1f, 0.2f, 0.5f, 0.6f, 0.7f, 1f))
        fill.alpha = a
        canvas.drawCircle(cx, cy, dr, fill)
        fill.shader = null
        stroke.color = Color.BLACK; stroke.alpha = (a * 0.35f).toInt(); stroke.strokeWidth = r * 0.008f
        canvas.drawCircle(cx, cy, dr, stroke)
        stroke.color = Color.WHITE; stroke.alpha = (a * 0.5f).toInt(); stroke.strokeWidth = r * 0.008f
        oval.set(cx - dr * 0.97f, cy - dr * 0.97f, cx + dr * 0.97f, cy + dr * 0.97f)
        canvas.drawArc(oval, 200f, 55f, false, stroke)
        stroke.alpha = 255; fill.alpha = 255
    }

    // ---- nothing playing / no permission / not installed

    private fun drawIdle(canvas: Canvas, r: Float, c: Float, s: MusicState, a: Float) {
        val bob = sin(t * 1.3f) * r * 0.01f
        drawDisc(canvas, r, c, c + r * DISC_Y + bob, r * DISC_R, null, -8f + sin(t * 0.7f) * 4f, a, sleepy = true)
        when (s.status) {
            SourceStatus.NO_PERMISSION -> {
                MusicType.draw(canvas, "Needs access", c, c + r * 0.07f, r * 0.14f, MusicType.Tone.INK, a, r * 1.3f)
                MusicType.draw(canvas, "Ask a grown-up to allow", c, c + r * 0.21f, r * 0.085f, MusicType.Tone.SOFT, a, r * 1.4f)
                MusicType.draw(canvas, "bunnyOS in Notification access", c, c + r * 0.31f, r * 0.085f, MusicType.Tone.SOFT, a, r * 1.5f)
            }
            SourceStatus.NOT_INSTALLED -> {
                MusicType.draw(canvas, "Get the app", c, c + r * 0.07f, r * 0.14f, MusicType.Tone.INK, a, r * 1.3f)
                MusicType.draw(canvas, "YouTube Music, on the watch", c, c + r * 0.21f, r * 0.085f, MusicType.Tone.SOFT, a, r * 1.3f)
                pill(canvas, r, c, c + r * PILL_Y, "Install", a, discPress.x)
            }
            SourceStatus.NO_FILES -> {
                MusicType.draw(canvas, "No songs yet", c, c + r * 0.07f, r * 0.14f, MusicType.Tone.INK, a, r * 1.3f)
                MusicType.draw(canvas, "A grown-up can add some", c, c + r * 0.21f, r * 0.085f, MusicType.Tone.SOFT, a, r * 1.4f)
            }
            SourceStatus.READY -> {
                val words = if (mode == MusicMode.YOUTUBE) IdleWords.youtube(s.start) else IdleWords(mode.label, button = "Play")
                MusicType.draw(canvas, words.title, c, c + r * (if (words.line.isEmpty()) TITLE_Y else 0.07f), r * 0.15f, MusicType.Tone.INK, a, r * 1.3f)
                MusicType.draw(canvas, words.line, c, c + r * 0.21f, r * 0.085f, MusicType.Tone.SOFT, a, r * 1.5f)
                if (words.button.isNotEmpty()) pill(canvas, r, c, c + r * PILL_Y, words.button, a, discPress.x)
            }
        }
        if (nextLabel.isNotEmpty()) MusicType.draw(canvas, nextLabel, c, c + r * SWITCH_Y, r * 0.085f, MusicType.Tone.SOFT, a * 0.9f, r * 0.8f)
    }

    /** The big friendly orange pill button with fat white words. */
    private fun pill(canvas: Canvas, r: Float, cx: Float, cy: Float, label: String, alpha: Float, press: Float) {
        val ai = (alpha.coerceIn(0f, 1f) * 255).toInt()
        if (ai < 3) return
        val hw = r * 0.46f; val hh = r * 0.15f
        val sx = 1f + 0.04f * press; val sy = 1f - 0.08f * press
        canvas.save()
        canvas.translate(cx, cy + press * hh * 0.1f)
        fill.reset(); fill.isAntiAlias = true
        fill.maskFilter = blur; fill.color = Color.BLACK; fill.alpha = (ai * (0.3f - 0.12f * press)).toInt()
        oval.set(-hw * sx + r * 0.012f, -hh * sy + r * 0.035f, hw * sx + r * 0.012f, hh * sy + r * 0.035f)
        canvas.drawRoundRect(oval, hh, hh, fill)
        fill.maskFilter = null
        canvas.scale(sx, sy)
        fill.shader = RadialGradient(-hw * 0.4f, -hh * 0.9f, hw * 1.6f, intArrayOf(ORANGE_LIT, ORANGE, ORANGE_SHADE), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        fill.alpha = ai
        oval.set(-hw, -hh, hw, hh)
        canvas.drawRoundRect(oval, hh, hh, fill)
        fill.shader = null
        stroke.shader = null; stroke.maskFilter = softBlur; stroke.color = Color.WHITE; stroke.alpha = (ai * 0.55f).toInt(); stroke.strokeWidth = hh * 0.12f
        canvas.drawLine(-hw + hh * 0.9f, -hh * 0.66f, hw * 0.1f, -hh * 0.66f, stroke)
        stroke.maskFilter = null
        MusicType.draw(canvas, label, 0f, 0f, hh * 0.92f,
            if (com.bunnyos.Accent.onBase == Color.WHITE) MusicType.Tone.WHITE else MusicType.Tone.INK, alpha)
        canvas.restore()
        stroke.alpha = 255
    }

    // ---- the wheel of songs

    private fun drawQueue(canvas: Canvas, r: Float, c: Float, s: MusicState, q: Float) {
        val playing = s.playingIndex()
        val rise = (1f - q) * r * 0.9f
        for ((k, track) in s.queue.withIndex()) {
            val d = k - cur.x
            if (abs(d) > 2.6f) continue
            val y = c + d * r * ROW_GAP + rise + bounce.x * r * 0.012f
            val sc = 1f - 0.3f * min(abs(d), 1.4f)
            val a = ((q - 0.35f) / 0.65f).coerceIn(0f, 1f) * (1f - 0.5f * min(abs(d), 1.7f))
            val dr = r * 0.2f * sc
            val size = r * 0.155f * sc
            val half = sqrt(max(0f, (r * PLATE) * (r * PLATE) - (y - c) * (y - c)))
            val maxW = half * 2f - r * 0.3f - dr * 2f
            val title = MusicType.fit(track.title, size, maxW)
            val artist = MusicType.fit(track.artist, size * 0.66f, maxW)
            val tw = MusicType.width(title, size)
            val aw = MusicType.width(artist, size * 0.66f)
            // each row is centred as one piece: record, then its words
            val total = dr * 2f + r * 0.07f + max(tw, aw)
            val dx = c - total / 2f + dr
            val tx = dx + dr + r * 0.07f
            val isNow = k == playing
            drawDisc(canvas, r, dx, y, dr, if (isNow) s.track?.art ?: track.art else track.art, if (isNow) angle else 0f, a, sleepy = false)
            if (isNow) {
                stroke.shader = null; stroke.maskFilter = null
                stroke.strokeWidth = r * 0.022f; stroke.color = ORANGE; stroke.alpha = (a * 255).toInt()
                canvas.drawCircle(dx, y, dr + r * 0.018f, stroke)
                stroke.alpha = 255
            }
            MusicType.draw(canvas, title, tx + tw / 2f, y - size * 0.38f, size, MusicType.Tone.INK, a)
            MusicType.draw(canvas, artist, tx + aw / 2f, y + size * 0.6f, size * 0.66f, MusicType.Tone.SOFT, a)
        }
    }

    // ---- volume

    private fun drawVolume(canvas: Canvas, size: Float, r: Float, c: Float, v: Float) {
        val a = v.coerceIn(0f, 1f)
        val ai = (a * 255).toInt()
        val sc = 0.88f + 0.12f * v
        val rr = r * VOL_R * sc
        val w = r * 0.13f
        oval.set(c - rr, c - rr, c + rr, c + rr)
        // groove
        stroke.reset(); stroke.isAntiAlias = true; stroke.style = Paint.Style.STROKE; stroke.strokeCap = Paint.Cap.ROUND
        stroke.color = DIAL_SHADE; stroke.alpha = ai; stroke.strokeWidth = w
        canvas.drawArc(oval, VOL_START, VOL_SWEEP, false, stroke)
        stroke.maskFilter = softBlur; stroke.color = INK; stroke.alpha = (ai * 0.18f).toInt(); stroke.strokeWidth = w * 0.5f
        val ri = rr - w * 0.18f
        oval.set(c - ri, c - ri, c + ri, c + ri)
        canvas.drawArc(oval, VOL_START, VOL_SWEEP, false, stroke)
        stroke.maskFilter = null
        // fill
        val f = vol.x.coerceIn(0f, 1f)
        val sweep = VOL_SWEEP * f
        oval.set(c - rr, c - rr, c + rr, c + rr)
        if (sweep > 0.5f) {
            stroke.maskFilter = blur; stroke.color = Color.BLACK; stroke.alpha = (ai * 0.25f).toInt(); stroke.strokeWidth = w * 0.86f
            canvas.save(); canvas.translate(r * 0.01f, r * 0.03f); canvas.drawArc(oval, VOL_START, sweep, false, stroke); canvas.restore()
            stroke.maskFilter = null
            stroke.color = ORANGE; stroke.alpha = ai; stroke.strokeWidth = w * 0.86f
            canvas.drawArc(oval, VOL_START, sweep, false, stroke)
            stroke.color = ORANGE_LIT; stroke.alpha = (ai * 0.85f).toInt(); stroke.strokeWidth = w * 0.26f
            val rl = rr + w * 0.16f
            oval.set(c - rl, c - rl, c + rl, c + rl)
            canvas.drawArc(oval, VOL_START + 2f, (sweep - 4f).coerceAtLeast(0.1f), false, stroke)
        }
        // knob
        val head = Math.toRadians((VOL_START + sweep).toDouble())
        val kx = c + rr * cos(head).toFloat(); val ky = c + rr * sin(head).toFloat()
        val kr = w * 0.62f
        fill.reset(); fill.isAntiAlias = true
        fill.maskFilter = blur; fill.color = Color.BLACK; fill.alpha = (ai * 0.35f).toInt()
        canvas.drawCircle(kx + r * 0.012f, ky + r * 0.03f, kr, fill)
        fill.maskFilter = null
        fill.shader = RadialGradient(kx - kr * 0.4f, ky - kr * 0.5f, kr * 1.7f, DIAL_LIT, DIAL_SHADE, Shader.TileMode.CLAMP)
        fill.alpha = ai
        canvas.drawCircle(kx, ky, kr, fill)
        fill.shader = null
        stroke.color = INK; stroke.alpha = (ai * 0.14f).toInt(); stroke.strokeWidth = r * 0.008f
        canvas.drawCircle(kx, ky, kr, stroke)
        val friends = volumeFriend
        if (friends.isNullOrEmpty()) {
            // the number, in the clock's inflated numerals
            val n = (f * 10f).roundToInt().toString()
            dial.drawPuffyText(canvas, size, n, c, c - r * 0.02f, 1.15f, a, orange = false)
        } else {
            // the Friend stands under the arc and gets louder with it: a hush at the bottom, a hopping cheer at the top
            val step = (f * friends.size).roundToInt().coerceIn(1, friends.size)
            val side = r * 1.12f * sc
            val feet = c + r * 0.52f
            val hop = if (step == friends.size) abs(sin(t * 6.2f)) * side * 0.05f else 0f
            fill.color = INK; fill.alpha = (ai * 0.13f).toInt()
            oval.set(c - side * 0.2f, feet - side * 0.025f, c + side * 0.2f, feet + side * 0.045f)
            canvas.drawOval(oval, fill)
            artPaint.alpha = ai
            oval.set(c - side / 2f, feet - side * 0.935f - hop, c + side / 2f, feet + side * 0.065f - hop)
            canvas.drawBitmap(friends[step - 1], null, oval, artPaint)
            artPaint.alpha = 255
        }
        stroke.alpha = 255; fill.alpha = 255
    }

    companion object {
        const val NONE = -1
        const val PLAY = 0
        const val PREV = 1
        const val NEXT = 2
        const val DISC = 3
        const val PILL = 4
        const val VOLUME = 5
        const val VOLUME_CLOSE = 6
        const val ROW = 7
        const val SWITCH = 8
        const val NOTE = 9

        private const val ICON_PLAY = 0
        private const val ICON_PAUSE = 1
        private const val ICON_PREV = 2
        private const val ICON_NEXT = 3

        private const val PLATE = 1f
        private const val RING_R = 0.915f
        private const val DISC_Y = -0.37f
        private const val DISC_R = 0.3f
        private const val TITLE_Y = 0.1f
        private const val TITLE_SIZE = 0.16f
        private const val TITLE_W = 1.34f
        /** The bloom under the record and the rings going out from it, as multiples of the record's radius; kept inside the progress ring. */
        private const val GLOW_R = 1.5f
        private const val WAVE_R = 1.62f
        private const val WAVES = 3
        /** Turns of the rings a second: each takes about two and a half seconds to go out. */
        private const val WAVE_TURNS = 0.4f
        private const val ARTIST_Y = 0.255f
        private const val ROW_Y = 0.535f
        private const val PLAY_R = 0.175f
        private const val SIDE_R = 0.118f
        private const val SIDE_X = 0.43f
        private const val PILL_Y = 0.48f
        private const val SWITCH_Y = 0.79f
        private const val NOTE_Y = -0.8f
        private const val ROW_GAP = 0.58f
        /** Progress band: starts just left of the bottom and leaves a gap for the page dots. */
        private const val RING_START = 90f + 24f
        private const val RING_SWEEP = 360f - 48f
        private const val VOL_R = 0.62f
        private const val VOL_START = 135f
        private const val VOL_SWEEP = 270f
    }
}
