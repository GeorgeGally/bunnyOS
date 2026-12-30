package com.bunnyos.pages

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.BringIntoViewResponder
import androidx.compose.foundation.relocation.bringIntoViewResponder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize

/**
 * What a page asks to bring into view, cut to the page itself. A step that slides in from the side and takes the
 * crown's focus on the way asks to be shown while it is still partly off the page, and the pager answered by sliding
 * to the next app: a child pressing OK on a new alarm landed on the weather.
 */
internal fun keptInPage(asked: Rect, page: IntSize): Rect {
    val w = page.width.toFloat(); val h = page.height.toFloat()
    return Rect(asked.left.coerceIn(0f, w), asked.top.coerceIn(0f, h), asked.right.coerceIn(0f, w), asked.bottom.coerceIn(0f, h))
}

/** Each page of the pager wears this: nothing inside a page can move the pager. */
@OptIn(ExperimentalFoundationApi::class)
internal fun Modifier.keepInPage(): Modifier = composed {
    var size by remember { mutableStateOf(IntSize.Zero) }
    val responder = remember {
        object : BringIntoViewResponder {
            override fun calculateRectForParent(localRect: Rect): Rect = keptInPage(localRect, size)
            override suspend fun bringChildIntoView(localRect: () -> Rect?) {}
        }
    }
    onSizeChanged { size = it }.bringIntoViewResponder(responder)
}
