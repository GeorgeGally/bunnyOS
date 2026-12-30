package com.bunnyos.ootd

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bunnyos.steps.drawNeed
import com.bunnyos.steps.drawPadlock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.sin

private fun polar(r: Dp, deg: Float): Pair<Dp, Dp> {
    val a = Math.toRadians(deg.toDouble())
    return r * cos(a).toFloat() to r * sin(a).toFloat()
}

/** A dot someone taps: drawn small, with a hit area at least 46dp. */
@Composable
private fun Dot(at: Pair<Dp, Dp>, size: Dp, hit: Dp, description: String, onClick: () -> Unit, content: DrawScope.(Float) -> Unit) {
    Box(
        Modifier
            .offset(at.first, at.second)
            .size(hit)
            .clip(CircleShape)
            .semantics { contentDescription = description }
            .clickable(interactionSource = remember0(), indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(size)) { content(this.size.minDimension) }
    }
}

@Composable
private fun remember0() = remember { MutableInteractionSource() }

private fun DrawScope.swatch(colour: Color, selected: Boolean, s: Float) {
    drawCircle(Pal.shadow, s / 2, center.copy(y = center.y + 1.5.dp.toPx()))
    drawCircle(colour, s / 2)
    drawCircle(Color.White.copy(alpha = 0.35f), s / 2, style = Stroke(1.2.dp.toPx()))
    if (selected) {
        drawCircle(Pal.stageInk, s / 2 + 3.dp.toPx(), style = Stroke(2.6.dp.toPx()))
    }
}

/**
 * Colours and patterns, three jobs on one round screen:
 * a ring of ten swatches (hair colours for hair, three skin tones for the face) with the tick in its gap,
 * the item's own colours in the middle (tap one to choose main or trim), and one pattern button that
 * cycles plain, stripes, dots, hearts, flowers, drawn in the item's own colour so she sees the result.
 */
@Composable
fun ColourScreen(st: DressUpState, family: FontFamily) {
    val kind = st.cat.slots.first()
    BoxWithConstraints(Modifier.fillMaxSize().background(Pal.stage)) {
        val s = minOf(maxWidth, maxHeight)
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val o = st.outfit
            when (kind) {
                "face" -> {
                    for (i in st.m.skins.indices) {
                        val at = polar(s * 0.3f, -150f + 60f * i)
                        Dot(at.first to (at.second - s * 0.02f), s * 0.2f, 52.dp, "skin", { st.skin(i) }) { d -> swatch(Color(st.m.skins[i]), o.skin == i, d) }
                    }
                    Portrait(st, s * .47f, Modifier.offset(y = s * .07f))
                    IconButton("pencil", s * .2f, "name", Modifier.offset(s * .34f, s * .09f)) { st.go(Screen.Name) }
                }
                "hair" -> {
                    ring(st.m.hairColours, o.hairColour, s) { st.paint(it) }
                    Portrait(st, s * .54f, Modifier)
                }
                else -> {
                    val item = st.activeItem
                    val worn = st.activeWorn
                    if (item != null && worn != null) {
                        val current = if (st.paintTrim) worn.trim else worn.main
                        ring(st.m.swatches, current, s) { st.paint(it) }
                        val preview by produceState<ImageBitmap?>(null, worn) {
                            value = withContext(Dispatchers.Default) {
                                st.figure.itemBitmap(item, worn).asImageBitmap()
                            }
                        }
                        preview?.let {
                            Image(it, item.id, Modifier.offset(y = -s * .085f).size(s * .37f, s * .28f),
                                contentScale = ContentScale.Fit, filterQuality = FilterQuality.Medium)
                        }
                        val rowY = s * .159f
                        val dx = if (item.patternable) s * .17f else s * .105f
                        Dot(-dx to rowY, s * .114f, s * .169f, "main colour", { st.paintTrim = false }) { d ->
                            swatch(Color(worn.main), !st.paintTrim, d)
                        }
                        Dot(dx to rowY, s * .114f, s * .169f, "trim colour", { st.paintTrim = true }) { d ->
                            swatch(Color(worn.trim), st.paintTrim, d)
                        }
                        if (item.patternable) {
                            val names: List<String?> = listOf<String?>(null) + st.m.patterns
                            val name = names[worn.pattern + 1]
                            Dot(0.dp to rowY, s * .14f, s * .17f, name ?: "plain", { st.pattern((worn.pattern + 2) % names.size - 1) }) { d ->
                                drawCircle(Pal.shadow, d / 2, center.copy(y = center.y + 1.5.dp.toPx()))
                                drawCircle(Color(worn.main), d / 2)
                                val inner = d * 0.66f
                                translate((d - inner) / 2, (d - inner) / 2) { patternGlyph(name, Tint.ink(worn.main).let { Color(it) }, inner) }
                            }
                        }
                    }
                }
            }
            // in the ring's gap: as big as the gap lets it be without taking the swatches beside it
            IconButton("tick", s * 0.2f, "done", Modifier.offset(0.dp, s * 0.385f), Pal.ok, Color.White, hit = s * 0.2f) { st.back() }
        }
    }
}

/** Crop to the head so a colour change is visible without closing the palette. */
@Composable
private fun Portrait(st: DressUpState, diameter: Dp, modifier: Modifier) {
    st.image?.let { image ->
        Canvas(modifier.size(diameter).clip(CircleShape)) {
            val side = size.minDimension.toInt()
            val crop = image.width * 7 / 10
            drawImage(image, srcOffset = IntOffset((image.width - crop) / 2, 0),
                srcSize = IntSize(crop, crop), dstSize = IntSize(side, side),
                filterQuality = FilterQuality.Medium)
        }
    }
}

/**
 * Ten swatches around the screen, leaving a gap at the bottom for the tick. Each answers to as much of the ring as is
 * its own, up to [MIN_HIT], and never to its neighbour's: a tap between two lands on the nearer one.
 */
@Composable
private fun ring(colours: IntArray, current: Int, s: Dp, pick: (Int) -> Unit) {
    val r = s * 0.38f
    val hit = minOf(MIN_HIT, ringHit(r, colours.size))
    colours.forEachIndexed { i, c ->
        val at = polar(r, 120f + 300f / (colours.size - 1) * i)
        Dot(at, s * 0.14f, hit, "colour", { pick(c) }) { d -> swatch(Color(c), c == current, d) }
    }
}

/** The gap between neighbouring swatches of a ring of [n] spread over 300 degrees at radius [r]. */
internal fun ringHit(r: Dp, n: Int): Dp = r * (2f * sin(Math.toRadians(150.0 / (n - 1)).toFloat()))

/** Renaming Pim: a keypad of big letters, scrolling. */
@Composable
fun NameScreen(st: DressUpState, family: FontFamily) {
    var name by remember { mutableStateOf(st.outfit.name) }
    val context0 = LocalContext.current
    val face = remember { fontFace(context0) }
    val ink = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        typeface = face
        color = Pal.ink.toArgb()
        textAlign = android.graphics.Paint.Align.CENTER
    } }
    BoxWithConstraints(Modifier.fillMaxSize().background(Pal.stage)) {
        val s = minOf(maxWidth, maxHeight)
        val letters = ('A'..'Z').toList()
        LazyVerticalGrid(
            GridCells.Fixed(3),
            Modifier.align(Alignment.Center).size(s * 0.8f, s),
            contentPadding = PaddingValues(top = s * 0.3f, bottom = s * 0.28f),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(letters) { ch ->
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    // a key answers to its own cell of the grid, not its neighbour's
                    RoundButton(s * 0.205f, ch.toString(), hit = s * 0.245f, onClick = {
                        if (name.length < 8) name = (name + ch).lowercase().replaceFirstChar { it.uppercase() }
                    }) {
                        // letters are drawn, not typeset, so they stay crisp and big on any density
                        ink.textSize = it * 0.56f
                        drawContext.canvas.nativeCanvas.drawText(ch.toString(), it / 2, it / 2 + it * 0.2f, ink)
                    }
                }
            }
        }
        // keys fade out under the name and under the buttons
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().size(s, s * 0.3f).background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Pal.stage, Pal.stage))))
        Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().size(s, s * 0.28f).background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Pal.stage, Pal.stage, Color.Transparent))))
        // the name, above the keys
        Box(Modifier.align(Alignment.TopCenter).offset(y = s * 0.07f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(Modifier.padding(horizontal = 6.dp)) {
                Label(if (name.isEmpty()) "_" else name, family, 34)
            }
        }
        IconButton("left", s * 0.19f, "delete", Modifier.align(Alignment.BottomCenter).offset(-s * 0.15f, -s * 0.02f)) {
            name = name.dropLast(1).lowercase().replaceFirstChar { it.uppercase() }
        }
        IconButton("tick", s * 0.19f, "done", Modifier.align(Alignment.BottomCenter).offset(s * 0.15f, -s * 0.02f), Pal.ok, Color.White) {
            if (name.isNotEmpty()) st.rename(name)
            st.go(Screen.Colours)
        }
    }
}


/**
 * Newest saved outfits first, then the five step rewards (greyed with a padlock and the badges they take
 * until they are earned), then eight studio characters. Neither group uses any closet space.
 */
@Composable
fun ClosetScreen(st: DressUpState) {
    val examples = remember { st.wardrobe.studioLooks() }
    val rewards = remember { st.wardrobe.rewardLooks() }
    val unlocked = com.bunnyos.steps.rememberUnlocked()
    BoxWithConstraints(Modifier.fillMaxSize().background(Pal.stage)) {
        val s = minOf(maxWidth, maxHeight)
        LazyVerticalGrid(
            GridCells.Fixed(2),
            Modifier.align(Alignment.Center).size(s * .79f, s),
            contentPadding = PaddingValues(top = s * .202f, bottom = s * .27f),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(st.closet, key = { it.id }) { saved ->
                LookTile(st, Screen.Look(saved.outfit, saved.backdrop, saved))
            }
            items(rewards.size) { i ->
                val (reward, look) = rewards[i]
                LookTile(st, Screen.Look(look, (i + 2) % Pal.backdrops.size, locked = reward.takeUnless { it in unlocked }))
            }
            items(examples.size) { i ->
                LookTile(st, Screen.Look(examples[i], (i + 5) % Pal.backdrops.size))
            }
        }
        // tiles fade out under the back button and at the top rim, so the list reads as scrolling
        Box(Modifier.align(Alignment.BottomCenter).size(s, s * .3f).background(Brush.verticalGradient(listOf(Color.Transparent, Pal.stage, Pal.stage))))
        Box(Modifier.align(Alignment.TopCenter).size(s, s * .17f).background(Brush.verticalGradient(listOf(Pal.stage, Color.Transparent))))
        IconButton("left", s * .2f, "back", Modifier.align(Alignment.BottomCenter).offset(y = -s * .02f)) { st.back() }
    }
}

private val greyed = androidx.compose.ui.graphics.ColorFilter.colorMatrix(
    androidx.compose.ui.graphics.ColorMatrix().apply { setToSaturation(0f) })

@Composable
private fun LookTile(st: DressUpState, look: Screen.Look) {
    val locked = look.locked
    val count = com.bunnyos.steps.rememberCountPaint()
    val thumb by produceState<ImageBitmap?>(null, look) {
        value = withContext(Dispatchers.Default) {
            // Rebuild visible tiles from the saved styling so artwork revisions also reach old looks.
            val pose = st.figure.compose(look.outfit)
            android.graphics.Bitmap.createScaledBitmap(pose, 168, 224, true).asImageBitmap()
        }
    }
    Box(
        Modifier.fillMaxWidth().aspectRatio(.75f).clip(RoundedCornerShape(18.dp))
            .background(if (locked != null) Pal.buttonDim else Pal.backdrops[look.backdrop % Pal.backdrops.size])
            .semantics {
                contentDescription = when {
                    locked != null -> "${locked.label}, locked. ${locked.need()}"
                    look.saved == null -> "studio outfit"
                    else -> "saved outfit"
                }
            }
            .clickable(interactionSource = remember0(), indication = null, enabled = locked == null) { st.go(look) },
    ) {
        thumb?.let {
            Image(it, null, Modifier.fillMaxSize().padding(4.dp), contentScale = ContentScale.Fit, filterQuality = FilterQuality.Medium,
                alpha = if (locked != null) .32f else 1f, colorFilter = if (locked != null) greyed else null)
        }
        if (locked != null) Canvas(Modifier.fillMaxSize()) {
            // a padlock over the greyed figure, and the badges it takes underneath
            val s = size.width
            drawPadlock(Offset(s / 2f, size.height * .4f), s * .3f, Pal.ink.copy(alpha = .78f), Pal.buttonDim)
            drawNeed(locked, Offset(s / 2f, size.height * .66f), s * .2f, Pal.ink.copy(alpha = .78f), count)
        }
    }
}

@Composable
fun LookScreen(st: DressUpState, look: Screen.Look) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Pal.stage)) {
        val s = minOf(maxWidth, maxHeight)
        val img by produceState<ImageBitmap?>(null, look) {
            value = withContext(Dispatchers.Default) { st.figure.compose(look.outfit).asImageBitmap() }
        }
        img?.let {
            Image(it, look.outfit.name, Modifier.align(Alignment.Center).size(s * .69f, s * .92f),
                contentScale = ContentScale.Fit, filterQuality = FilterQuality.Medium)
        }
        IconButton("left", s * .2f, "back", Modifier.align(Alignment.Center).offset(-s * .36f, -s * .07f), faceScale = .77f) { st.back() }
        look.saved?.let { saved ->
            IconButton("bin", s * .2f, "forget", Modifier.align(Alignment.Center).offset(-s * .324f, s * .224f), faceScale = .77f) { st.forget(saved) }
        }
        IconButton("tick", s * .2f, "wear", Modifier.align(Alignment.Center).offset(s * .324f, s * .224f), Pal.ok, Color.White, .78f) { st.wear(look.outfit) }
    }
}
