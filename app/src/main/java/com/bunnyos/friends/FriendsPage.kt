package com.bunnyos.friends

import android.content.Context
import android.graphics.Bitmap
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.roundToInt

private const val MENU_SIZE = .714f
private const val RING_SIZE = .522f
private const val FULL_SIZE = .873f

/** Only the settled page receives the shared crown and vertical swipe events. */
internal object FriendsNav {
    var step: ((Int) -> Unit)? = null
}

@Composable
internal fun FriendsPage(active: Boolean) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("bunnyos_friends", Context.MODE_PRIVATE) }
    var wardrobe by remember { mutableStateOf(Wardrobe.load { prefs.getString(it, null) }) }
    var picker by remember { mutableStateOf<Picker?>(null) }
    var expanded by remember { mutableStateOf(false) }
    val look = wardrobe.look
    val view = LocalView.current

    fun select(next: Wardrobe) {
        expanded = false
        if (next == wardrobe) return
        wardrobe = next
        val edit = prefs.edit()
        wardrobe.save { key, value -> edit.putString(key, value) }
        edit.apply()
    }
    DisposableEffect(active) {
        if (active) FriendsNav.step = { dir ->
            val category = picker ?: Picker.FRIEND
            picker = category
            select(wardrobe.step(category, dir))
        }
        onDispose { if (active) FriendsNav.step = null }
    }
    BackHandler(active && (expanded || picker != null)) {
        if (expanded) expanded = false else picker = null
    }
    val zoom = remember { Animatable(0f) }
    val spin = remember { Animatable(0f) }
    var dragging by remember { mutableStateOf(false) }
    var yaw by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(expanded, look, active) {
        if (!active) {
            expanded = false
            picker = null
            zoom.snapTo(0f)
            spin.snapTo(0f)
            yaw = 0f
            dragging = false
            return@LaunchedEffect
        }
        if (expanded) {
            launch { zoom.animateTo(1f, tween(260)) }
            val turn = 2f * PI.toFloat()
            yaw = (yaw + turn / 2f).mod(turn) - turn / 2f
            spin.snapTo(0f)
            spin.animateTo(turn - yaw, tween(1150))
        } else {
            yaw = 0f
            spin.snapTo(0f)
            zoom.animateTo(0f, tween(200))
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val diameter = maxWidth
        val resolution = with(LocalDensity.current) { diameter.roundToPx().coerceIn(260, 480) }
        val category = picker
        val previewSize = if (category == null) MENU_SIZE else RING_SIZE
        val previewY = if (category == null) .383f else .481f
        val frame = rememberToy(look, resolution, active) {
            Pose(yaw + spin.value, dragging || spin.isRunning, if (expanded) FULL_SIZE else previewSize)
        }
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.radialGradient(listOf(Color(0xfffff9eb), Color(0xfff1d8d9)),
                Offset(size.width * .38f, size.height * .32f), size.width * .76f))
            val side = size.width * (previewSize + (FULL_SIZE - previewSize) * zoom.value)
            val y = size.height * (previewY + (.5f - previewY) * zoom.value)
            val floor = Offset(center.x, y + side * .475f)
            val shadow = Brush.radialGradient(listOf(Color(0x594c2739), Color(0x20613c45),
                Color(0x00613c45)), floor, side * .293f)
            withTransform({ scale(1f, .142f, floor) }) {
                drawCircle(shadow, side * .293f, floor)
            }
            frame.value?.let {
                withTransform({ translate((center.x - side / 2f).roundToInt().toFloat(), (y - side / 2f).roundToInt().toFloat()) }) {
                    drawImage(it, dstSize = IntSize(side.roundToInt(), side.roundToInt()))
                }
            }
        }

        // Keep both edges free for navigating to neighbouring apps.
        Box(Modifier.offset(y = diameter * (if (expanded) 0f else previewY - .5f))
            .size(diameter * .59f, diameter * (if (expanded) .92f else previewSize))
            .semantics {
                contentDescription = listOfNotNull(
                    "${look.coat.label} ${look.animal.label}",
                    look.hat.takeUnless { it == Hat.NONE }?.label,
                    look.glasses.takeUnless { it == Glasses.NONE }?.label,
                    look.accessory.takeUnless { it == Accessory.NONE }?.label,
                ).joinToString(", ") + ". Drag to turn"
            }
            .draggable(rememberDraggableState { delta -> yaw += delta * 2f * PI.toFloat() / resolution },
                orientation = Orientation.Horizontal,
                onDragStarted = { dragging = true; spin.stop() },
                onDragStopped = { dragging = false })
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null,
                role = Role.Button, onClickLabel = if (expanded) "Edit" else "Enlarge and spin") {
                expanded = !expanded
            })

        if (!expanded) {
            if (category == null) {
                for (option in Picker.entries) {
                    val angle = (option.ordinal - Picker.COAT.ordinal) * PI.toFloat() / 5.5f
                    val radius = diameter * .37f
                    ToyButton(
                        Modifier.offset(radius * sin(angle), radius * cos(angle)).size(diameter * .205f),
                        option.label,
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            picker = option
                        },
                    ) { symbol(option) }
                }
            } else {
                ChoiceRing(diameter, category, wardrobe, active) { index ->
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    select(wardrobe.tap(category, index))
                }
                ToyButton(
                    Modifier.offset(y = diameter * .379f).size(diameter * .2f),
                    "Back to choices",
                    onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        picker = null
                    },
                ) { backArrow() }
            }
        }
    }
}

private data class Pose(val yaw: Float, val moving: Boolean, val scale: Float)

/** Keep raster work off the UI thread. Drop intermediate angles when dragging quickly.
 * An adjacent page keeps just its still preview and releases the mesh and depth buffer. */
@Composable
private fun rememberToy(look: Look, size: Int, active: Boolean, pose: () -> Pose): State<ImageBitmap?> {
    val image = remember(size) { mutableStateOf<ImageBitmap?>(null) }
    val currentPose by rememberUpdatedState(pose)
    LaunchedEffect(look, size, active) {
        val mesh = withContext(Dispatchers.Default) { FriendModel(look).build() }
        // Sample four points per display pixel at rest. One smaller buffer is enough in motion.
        fun resolution(scale: Float) = (size * scale).roundToInt() * 2
        val maxSide = resolution(if (active) FULL_SIZE else MENU_SIZE)
        val rgb = IntArray(maxSide * maxSide)
        val depth = FloatArray(rgb.size)
        suspend fun paint(pose: Pose) {
            val side = if (pose.moving) size.coerceAtMost(336) else resolution(pose.scale)
            image.value = withContext(Dispatchers.Default) {
                mesh.render(pose.yaw, side, rgb, depth)
                Bitmap.createBitmap(rgb, side, side, Bitmap.Config.ARGB_8888).asImageBitmap()
            }
        }
        if (!active) paint(Pose(0f, false, MENU_SIZE))
        else snapshotFlow { currentPose() }.conflate().collect { paint(it) }
    }
    return image
}
