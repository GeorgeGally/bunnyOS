package com.bunnyos.game

import android.content.Context
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.delay
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import com.bunnyos.alarms.AlarmPlaybackService
import com.bunnyos.alarms.TimerRingService
import com.bunnyos.eightball.EightBallWorld
import com.bunnyos.eightball.MagicEightBall
import com.bunnyos.location.rememberResumed
import com.bunnyos.ootd.DressUp
import com.bunnyos.ootd.OotdArt
import com.bunnyos.ootd.OotdWorld
import com.bunnyos.orbit.OrbitPage
import com.bunnyos.orbit.OrbitWorld
import com.bunnyos.pages.Loop
import com.bunnyos.pages.PageContext
import com.bunnyos.pages.Vertical
import com.bunnyos.track.TrackWorld
import com.bunnyos.zoo.ZooPage
import com.bunnyos.zoo.ZooWorld
import kotlin.math.abs

/**
 * The Games section: one vertical stack that loops (swipe up and down, or turn the crown), a
 * splash screen per game. A game that is not in play shows its splash, and starts when it is tapped. While a game is in play, swipes and crown turns belong to it.
 */
object GamesWorld {
    const val POCKET_MEMORY = 0
    const val MATHS_CHAMPION = 1
    const val SKI = 2
    const val RACE = 3
    const val PUDDLE_HOP = 4
    const val MAZE = 5
    const val OOTD = 6
    const val ORBIT = 7
    const val EIGHT_BALL = 8
    const val ZOO = 9
    const val NOUGHTS = 10
    const val PAGES = 11

    /** Unbounded step count; the shown page is [goal] modulo [PAGES]. */
    var goal by mutableIntStateOf(POCKET_MEMORY)
        private set
    /** The section's own splash is up: every arrival at Games shows it until it is tapped. */
    var atSplash by mutableStateOf(true)

    val page get() = goal.mod(PAGES)

    /** Straight to one game (asked of the Friend, say): its own splash greets, not the section's. */
    fun show(page: Int) { goal = Loop.nearest(goal, page, PAGES); atSplash = false }

    /** A game is in play: swipes and the crown belong to it, not to paging. */
    fun playing(): Boolean = if (GamesCurfew.block != null) false else when (page) {
        SKI -> SkiWorld.game.phase == SkiPhase.PLAYING
        RACE -> RaceWorld.game.phase == CircuitPhase.PLAYING
        PUDDLE_HOP -> HopWorld.game.phase == HopPhase.PLAYING
        MAZE -> false
        OOTD -> OotdWorld.playing
        else -> false
    }

    /** Sideways swipes stay inside the page: a game in play, or the Zoo, where they walk along the animals. */
    fun locked(): Boolean = playing() || (page == ZOO && ZooWorld.open && GamesCurfew.block == null)

    /** Crown detent or vertical swipe. In play the crown steers the game; otherwise it pages, looping. */
    fun scroll(dir: Int, fromSwipe: Boolean) {
        // nothing moves behind the section's splash
        if (GamesCurfew.block != null || atSplash) return
        // Peekaboo only needs taps, so swipes always leave it; the crown still moves its focus ring
        if (!fromSwipe && page == POCKET_MEMORY && PocketMemoryWorld.game.phase == MemPhase.PLAYING) {
            PocketMemoryWorld.scroll(dir)
            return
        }
        // Maths Champion only needs taps too: a swipe leaves it, and the race waits until you are back
        if (!fromSwipe && page == MATHS_CHAMPION && MoonshotWorld.racing) return
        // the Zoo: the crown walks along the animals, a vertical swipe moves on to the next game
        if (!fromSwipe && page == ZOO && ZooWorld.open) {
            ZooWorld.scroll(dir)
            return
        }
        if (playing()) {
            if (fromSwipe) return
            when (page) {
                SKI -> SkiWorld.scroll(dir)
                RACE -> RaceWorld.scroll(dir)
                OOTD -> OotdWorld.crown(dir)
            }
            return
        }
        goal += dir
    }

    /** The stack, or null while games are asleep and there is nothing to turn through. */
    fun vertical(): Vertical? = if (GamesCurfew.block != null || atSplash) null else Vertical(PAGES, page)

    /** The games have been on screen since the app started. */
    internal var opened = false

    /** Ends whatever is being played, so every game opens on its splash next time. A Peekaboo board is put aside to finish later. */
    fun close() {
        // nothing was ever on screen: leave the games unbuilt
        if (!opened) return
        PocketMemoryWorld.leave()
        MoonshotWorld.close()
        SkiWorld.game.goHome()
        RaceWorld.game.home()
        HopWorld.game.home()
        MazeWorld.leave()
        OotdWorld.leave()
        OrbitWorld.leave()
        EightBallWorld.leave()
        ZooWorld.leave()
        NoughtsWorld.leave()
    }
}

@Composable
fun GamesSection(ctx: PageContext) {
    val context = LocalContext.current
    LaunchedEffect(ctx.active) {
        // the section next door stays composed; one look is enough until it is on screen
        do { GamesCurfew.refresh(); delay(500) } while (ctx.active)
    }
    LaunchedEffect(ctx.active, GamesCurfew.block != null) {
        // a parent may be opening games for an hour right now
        while (ctx.active && GamesCurfew.block != null) { GamesCurfew.syncSoon(context, 20_000); delay(20_000) }
    }
    GamesCurfew.block?.let { GamesAsleepPage(ctx, it); return }
    // every arrival at Games starts on its own splash (the captain: "wheres my games splash?"), unless a game is in play
    LaunchedEffect(ctx.active) { if (!ctx.active && !GamesWorld.playing()) GamesWorld.atSplash = true }
    if (GamesWorld.atSplash) { GamesSplash(running = ctx.active) { GamesWorld.atSplash = false }; return }
    GamesWorld.opened = true
    val p by animateFloatAsState(GamesWorld.goal.toFloat(), spring(dampingRatio = 0.8f, stiffness = 300f), label = "games-stack")
    BoxWithConstraints(Modifier.fillMaxSize().background(com.bunnyos.Ground.color)) {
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
        layer(GamesWorld.POCKET_MEMORY) {
            GameLayer(it, Splash.PEEKABOO, init = PocketMemoryWorld::init, idle = { PocketMemoryWorld.game.phase == MemPhase.HOME }, start = PocketMemoryWorld::start) { PocketMemoryPage(it) }
        }
        layer(GamesWorld.MATHS_CHAMPION) {
            GameLayer(it, Splash.MATHS_CHAMPION, init = {}, idle = { MoonshotWorld.atSplash }, start = MoonshotWorld::begin, onLeave = MoonshotWorld::leave) { MoonshotPage(it) }
        }
        layer(GamesWorld.SKI) {
            GameLayer(it, Splash.DOWNHILL, init = SkiWorld::init, idle = { SkiWorld.game.phase == SkiPhase.HOME }, start = SkiWorld.scene::tap) { SkiPage(it) }
        }
        layer(GamesWorld.RACE) {
            GameLayer(it, Splash.RACE, init = RaceWorld::init, idle = { RaceWorld.game.phase == CircuitPhase.HOME }, start = RaceWorld.scene::tap) { RacePage(it) }
        }
        layer(GamesWorld.PUDDLE_HOP) {
            GameLayer(it, Splash.PUDDLE_HOP, init = HopWorld::init, idle = { HopWorld.game.phase == HopPhase.HOME }, start = HopWorld.scene::tap) { HopPage(it) }
        }
        layer(GamesWorld.MAZE) {
            GameLayer(it, Splash.MAZE, init = {}, idle = { MazeWorld.game.phase == MazePhase.HOME }, start = MazeWorld::start) { MazePage(it) }
        }
        layer(GamesWorld.OOTD) {
            GameLayer(it, Splash.OOTD, init = OotdArt::refresh, idle = { !OotdWorld.playing }, start = OotdWorld::start, onLeave = OotdWorld::leave) { DressUp(it.active) }
        }
        layer(GamesWorld.ORBIT) {
            GameLayer(it, Splash.ORBIT, init = {}, idle = { OrbitWorld.atSplash }, start = OrbitWorld::begin, onLeave = OrbitWorld::leave) { OrbitPage(it) }
        }
        layer(GamesWorld.EIGHT_BALL) {
            GameLayer(it, Splash.EIGHT_BALL, init = {}, idle = { EightBallWorld.atSplash }, start = EightBallWorld::begin, onLeave = EightBallWorld::leave) { MagicEightBall(it.active) }
        }
        layer(GamesWorld.ZOO) {
            GameLayer(it, Splash.ZOO, init = {}, idle = { !ZooWorld.open }, start = ZooWorld::begin, onLeave = ZooWorld::leave) { ZooPage(it) }
        }
        layer(GamesWorld.NOUGHTS) {
            GameLayer(it, Splash.NOUGHTS, init = NoughtsWorld::init, idle = { NoughtsWorld.atSplash }, start = NoughtsWorld::begin, onLeave = NoughtsWorld::leave) { NoughtsPage(it) }
        }
    }
}

/**
 * One game in the stack: its splash while it is idle, the game itself once it has started. The
 * world is set up first so a round held in the background is picked up rather than replaced.
 */
@Composable
private fun GameLayer(
    ctx: PageContext,
    splash: Splash,
    init: (Context) -> Unit,
    idle: () -> Boolean,
    start: () -> Unit,
    onLeave: () -> Unit = {},
    page: @Composable (PageContext) -> Unit,
) {
    val context = LocalContext.current
    remember { init(context) }
    var showSplash by remember { mutableStateOf(idle()) }
    val visible by rememberUpdatedState(ctx.active)
    LaunchedEffect(Unit) {
        while (true) {
            // frame-accurate while on screen (a tap swaps splash and game at once); a slow check
            // for a game parked on a neighbouring page, so it never wakes the UI thread every frame
            if (visible) withFrameNanos { } else delay(150)
            val now = idle()
            if (now != showSplash) showSplash = now
        }
    }
    DisposableEffect(Unit) { onDispose(onLeave) }
    // looked at: on screen, the app in front and nothing ringing or asking over it
    val look = ctx.active && rememberResumed() && AlarmPlaybackService.ringing == null &&
        !TimerRingService.state.audible && !TrackWorld.intro
    // the splash stays until it is tapped: nothing starts by itself behind it (the captain: "games should have a
    // splash screen"); turning the crown or swiping still moves on past it
    if (showSplash) GameSplash(ctx.copy(active = look), splash, onTap = { if (idle()) start() }) else page(ctx)
}
