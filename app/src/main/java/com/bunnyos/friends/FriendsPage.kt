package com.bunnyos.friends

import android.content.Context
import android.graphics.Bitmap
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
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
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.roundToInt

private const val MENU_SIZE = .714f
private const val RING_SIZE = .522f

/** Only the settled page receives the shared crown and vertical swipe events. */
internal object FriendsNav {
    var step: ((Int) -> Unit)? = null
}

@Composable
internal fun FriendsPage(active: Boolean, onClose: () -> Unit, onFriendTap: () -> Unit) {
    val context = LocalContext.current
    val wardrobe = FriendStore.get(context)
    var picker by FriendHome::picker
    val look = wardrobe.look
    val view = LocalView.current
    val unlocked = com.bunnyos.steps.rememberUnlocked()
    val latestUnlocked by rememberUpdatedState(unlocked)

    fun select(next: Wardrobe) {
        if (next == FriendStore.get(context)) return
        FriendStore.set(context, next)
    }
    // a voice request to change the colour opens the editor on its ring
    LaunchedEffect(FriendHome.pickerRequest, active) {
        FriendHome.pickerRequest?.let { if (active) { picker = it; FriendHome.pickerRequest = null } }
    }
    // the crown handler outlives one composition, so it must read the latest wardrobe and picker
    val latest by rememberUpdatedState(wardrobe)
    val latestPicker by rememberUpdatedState(picker)
    DisposableEffect(active) {
        if (active) FriendsNav.step = { dir ->
            val category = latestPicker ?: Picker.FRIEND
            picker = category
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            if (category == Picker.COLOR) chooseColour(context, latest.selected(category) + dir)
            else select(latest.step(category, dir, latestUnlocked))
        }
        onDispose { if (active) FriendsNav.step = null }
    }
    BackHandler(active) {
        if (picker != null) picker = null else onClose()
    }
    var dragging by remember { mutableStateOf(false) }
    var yaw by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(active) {
        if (!active) { yaw = 0f; dragging = false }
    }

    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val diameter = maxWidth
        val resolution = with(LocalDensity.current) { diameter.roundToPx().coerceIn(260, 480) }
        val category = picker
        val previewSize = if (category == null) MENU_SIZE else RING_SIZE
        val previewY = if (category == null) .383f else .481f
        val frame = rememberToy(look, resolution, active) {
            Pose(yaw, dragging, previewSize)
        }
        Canvas(Modifier.fillMaxSize()) {
            friendBackdrop()
            val side = size.width * previewSize
            val y = size.height * previewY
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
        Box(Modifier.offset(y = diameter * (previewY - .5f))
            .size(diameter * .59f, diameter * previewSize)
            .semantics {
                contentDescription = listOfNotNull(
                    look.animal.label,
                    look.hat.takeUnless { it == Hat.NONE }?.label,
                    look.glasses.takeUnless { it == Glasses.NONE }?.label,
                    look.accessory.takeUnless { it == Accessory.NONE }?.label,
                ).joinToString(", ") + ". Drag to turn"
            }
            .draggable(rememberDraggableState { delta -> yaw += delta * 2f * PI.toFloat() / resolution },
                orientation = Orientation.Horizontal,
                onDragStarted = { dragging = true },
                onDragStopped = { dragging = false })
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null,
                role = Role.Button, onClickLabel = "Back to your friend") { onFriendTap() })

        run {
            if (category == null) {
                for (option in Picker.entries) {
                    val angle = (option.ordinal - (Picker.entries.size - 1) / 2f) * PI.toFloat() / 5.5f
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
                ChoiceRing(diameter, category, wardrobe, active, unlocked) { index ->
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    if (category == Picker.COLOR) chooseColour(context, index) else select(wardrobe.tap(category, index, unlocked))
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

/** The colour is the whole system's, not one Friend's, so choosing it never touches the wardrobe. */
private fun chooseColour(context: Context, index: Int) {
    val choices = com.bunnyos.Accent.choices
    com.bunnyos.Accent.choose(context, choices[index.mod(choices.size)])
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
        val maxSide = resolution(MENU_SIZE)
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
