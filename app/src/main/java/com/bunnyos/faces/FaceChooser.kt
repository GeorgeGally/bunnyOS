package com.bunnyos.faces

import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.util.Log
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bunnyos.face.ClockScene
import com.bunnyos.pages.Loop
import com.bunnyos.pages.Vertical
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

private val cream = Color(0xFFF2ECE1)
private val accent get() = Color(com.bunnyos.Accent.base)

/** The face worn by the clock, and the chooser a long press on it opens. */
internal object FacesWorld {
    /** The chooser covers the analog clock. */
    var open by mutableStateOf(false)
        private set
    /** The bunnyOS face is not the one on the watch: ask for it. */
    var asking by mutableStateOf(false)
        private set
    var worn by mutableStateOf(FaceChoice.DEFAULT)
        private set
    /** Which preview is in front. Unbounded, so the reel loops like every other stack. */
    var goal by mutableIntStateOf(0)
        private set

    fun show() {
        goal = Loop.nearest(goal, worn.ordinal, FaceChoice.entries.size)
        open = true
    }

    fun close() { open = false; asking = false }
    fun scroll(dir: Int) { if (!asking) goal += dir }
    fun vertical() = if (asking) null else Vertical(FaceChoice.entries.size, goal.mod(FaceChoice.entries.size))

    /** Before the clock is first drawn: the saved look is on its way, so the dial must not stand in for it. */
    fun expect(context: Context, scene: ClockScene) {
        scene.awaiting = awaits(FaceChoiceStore(context).choice, scene.look != null)
    }

    /** True while [face] has to be loaded before the clock can show it. */
    fun awaits(face: FaceChoice, loaded: Boolean) = face != FaceChoice.DIAL && !loaded

    /** Puts the saved look, in the system colour, on the clock in the app. Dial is the clock's own. */
    suspend fun wear(context: Context, scene: ClockScene) {
        val face = FaceChoiceStore(context).choice
        scene.awaiting = awaits(face, scene.look != null)
        val colour = FaceColours.current
        val look = if (face == FaceChoice.DIAL) null else withContext(Dispatchers.IO) {
            try {
                WornFace.load(context, face, colour)
            } catch (e: Exception) {
                Log.e("bunnyOS.faces", "cannot draw ${face.name}", e)
                null
            }
        }
        scene.look = look
        scene.awaiting = false
        worn = face
    }

    /** Wears [face] in the app and on the watch; when the watch has another maker's face on, asks for ours. */
    suspend fun choose(context: Context, scene: ClockScene, face: FaceChoice) {
        val store = FaceChoiceStore(context)
        store.choice = face
        FaceChoiceService.send(context)
        wear(context, scene)
        if (store.active || !open) close() else asking = true
    }
}

/** Big round previews of every watch face over the clock, one at a time: turn the crown or swipe, tap to wear it. */
@Composable
internal fun FaceChooser(scene: ClockScene) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    AnimatedVisibility(FacesWorld.open, enter = fadeIn() + scaleIn(initialScale = 0.9f), exit = fadeOut() + scaleOut(targetScale = 0.9f)) {
        BackHandler(FacesWorld.open) { FacesWorld.close() }
        // takes the touches, so none reach the clock beneath
        Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) {}) {
            Reel(FacesWorld.worn) { face ->
                if (FacesWorld.open) {
                    view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                    scope.launch { FacesWorld.choose(context, scene, face) }
                }
            }
            if (FacesWorld.asking) AskForFace { FacesWorld.close(); openFacePicker(context) }
        }
    }
}

@Composable
private fun Reel(current: FaceChoice, choose: (FaceChoice) -> Unit) {
    val n = FaceChoice.entries.size
    val position by animateFloatAsState(FacesWorld.goal.toFloat(), spring(dampingRatio = 0.82f, stiffness = 320f), label = "faces")
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val screen = maxHeight
        for (face in FaceChoice.entries) {
            val away = Loop.distance(face.ordinal, position, n)
            if (abs(away) >= 1f) continue
            // keyed, so the arriving preview keeps its identity (and a tap on it) when the outgoing one is dropped
            key(face) {
                val front = FacesWorld.goal.mod(n) == face.ordinal
                Column(
                    Modifier.fillMaxSize().graphicsLayer {
                        translationY = away * size.height
                        val s = 1f - 0.25f * abs(away)
                        scaleX = s
                        scaleY = s
                        alpha = 1f - 0.6f * abs(away)
                    },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.height(screen * 0.1f))
                    Preview(face, face == current, Modifier.size(screen * 0.66f)) {
                        // mid-slide the outgoing preview can still be under the finger: the one arriving is meant
                        choose(FaceChoice.entries[FacesWorld.goal.mod(n)])
                    }
                    Spacer(Modifier.height(screen * 0.03f))
                    BasicText(
                        face.label,
                        Modifier.semantics { if (front) liveRegion = LiveRegionMode.Polite },
                        style = TextStyle(color = cream, fontSize = 16.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun Preview(face: FaceChoice, chosen: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    val down by touch.collectIsPressedAsState()
    val press by animateFloatAsState(if (down) 0.94f else 1f, label = "press")
    val mark by animateFloatAsState(if (chosen) 1f else 0f, spring(dampingRatio = 0.6f, stiffness = 400f), label = "chosen")
    val context = LocalContext.current
    val colour = FaceColours.current
    val picture = remember(face, colour) { context.assets.open(face.preview(colour)).use { BitmapFactory.decodeStream(it).asImageBitmap() } }
    Box(
        modifier
            .graphicsLayer { scaleX = press; scaleY = press }
            .semantics {
                contentDescription = face.label
                if (chosen) stateDescription = "Selected"
            }
            .clickable(touch, indication = null, role = Role.Button, onClickLabel = "Wear this face", onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Image(picture, null, Modifier.fillMaxSize().padding(6.dp).clip(CircleShape))
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2f
            // a quiet edge, so the black faces still read as round
            drawCircle(cream.copy(alpha = 0.22f), r - 6.dp.toPx(), style = Stroke(1.dp.toPx()))
            if (mark > 0f) {
                drawCircle(accent.copy(alpha = mark.coerceIn(0f, 1f)), r - 1.5.dp.toPx(), style = Stroke(3.dp.toPx()))
                tick(center + Offset(r * 0.7f, r * 0.7f), r * 0.2f * mark)
            }
        }
    }
}

private fun DrawScope.tick(at: Offset, r: Float) {
    drawCircle(Color.Black, r * 1.18f, at)
    drawCircle(accent, r, at)
    val w = r * 0.26f
    val knee = at + Offset(-r * 0.1f, r * 0.34f)
    val ink = Color(com.bunnyos.Accent.onBase)
    drawLine(ink, at + Offset(-r * 0.44f, 0f), knee, w, StrokeCap.Round)
    drawLine(ink, knee, at + Offset(r * 0.46f, -r * 0.32f), w, StrokeCap.Round)
}

/** The watch is wearing another maker's face. Apps may not switch it, so the system's list opens for one tap. */
@Composable
private fun AskForFace(onOpen: () -> Unit) {
    BoxWithConstraints(
        Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) {},
        contentAlignment = Alignment.Center,
    ) {
        val side = maxWidth * 0.12f
        Column(
            Modifier.fillMaxWidth().padding(horizontal = side),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            BasicText(
                "Pick bunnyOS clock on the next screen",
                style = TextStyle(color = cream, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center),
            )
            Spacer(Modifier.height(22.dp))
            Box(
                Modifier.clip(CircleShape).background(accent).clickable(role = Role.Button, onClick = onOpen)
                    .padding(horizontal = 30.dp, vertical = 13.dp),
            ) {
                BasicText("OK", style = TextStyle(color = Color(com.bunnyos.Accent.onBase), fontSize = 17.sp, fontWeight = FontWeight.Bold))
            }
        }
    }
}

private fun openFacePicker(context: Context) {
    try {
        context.startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        Log.w("bunnyOS.faces", "no watch face picker on this watch", e)
    }
}
