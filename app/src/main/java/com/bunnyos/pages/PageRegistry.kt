package com.bunnyos.pages

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.Composable
import com.bunnyos.LITTLE_NOTES_PAGE_ID
import com.bunnyos.LittleNotes
import com.bunnyos.LittleNotesDeck
import com.bunnyos.face.ClockPage
import com.bunnyos.face.ClockWorld
import com.bunnyos.face.ClockScene
import com.bunnyos.faces.FacesPage
import com.bunnyos.faces.FacesWorld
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
import com.bunnyos.steps.StepsPage
import com.bunnyos.zoo.ZooPage
import com.bunnyos.zoo.ZooWorld
import com.bunnyos.weather.WeatherModule
import com.bunnyos.volume.Volume
import com.bunnyos.volume.VolumePage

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
    /** The section's vertical stack, for the edge indicator; null for a single page. */
    val vertical: (() -> Vertical?)? = null,
    /** True while swipes must not leave the page (a game in play); the side button still works. */
    val locked: () -> Boolean = { false },
    val content: @Composable (PageContext) -> Unit,
)

/**
 * The sections, in side-button order. The friend is home and always first. The side button and
 * sideways swipes move between sections only, wrapping endlessly; inside a section, the crown
 * and vertical swipes move through its own looping stack (clock faces, watch faces, weather days, compass
 * pages, the music queue, the games).
 */
object PageRegistry {
    private val stepsPage = mutableIntStateOf(0)
    private val heartPage = mutableIntStateOf(0)
    val pages: List<BunnyPage> = listOf(
        BunnyPage(
            "friend", scroll = FriendHome::crown, swipe = FriendHome::swipe,
            vertical = { Vertical(2, if (FriendHome.editing) 1 else 0) },
        ) { ctx -> FriendHomePage(ctx) },
        BunnyPage(
            "clock", scroll = { ClockWorld.scroll(it) },
            vertical = { Vertical(ClockScene.FACES, ClockWorld.scene.mode) },
        ) { ctx -> ClockPage(ctx) },
        BunnyPage("faces", scroll = FacesWorld::scroll, vertical = { FacesWorld.vertical() }) { ctx -> FacesPage(ctx) },
        BunnyPage(
            "weather", vertical = { if (WeatherNav.count > 1 && !WeatherNav.picking) Vertical(WeatherNav.count, WeatherNav.index) else null },
        ) { ctx -> WeatherModule(active = ctx.active) },
        BunnyPage(
            "compass", scroll = { CompassWorld.scroll(it) },
            vertical = { Vertical(CompassWorld.LEVELS, CompassWorld.level) },
        ) { ctx -> CompassStack(ctx) },
        BunnyPage("music", scroll = { MusicWorld.scroll(it) }, vertical = { MusicWorld.vertical() }) { ctx -> MusicPage(ctx) },
        BunnyPage(
            "games", scroll = { GamesWorld.scroll(it, fromSwipe = false) },
            swipe = { GamesWorld.scroll(it, fromSwipe = true) },
            vertical = { GamesWorld.vertical() },
            locked = { GamesWorld.playing() },
        ) { ctx -> GamesSection(ctx) },
        BunnyPage(LITTLE_NOTES_PAGE_ID, scroll = LittleNotesDeck::step) { ctx -> LittleNotes(ctx.active) },
        BunnyPage("steps", vertical = { Vertical(3, stepsPage.intValue) }) { ctx ->
            StepsPage(ctx.active) { stepsPage.intValue = it }
        },
        BunnyPage("heart", vertical = { Vertical(2, heartPage.intValue) }) { ctx ->
            HeartPage(ctx.active) { heartPage.intValue = it }
        },
        BunnyPage("volume", scroll = { Volume.step(it, test = true) }) { ctx -> VolumePage(ctx) },
        BunnyPage("zoo", scroll = ZooWorld::scroll, vertical = { Vertical(5, ZooWorld.vertical()) }) { ctx -> ZooPage(ctx) },
    ) + (if (com.bunnyos.BuildConfig.DEBUG || com.bunnyos.talk.TalkApi.configured()) listOf(BunnyPage("bunnytalk") { ctx -> com.bunnyos.talk.TalkPage(ctx) }) else emptyList())

    const val HOME = 0
}
