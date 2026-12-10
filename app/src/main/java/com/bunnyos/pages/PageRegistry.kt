package com.bunnyos.pages

import androidx.compose.runtime.Composable
import com.bunnyos.compass.CompassScreen
import com.bunnyos.face.ClockPage
import com.bunnyos.face.ClockWorld
import com.bunnyos.face.FacePage
import com.bunnyos.face.FaceWorld
import com.bunnyos.music.MusicPage
import com.bunnyos.music.MusicWorld

/** What the pager tells a page about its situation. */
data class PageContext(
    /** True while this page is the settled, visible page; pause work when false. */
    val active: Boolean,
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
 * The apps, in side-button order. Face is home and always first.
 * Weather stays a placeholder until its module lands; replace its entry with the module's
 * screen and give it a `scroll` that steps today → tomorrow → later days.
 */
object PageRegistry {
    val pages: List<BunnyPage> = listOf(
        BunnyPage("face", scroll = { FaceWorld.brain.stepExpression(it) }) { ctx -> FacePage(ctx) },
        BunnyPage("clock", scroll = { ClockWorld.scroll(it) }) { ctx -> ClockPage(ctx) },
        BunnyPage("weather") { ctx -> WeatherPlaceholder(ctx) },
        BunnyPage("compass") { CompassScreen() },
        BunnyPage("music", scroll = { MusicWorld.scroll(it) }) { ctx -> MusicPage(ctx) },
    )

    const val HOME = 0
}
