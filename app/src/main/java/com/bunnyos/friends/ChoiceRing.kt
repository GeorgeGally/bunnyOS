package com.bunnyos.friends

import android.graphics.Bitmap
import com.bunnyos.Accent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

// Fixed colors make faces easy to find even after changing an outfit. Cache just
// the small images, never the corresponding meshes or their depth buffers.
private const val ICON_SIZE = 112
private class Icon(val look: Look) {
    var bitmap by mutableStateOf<ImageBitmap?>(null)

    suspend fun load() {
        if (bitmap != null) return
        bitmap = withContext(Dispatchers.Default) {
            val colors = FriendModel(look).iconMesh().thumbnail(ICON_SIZE)
            Bitmap.createBitmap(colors, ICON_SIZE, ICON_SIZE, Bitmap.Config.ARGB_8888).asImageBitmap()
        }
    }
}

private val base = Look(Animal.BUNNY, Accent.DEFAULT and 0xFFFFFF)
private val icons = mapOf(
    Picker.EXTRA to Accessory.entries.map { Icon(base.copy(accessory = it)) },
    Picker.HAT to Hat.entries.map { Icon(base.copy(hat = it)) },
    Picker.GLASSES to Glasses.entries.map { Icon(base.copy(glasses = it)) },
)

@Composable
internal fun ChoiceRing(diameter: Dp, picker: Picker, wardrobe: Wardrobe, active: Boolean, choose: (Int) -> Unit) {
    val fur = Accent.base and 0xFFFFFF
    val previews = if (picker == Picker.FRIEND) remember(fur) { Animal.entries.map { Icon(Look(it, fur, Accessory.NONE)) } } else icons[picker]
    LaunchedEffect(active, picker, fur) {
        if (active && previews != null) for (i in picker.ringIndices) previews[i].load()
    }

    // Equally spaced slots clockwise from the back button at six o’clock.
    val radius = diameter * .402f
    val button = diameter * when (picker) {
        Picker.FRIEND -> .19f
        Picker.COLOR -> .125f
        else -> .196f
    }
    val indices = picker.ringIndices
    for ((slot, i) in indices.withIndex()) {
        val angle = PI.toFloat() * (2f * (slot + 1) / (indices.count() + 1) - 1f)
        val selected = wardrobe.selected(picker) == i
        val label = when (picker) {
            Picker.FRIEND -> Animal.entries[i].label
            Picker.COLOR -> Accent.nameOf(Accent.choices[i])
            Picker.EXTRA -> Accessory.entries[i].label
            Picker.HAT -> Hat.entries[i].label
            Picker.GLASSES -> Glasses.entries[i].label
        }
        val touch = remember { MutableInteractionSource() }
        val down by touch.collectIsPressedAsState()
        val scale by animateFloatAsState(if (down) .89f else if (selected) 1.06f else 1f, label = "Choice")
        Canvas(Modifier.offset(radius * sin(angle), -radius * cos(angle)).size(button)
            .clip(CircleShape)
            .semantics {
                contentDescription = label
                if (selected) stateDescription = "Selected"
            }
            .clickable(touch, indication = null, role = Role.Button,
                onClickLabel = if (selected && picker.removable) "Remove" else "Select") { choose(i) }) {
            val r = size.width * .381f * scale
            val shadow = center + Offset(.04f * r, .105f * r)
            drawCircle(Brush.radialGradient(listOf(Color(0x80593337), Color(0x48593337),
                Color(0x00593337)), shadow, r * 1.18f), r * 1.18f, shadow)
            if (selected) {
                drawCircle(plum, r * 1.12f)
                drawCircle(Color.White, r * 1.015f)
            }
            when (picker) {
                Picker.COLOR -> swatch(Accent.choices[i], if (selected) r * .9f else r)
                else -> portrait(previews?.get(i)?.bitmap, r, picker == Picker.FRIEND)
            }
        }
    }
}

private fun DrawScope.swatch(color: Int, r: Float) {
    val t = Accent.tints(color)
    if (color == Accent.SORBET) {
        val d = Offset(r * .56f, r * .83f)
        drawCircle(Brush.linearGradient(listOf(Color(0xffffa9c7), Color(0xff99f4d7),
            Color(0xff8acbff), Color(0xffcc91fd)), center - d, center + d), r)
    } else drawCircle(Brush.radialGradient(listOf(Color(t.lit), Color(t.base), Color(t.shade)),
        center - Offset(r * .38f, r * .5f), r * 1.75f), r)
    drawCircle(Brush.radialGradient(listOf(Color(0x74ffffff), Color(0x10ffffff),
        Color(0x00ffffff), Color(0x42593254)), center - Offset(.32f * r, .42f * r), 1.54f * r), r)
}

private fun DrawScope.portrait(icon: ImageBitmap?, r: Float, face: Boolean) {
    drawCircle(Brush.radialGradient(listOf(Color.White, Color(0xfffff9f3), Color(0xfff5e3df)),
        center - Offset(r * .34f, r * .42f), r * 1.6f), r)
    if (icon != null) {
        val side = (r * (if (face) 1.66f else 1.56f)).roundToInt()
        val offset = ((size.width - side) / 2f).roundToInt()
        drawImage(icon, dstOffset = IntOffset(offset, offset), dstSize = IntSize(side, side))
    }
}
