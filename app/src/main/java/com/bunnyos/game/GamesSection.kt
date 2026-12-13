package com.bunnyos.game

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.bunnyos.R
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bunnyos.face.FaceBrain
import com.bunnyos.face.FaceRenderer
import com.bunnyos.face.rememberFrames
import com.bunnyos.pages.Loop
import com.bunnyos.pages.PageContext
import com.bunnyos.pages.Vertical
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * The Games section: a home page listing the games, then each game, as one vertical stack that
 * loops (swipe up and down, or turn the crown). Every game opens on its own home screen with a
 * Play button, so arriving never starts a game; while a game is in play the swipes are its own.
 */
object GamesWorld {
    const val HOME = 0
    const val STAR_GARDEN = 1
    const val POCKET_MEMORY = 2
    const val MOONSHOT = 3
    const val SKI = 4
    const val RACE = 5
    const val HURDLES = 6
    const val MAZE = 7
    const val PAGES = 8

    /** Unbounded step count; the shown page is [goal] modulo [PAGES]. */
    var goal by mutableIntStateOf(HOME)
        private set

    val page get() = goal.mod(PAGES)

    fun show(page: Int) { goal = Loop.nearest(goal, page, PAGES) }

    /** A game is in play: swipes and the crown belong to it, not to paging. */
    fun playing(): Boolean = when (page) {
        STAR_GARDEN -> StarGardenWorld.game.phase == Phase.PLAYING || StarGardenWorld.game.phase == Phase.READY
        POCKET_MEMORY -> PocketMemoryWorld.game.phase == MemPhase.PLAYING
        MOONSHOT -> MoonshotWorld.racing
        SKI -> SkiWorld.game.phase == SkiPhase.PLAYING
        RACE -> RaceWorld.game.phase == CircuitPhase.PLAYING
        HURDLES -> HurdleWorld.game.phase == HurdlePhase.PLAYING
        MAZE -> false
        else -> false
    }

    /** Crown detent or vertical swipe. In play the crown steers the game; otherwise it pages, looping. */
    fun scroll(dir: Int, fromSwipe: Boolean) {
        if (playing()) {
            if (fromSwipe) return
            when (page) {
                STAR_GARDEN -> StarGardenWorld.scroll(dir)
                POCKET_MEMORY -> PocketMemoryWorld.scroll(dir)
                SKI -> SkiWorld.scroll(dir)
                RACE -> RaceWorld.scroll(dir)
            }
            return
        }
        goal += dir
    }

    fun vertical() = Vertical(PAGES, page)
}

@Composable
fun GamesSection(ctx: PageContext) {
    val p by animateFloatAsState(GamesWorld.goal.toFloat(), spring(dampingRatio = 0.8f, stiffness = 300f), label = "games-stack")
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val h = constraints.maxHeight.toFloat()
        // each game only exists (and only runs) while it is on screen
        @Composable
        fun layer(i: Int, content: @Composable (PageContext) -> Unit) {
            val d = Loop.distance(i, p, GamesWorld.PAGES)
            if (abs(d) < 0.99f) {
                Box(Modifier.fillMaxSize().graphicsLayer { translationY = Loop.distance(i, p, GamesWorld.PAGES) * h }) {
                    content(ctx.copy(active = ctx.active && GamesWorld.page == i))
                }
            }
        }
        layer(GamesWorld.HOME) { GamesHome(it) }
        layer(GamesWorld.STAR_GARDEN) { StarGardenPage(it) }
        layer(GamesWorld.POCKET_MEMORY) { PocketMemoryPage(it) }
        layer(GamesWorld.MOONSHOT) { MoonshotPage(it, onHome = { GamesWorld.show(GamesWorld.HOME) }) }
        layer(GamesWorld.SKI) { SkiPage(it) }
        layer(GamesWorld.RACE) { RacePage(it) }
        layer(GamesWorld.HURDLES) { HurdlePage(it) }
        layer(GamesWorld.MAZE) { MazePage(it) }
    }
}

private val Cream = Color(0xFFF2ECE1)
private val CreamLit = Color(0xFFFBF8F2)
private val CreamShade = Color(0xFFDCD3C4)
private val Ink = Color(0xFF1E1B19)
private val Orange = Color(0xFFFF5A1F)
private val OrangeLit = Color(0xFFFF8A52)

/** The companion on the games home, watching the list. */
private object HomeFace {
    val brain = FaceBrain(seed = 31L).apply { hour = 12f }
    val face = FaceRenderer(cells = 300)
}

/** The games home: the companion's eyes, then one moulded pill per game; tap one to go to it. */
@Composable
private fun GamesHome(ctx: PageContext) {
    val raceCar = ImageBitmap.imageResource(R.drawable.circuit_race)
    val frame = rememberFrames(ctx.active) { dt -> HomeFace.brain.update(dt) }
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            @Suppress("UNUSED_EXPRESSION") frame
            val s = size.minDimension
            dotRing(s)
            drawIntoCanvas { c ->
                HomeFace.face.draw(c.nativeCanvas, s, HomeFace.brain, scale = 0.36f, eyesAt = (0.2f - 0.5f) * 60f, clear = false)
            }
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 42.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            GamePill("Star Garden", { starIcon() }) { GamesWorld.show(GamesWorld.STAR_GARDEN) }
            Spacer(Modifier.height(4.dp))
            GamePill("Pocket Memory", { cardsIcon() }) { GamesWorld.show(GamesWorld.POCKET_MEMORY) }
            Spacer(Modifier.height(4.dp))
            GamePill("Moonshot", { moonIcon() }) { GamesWorld.show(GamesWorld.MOONSHOT) }
            Spacer(Modifier.height(4.dp))
            GamePill("Downhill", { pineIcon() }) { GamesWorld.show(GamesWorld.SKI) }
            Spacer(Modifier.height(4.dp))
            GamePill("Race", {
                val h = size.height.toInt()
                val w = h * raceCar.width / raceCar.height
                drawImage(raceCar, dstOffset = IntOffset((size.width.toInt() - w) / 2, 0), dstSize = IntSize(w, h))
            }) { GamesWorld.show(GamesWorld.RACE) }
            Spacer(Modifier.height(4.dp))
            GamePill("Hurdles", {
                val w = size.width
                val h = size.height
                drawLine(Ink, Offset(w * 0.18f, h * 0.35f), Offset(w * 0.18f, h * 0.85f), w * 0.09f)
                drawLine(Ink, Offset(w * 0.82f, h * 0.35f), Offset(w * 0.82f, h * 0.85f), w * 0.09f)
                drawLine(Orange, Offset(w * 0.1f, h * 0.33f), Offset(w * 0.9f, h * 0.33f), w * 0.16f)
            }) { GamesWorld.show(GamesWorld.HURDLES) }
            Spacer(Modifier.height(4.dp))
            GamePill("Maze", {
                val r = size.minDimension * 0.43f
                drawCircle(Color(0xFFF16B94), r, center)
                drawCircle(CreamLit, r * 0.76f, center)
                drawCircle(Color(0xFFF16B94), r * 0.52f, center)
                drawCircle(Color(0xFFFFCF52), r * 0.29f, center)
            }) { GamesWorld.show(GamesWorld.MAZE) }
        }
    }
}

@Composable
private fun GamePill(name: String, icon: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit, onTap: () -> Unit) {
    Row(
        Modifier
            .width(164.dp)
            .height(28.dp)
            .shadow(4.dp, CircleShape)
            .background(Brush.verticalGradient(listOf(CreamLit, Cream, CreamShade)), CircleShape)
            .clickable(onClick = onTap)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(22.dp)) { icon() }
        Spacer(Modifier.width(10.dp))
        BasicText(name, style = TextStyle(color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold), maxLines = 1, softWrap = false)
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.starIcon() {
    val c = center; val r = size.minDimension * 0.5f
    val p = Path()
    for (i in 0 until 10) {
        val rr = if (i % 2 == 0) r else r * 0.45f
        val a = -PI / 2 + i * PI / 5
        val x = c.x + rr * cos(a).toFloat(); val y = c.y + rr * sin(a).toFloat()
        if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
    }
    p.close()
    drawPath(p, Brush.verticalGradient(listOf(OrangeLit, Orange)))
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.cardsIcon() {
    val w = size.width * 0.52f; val h = size.height * 0.72f
    val r = androidx.compose.ui.geometry.CornerRadius(w * 0.22f)
    drawRoundRect(CreamShade, Offset(size.width * 0.06f, size.height * 0.2f), androidx.compose.ui.geometry.Size(w, h), r)
    drawRoundRect(Brush.verticalGradient(listOf(OrangeLit, Orange)), Offset(size.width * 0.42f, size.height * 0.08f), androidx.compose.ui.geometry.Size(w, h), r)
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.pineIcon() {
    val w = size.width
    val h = size.height
    for (i in 0 until 3) {
        val top = h * (0.06f + i * 0.26f)
        val half = w * (0.22f + i * 0.12f)
        val p = Path().apply {
            moveTo(w * 0.5f, top)
            lineTo(w * 0.5f - half, top + h * 0.42f)
            lineTo(w * 0.5f + half, top + h * 0.42f)
            close()
        }
        drawPath(p, Brush.verticalGradient(listOf(OrangeLit, Orange)))
    }
    drawRoundRect(Orange, Offset(w * 0.45f, h * 0.88f), androidx.compose.ui.geometry.Size(w * 0.1f, h * 0.1f), androidx.compose.ui.geometry.CornerRadius(w * 0.03f))
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.moonIcon() {
    val r = size.minDimension * 0.46f
    val p = Path().apply {
        addOval(androidx.compose.ui.geometry.Rect(center, r))
        val cut = Path().apply { addOval(androidx.compose.ui.geometry.Rect(Offset(center.x + r * 0.45f, center.y - r * 0.3f), r * 0.85f)) }
        op(this, cut, androidx.compose.ui.graphics.PathOperation.Difference)
    }
    drawPath(p, Brush.verticalGradient(listOf(OrangeLit, Orange)))
}

/** The compass's ring of tiny dots, as on every game page. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.dotRing(s: Float) {
    val c = Offset(s / 2f, s / 2f)
    val r = s * 0.443f
    for (i in 0 until 60) {
        val a = i * 6.0 * PI / 180.0
        val hour = i % 5 == 0
        drawCircle(Cream.copy(alpha = if (hour) 0.34f else 0.16f), s * if (hour) 0.0048f else 0.0028f,
            Offset(c.x + r * sin(a).toFloat(), c.y - r * cos(a).toFloat()))
    }
}
