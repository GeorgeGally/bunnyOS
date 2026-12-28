package com.bunnyos.zoo

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.roundToInt

/** A picture of one thing on the land; the box is where it stood on the screen (`dx` from its place), and how fast it passes. */
class Piece(val image: ImageBitmap, val dx: Float, val y: Float, val w: Float, val h: Float, val speed: Float)

class Backdrop(val sky: Color, val ground: Color, val horizon: Float)

class Land(assets: AssetManager) {
    private val json = assets.open("zoo/land/land.json").bufferedReader().use { JSONObject(it.readText()) }

    private fun backdrop(name: String) = json.getJSONObject(name).let {
        Backdrop(colour(it.getString("sky")), colour(it.getString("ground")), it.getDouble("horizon").toFloat())
    }

    private fun colour(hex: String) = Color(android.graphics.Color.parseColor(hex))

    /** Out of focus: shrunk by halves and grown part of the way back, with a [MARGIN] for the blur to fade out in. */
    private fun soft(full: Bitmap): Bitmap {
        var picture = Bitmap.createBitmap(full.width + 2 * MARGIN, full.height + 2 * MARGIN, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(picture).drawBitmap(full, MARGIN.toFloat(), MARGIN.toFloat(), null)
        fun scale(by: Float) {
            picture = Bitmap.createScaledBitmap(picture, max(1, (picture.width * by).roundToInt()), max(1, (picture.height * by).roundToInt()), true)
        }
        repeat(3) { scale(0.5f) }
        repeat(2) { scale(2f) }
        return picture
    }

    val day = backdrop("day")
    val night = backdrop("night")
    val pieces: Map<String, Piece> = json.getJSONObject("pieces").let { all ->
        all.keys().asSequence().associateWith { name ->
            val box = all.getJSONObject(name)
            val art = assets.open("zoo/land/$name.webp").use { BitmapFactory.decodeStream(it) }
            val w = box.getDouble("w").toFloat()
            val h = box.getDouble("h").toFloat()
            // the soft picture has a clear margin all round, so its box grows by as much
            val side = w * MARGIN / art.width
            val over = h * MARGIN / art.height
            Piece(soft(art).asImageBitmap(), -side, box.getDouble("y").toFloat() - over, w + 2 * side, h + 2 * over, box.getDouble("speed").toFloat())
        }
    }
}

/** Clear pixels round each picture. */
private const val MARGIN = 24

/** The land stays faint, so the animal and its messes are what the eye goes to. */
private const val FAINT = 0.42f
private val DAY_HAZE = Color(0xFFF1F3E4)
private val NIGHT_HAZE = Color(0xFF2E3554)

/** The land repeats after this many screen widths. */
private const val LOOP = 1.9f

/** What stands where: the piece, and its left edge in screen widths before any travel. Far things first. */
private val PLACES = listOf(
    "farTree" to 0.56f, "farTree" to 1.45f,
    "tuftFar" to 0.10f, "tuftFar" to 1.22f,
    "tree" to 0.16f, "tree" to 1.18f,
    "pond" to 1.55f, "pond" to -0.14f,
    "rock" to 0.82f, "rock" to 1.72f,
    "tuftMid" to 0.04f, "tuftMid" to 1.12f,
    "tuftNear" to 0.68f, "tuftNear" to 1.36f,
)

/**
 * Sky, ground and everything on it. `travel` is how far the animals have moved, in screen widths; it is read while
 * drawing, so sliding redraws the land without rebuilding the screen.
 */
@Composable
fun Scenery(land: Land, night: Boolean, travel: () -> Float) {
    val backdrop = if (night) land.night else land.day
    val dusk = if (night) ColorFilter.lighting(Color(0xFF5A64A0), Color.Black) else null
    val haze = if (night) NIGHT_HAZE else DAY_HAZE
    // the watch's own colour, softened, so the Zoo sits in the same place as everything else
    val own = com.bunnyos.Ground.color
    val sky = lerp(lerp(own, backdrop.sky, 0.25f), haze, if (night) 0.6f else 0.5f)
    val ground = lerp(lerp(own, backdrop.ground, 0.4f), haze, if (night) 0.5f else 0.35f)
    val wash = Brush.verticalGradient(0f to sky, backdrop.horizon - 0.02f to sky, backdrop.horizon + 0.05f to ground, 1f to ground)
    Canvas(Modifier.fillMaxSize()) {
        drawRect(wash)
        val moved = travel()
        for ((name, start) in PLACES) {
            val piece = land.pieces.getValue(name)
            // Wrapped so a piece leaving one side comes back on the other, well out of sight.
            val room = piece.w + 0.05f
            val left = (start + moved * piece.speed + room).mod(LOOP) - room + piece.dx
            if (left >= 1f) continue
            drawImage(
                piece.image,
                dstOffset = IntOffset((left * size.width).roundToInt(), (piece.y * size.height).roundToInt()),
                dstSize = IntSize((piece.w * size.width).roundToInt(), (piece.h * size.height).roundToInt()),
                alpha = FAINT,
                colorFilter = dusk,
                filterQuality = FilterQuality.Medium,
            )
        }
    }
}
