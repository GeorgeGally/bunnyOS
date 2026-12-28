package com.bunnyos.pages

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.Composable
import com.bunnyos.LITTLE_NOTES_PAGE_ID
import com.bunnyos.LittleNotes
import com.bunnyos.LittleNotesDeck
import com.bunnyos.face.ClockPage
import com.bunnyos.face.ClockWorld
import com.bunnyos.friends.FriendHome
import com.bunnyos.friends.FriendHomePage
import com.bunnyos.game.GamesSection
import com.bunnyos.game.GamesWorld
import com.bunnyos.heart.HeartPage
import com.bunnyos.weather.WeatherNav
import com.bunnyos.location.CompassStack
import com.bunnyos.location.CompassWorld
import com.bunnyos.music.MusicPage
import com.bunnyos.music.MusicWorld
import com.bunnyos.settings.SettingsNav
import com.bunnyos.steps.StepsPage
import com.bunnyos.weather.WeatherModule

/** What the pager tells a page about its situation. */
data class PageContext(
    /** True while this page is the settled, visible page; pause work when false. */
    val active: Boolean,
    val goHome: () -> Unit,
)

/**
 * One app of the bunnyOS world.
 *
 * Navigation is built around the hardware:
 * - side button (short press): next app, wrapping; the only hardware app switcher;
 * - crown: scrolls inside the current app, one [scroll] step per detent (+1 down, -1 up);
 * - swipes are secondary: horizontal = previous/next app, vertical = same as the crown.
 */
class BunnyPage(
    val id: String,
    /** One scroll step inside the page; null when the page has nothing to scroll. */
    val scroll: ((dir: Int) -> Unit)? = null,
    /** A vertical swipe, when it means something different from the crown; defaults to [scroll]. */
    val swipe: ((dir: Int) -> Unit)? = scroll,
    /** A tick for every scroll step; false where a child turns through many things to choose one. */
    val ticks: () -> Boolean = { true },
    /** The section's vertical stack, for the edge indicator; null for a single page. */
    val vertical: (() -> Vertical?)? = null,
    /** True while swipes must not leave the page (a game in play); the side button still works. */
    val locked: () -> Boolean = { false },
    /** True while another screen lies over the page (pairing over the Bluetooth page): every touch, up to the edges, is that screen's. */
    val covered: () -> Boolean = { false },
    /**
     * True while a picker or editor on the page is in use (choosing a face, making an alarm, setting the timer, picking
     * a town, dressing the Friend): no swipe at all changes the section, not even from the edge; the side button still does.
     */
    val holds: () -> Boolean = { false },
    /**
     * True while a game in play takes vertical swipes as well: the page's own swipe detector stands down, so a press
     * that wobbles up or down is never taken from the game's buttons.
     */
    val ownsSwipes: () -> Boolean = { false },
    val content: @Composable (PageContext) -> Unit,
)

/**
 * The sections, in side-button order. The friend is home and always first. The side button and
 * sideways swipes move between sections only, wrapping endlessly; inside a section, the crown
 * and vertical swipes move through its own looping stack (clock faces, weather days, compass
 * pages, the music queue, the games).
 */
object PageRegistry {
    private val stepsPage = mutableIntStateOf(0)
    private val heartPage = mutableIntStateOf(0)
    val pages: List<BunnyPage> = listOf(
        BunnyPage(
            "clock", scroll = { ClockWorld.scroll(it) },
            vertical = { ClockWorld.vertical() }, holds = { ClockWorld.holding() },
        ) { ctx -> ClockPage(ctx) },
        BunnyPage(
            "friend", scroll = FriendHome::crown, swipe = FriendHome::swipe,
            vertical = { Vertical(FriendHome.levels, FriendHome.level) },
            holds = { FriendHome.editing }, ticks = FriendHome::ticks, covered = { SettingsNav.over != null },
        ) { ctx -> FriendHomePage(ctx) },
        BunnyPage(
            "weather", vertical = { if (WeatherNav.count > 1 && !WeatherNav.picking) Vertical(WeatherNav.count, WeatherNav.index) else null },
            holds = { WeatherNav.picking },
        ) { ctx -> WeatherModule(active = ctx.active) },
        BunnyPage(
            "compass", scroll = { CompassWorld.scroll(it) },
            vertical = { Vertical(CompassWorld.LEVELS, CompassWorld.level) },
        ) { ctx -> CompassStack(ctx) },
        BunnyPage("music", scroll = { MusicWorld.crown(it) }, swipe = { MusicWorld.scroll(it) }, ticks = { false }, vertical = { MusicWorld.vertical() }) { ctx -> MusicPage(ctx) },
        BunnyPage(
            "games", scroll = { GamesWorld.scroll(it, fromSwipe = false) },
            swipe = { GamesWorld.scroll(it, fromSwipe = true) },
            vertical = { GamesWorld.vertical() },
            locked = { GamesWorld.locked() }, ownsSwipes = { GamesWorld.playing() },
        ) { ctx -> GamesSection(ctx) },
        BunnyPage("calculator") { ctx -> com.bunnyos.calc.CalcPage(ctx.active) },
        BunnyPage(LITTLE_NOTES_PAGE_ID, scroll = LittleNotesDeck::step) { ctx -> LittleNotes(ctx.active) },
        BunnyPage("steps", vertical = { Vertical(com.bunnyos.steps.StepsView.entries.size, stepsPage.intValue) }) { ctx ->
            StepsPage(ctx.active) { stepsPage.intValue = it }
        },
        BunnyPage("heart", vertical = { Vertical(2, heartPage.intValue) }) { ctx ->
            HeartPage(ctx.active) { heartPage.intValue = it }
        },
    ) + (if (com.bunnyos.BuildConfig.DEBUG || com.bunnyos.talk.TalkApi.configured()) listOf(BunnyPage("bunnytalk") { ctx -> com.bunnyos.talk.TalkPage(ctx) }) else emptyList())

    /** The clock (the watch face) is home: what she sees on waking, after a timeout and on going back. The Friend is one step on. */
    const val HOME = 0
}
