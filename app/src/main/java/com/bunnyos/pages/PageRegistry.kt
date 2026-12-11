package com.bunnyos.pages

import androidx.compose.runtime.Composable
import com.bunnyos.LITTLE_NOTES_PAGE_ID
import com.bunnyos.LittleNotes
import com.bunnyos.LittleNotesDeck
import com.bunnyos.face.ClockPage
import com.bunnyos.face.ClockWorld
import com.bunnyos.face.FacePage
import com.bunnyos.face.FaceWorld
import com.bunnyos.game.StarGardenPage
import com.bunnyos.game.StarGardenWorld
import com.bunnyos.location.CompassStack
import com.bunnyos.location.CompassWorld
import com.bunnyos.music.MusicPage
import com.bunnyos.music.MusicWorld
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
    val content: @Composable (PageContext) -> Unit,
)

/**
 * The apps, in side-button order. Face is home and always first. The pager wraps endlessly,
 * so any number of entries works. Weather scrolls its own days (crown and vertical swipe).
 */
object PageRegistry {
    val pages: List<BunnyPage> = listOf(
        BunnyPage("face", scroll = { FaceWorld.brain.stepExpression(it) }) { ctx -> FacePage(ctx) },
        BunnyPage("clock", scroll = { ClockWorld.scroll(it) }) { ctx -> ClockPage(ctx) },
        BunnyPage("weather") { WeatherModule() },
        BunnyPage("compass", scroll = { CompassWorld.scroll(it) }) { ctx -> CompassStack(ctx) },
        BunnyPage("music", scroll = { MusicWorld.scroll(it) }) { ctx -> MusicPage(ctx) },
        BunnyPage("pocketmemory", scroll = { com.bunnyos.game.PocketMemoryWorld.scroll(it) }) { ctx -> com.bunnyos.game.PocketMemoryPage(ctx) },
        BunnyPage("stargarden", scroll = { StarGardenWorld.scroll(it) }) { ctx -> StarGardenPage(ctx) },
        BunnyPage(LITTLE_NOTES_PAGE_ID, scroll = LittleNotesDeck::step) { ctx -> LittleNotes(onClose = ctx.goHome) },
    )

    const val HOME = 0
}
