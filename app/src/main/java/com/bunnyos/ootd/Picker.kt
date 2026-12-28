package com.bunnyos.ootd

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.geometry.Offset
import com.bunnyos.steps.drawNeed
import com.bunnyos.steps.drawPadlock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The captain: "the big white cards for OOTD are ugly ... you can barely see your character". The pieces of the kind
 * being chosen stand on a slim arc under her feet ([Strip]), drawn as themselves on the system colour, no cards: a
 * tap puts one on there and then. What she wears is drawn a little bigger on a soft light. A tap on a piece only ever
 * puts it on: the captain found the one she wore, always in the middle, opened its colours instead ("when i choose the
 * middle one - it goes to color ... we only have 2 hairstyles"). Colours have their own button beside her.
 */
@Composable
fun BoxScope.ItemStrip(st: DressUpState, s: Dp) {
    val kind = st.cat
    val opts = st.wardrobe.optionsFor(kind)
    val worn = st.wardrobe.indexOf(kind, st.outfit)
    val shown = Strip.window(worn, opts.size).toList()
    val spots = Strip.spots(shown.size)
    val count = com.bunnyos.steps.rememberCountPaint()
    shown.forEachIndexed { slot, i ->
        val opt = opts[i]
        val on = i == worn
        val (x, y) = spots[slot]
        val picture = rememberPicture(st, kind, opt)
        val art = s * Strip.ART * (if (on) Strip.WORN_SCALE else 1f)
        Box(
            Modifier.align(Alignment.Center).offset(s * x, s * y).size(s * Strip.HIT * 2).clip(CircleShape)
                .semantics { contentDescription = describe(opt) + when {
                    on -> ", wearing"
                    st.lockFor(opt) != null -> ", locked. ${st.lockFor(opt)!!.need()}"
                    else -> ""
                }; role = Role.Button }
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                    if (!on) st.choose(opt)
                },
            contentAlignment = Alignment.Center,
        ) {
            if (on) Canvas(Modifier.size(art * 1.25f)) {
                drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = .7f), Color.White.copy(alpha = 0f))), size.minDimension / 2)
            }
            val locked = st.lockFor(opt)
            if (opt is Option.None) {
                Canvas(Modifier.size(art * .62f)) { icon("none", Pal.stageInk.copy(alpha = .75f), size.minDimension) }
            } else picture?.let {
                Image(it, null, Modifier.size(art), contentScale = ContentScale.Fit, filterQuality = FilterQuality.Medium,
                    alpha = if (locked != null) .45f else 1f, colorFilter = if (locked != null) greyed else null)
            }
            if (locked != null) Canvas(Modifier.size(art)) {
                // a small padlock on the greyed piece, and the badges it takes just under it
                val d = size.minDimension
                drawPadlock(Offset(d / 2f, d * .42f), d * .38f, Pal.stageInk.copy(alpha = .85f), Pal.stage)
                drawNeed(locked, Offset(d / 2f, d * .9f), d * .24f, Pal.stageInk.copy(alpha = .85f), count)
            }
        }
    }
}

private val greyed = androidx.compose.ui.graphics.ColorFilter.colorMatrix(
    androidx.compose.ui.graphics.ColorMatrix().apply { setToSaturation(0f) })

internal fun describe(opt: Option) = when (opt) {
    Option.None -> "nothing"
    is Option.Hair -> "hair ${opt.id}"
    is Option.Face -> "face ${opt.id}"
    is Option.Wear -> opt.item.id.substringAfter('_').substringBeforeLast('_').replace('_', ' ')
}

@Composable
private fun rememberPicture(st: DressUpState, kind: Category, opt: Option): ImageBitmap? {
    val picture by produceState<ImageBitmap?>(null, kind.id, opt, st.outfit) {
        value = withContext(Dispatchers.Default) { st.picture(kind, opt)?.asImageBitmap() }
    }
    return picture
}
