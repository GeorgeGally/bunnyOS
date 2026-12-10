package com.bunnyos.pages

import androidx.compose.runtime.Composable
import com.bunnyos.face.FacePage

/** What the pager tells a page about its situation. */
data class PageContext(
    /** True while this page is the settled, visible page; pause work when false. */
    val active: Boolean,
    /** True while the watch is in ambient (low-power) mode. */
    val ambient: Boolean,
)

/**
 * One full-screen page of bunnyOS. Horizontal swipes belong to the pager; everything else
 * (taps, vertical swipes, crown while active) belongs to the page.
 */
class BunnyPage(
    val id: String,
    val content: @Composable (PageContext) -> Unit,
)

/**
 * The pages of the home world, left to right. Face is home and always first.
 *
 * Weather and Compass are built as their own modules; when their branches land, replace the
 * placeholder entries with their page composables, e.g.
 * `BunnyPage("weather") { ctx -> com.bunnyos.weather.WeatherPage(ctx.active) }`.
 */
object PageRegistry {
    val pages: List<BunnyPage> = listOf(
        BunnyPage("face") { ctx -> FacePage(ctx) },
        BunnyPage("weather") { ctx -> WeatherPlaceholder(ctx) },
        BunnyPage("compass") { ctx -> CompassPlaceholder(ctx) },
    )

    const val HOME = 0
}
