package com.bunnyos.zoo

import android.content.res.AssetManager
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import org.json.JSONObject
import kotlin.math.roundToInt

/** A picture of one thing on the land; the box is where it stood on the screen, and how fast it passes. */
class Piece(val image: ImageBitmap, val y: Float, val w: Float, val h: Float, val speed: Float)

class Backdrop(val sky: Color, val ground: Color, val horizon: Float)

class Land(assets: AssetManager) {
    private val json = assets.open("zoo/land/land.json").bufferedReader().use { JSONObject(it.readText()) }

    private fun backdrop(name: String) = json.getJSONObject(name).let {
        Backdrop(colour(it.getString("sky")), colour(it.getString("ground")), it.getDouble("horizon").toFloat())
    }

    private fun colour(hex: String) = Color(android.graphics.Color.parseColor(hex))

    val day = backdrop("day")
    val night = backdrop("night")
    val pieces: Map<String, Piece> = json.getJSONObject("pieces").let { all ->
        all.keys().asSequence().associateWith { name ->
            val box = all.getJSONObject(name)
            val image = assets.open("zoo/land/$name.webp").use { BitmapFactory.decodeStream(it) }.asImageBitmap()
            Piece(image, box.getDouble("y").toFloat(), box.getDouble("w").toFloat(), box.getDouble("h").toFloat(), box.getDouble("speed").toFloat())
        }
    }
}

/** The land repeats after this many screen widths. */
private const val LOOP = 1.9f

/** What stands where: the piece, and its left edge in screen widths before any travel. Far things first. */
private val PLACES = listOf(
    "farTree" to 0.56f, "farTree" to 1.45f,
    "tuftFar" to 0.10f, "tuftFar" to 0.74f, "tuftFar" to 1.22f, "tuftFar" to 1.70f,
    "tree" to 0.16f, "tree" to 1.18f,
    "pond" to 1.55f, "pond" to -0.14f,
    "rock" to 0.82f, "rock" to 1.72f,
    "tuftMid" to 0.04f, "tuftMid" to 0.34f, "tuftMid" to 0.90f, "tuftMid" to 1.12f, "tuftMid" to 1.50f,
    "tuftNear" to 0.20f, "tuftNear" to 0.68f, "tuftNear" to 1.00f, "tuftNear" to 1.36f, "tuftNear" to 1.80f,
)

/**
 * Sky, ground and everything on it. `travel` is how far the animals have moved, in screen widths; it is read while
 * drawing, so sliding redraws the land without rebuilding the screen.
 */
@Composable
fun Scenery(land: Land, night: Boolean, travel: () -> Float) {
    val backdrop = if (night) land.night else land.day
    val dusk = if (night) ColorFilter.lighting(Color(0xFF5A64A0), Color.Black) else null
    Canvas(Modifier.fillMaxSize()) {
        drawRect(backdrop.sky)
        drawRect(backdrop.ground, Offset(0f, size.height * backdrop.horizon), Size(size.width, size.height * (1 - backdrop.horizon)))
        val moved = travel()
        for ((name, start) in PLACES) {
            val piece = land.pieces.getValue(name)
            // Wrapped so a piece leaving one side comes back on the other, well out of sight.
            val room = piece.w + 0.05f
            val left = (start + moved * piece.speed + room).mod(LOOP) - room
            if (left >= 1f) continue
            drawImage(
                piece.image,
                dstOffset = IntOffset((left * size.width).roundToInt(), (piece.y * size.height).roundToInt()),
                dstSize = IntSize((piece.w * size.width).roundToInt(), (piece.h * size.height).roundToInt()),
                colorFilter = dusk,
            )
        }
    }
}
