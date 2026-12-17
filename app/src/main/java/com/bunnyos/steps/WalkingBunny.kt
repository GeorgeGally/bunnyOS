package com.bunnyos.steps

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.bunnyos.friends.Figure
import com.bunnyos.friends.FriendFigure

/** The chosen Friend, walking on the spot while the page is live. */
@Composable
internal fun WalkingBunny(active: Boolean, modifier: Modifier = Modifier) {
    FriendFigure(modifier, Figure.WALK, active, side = 192)
}
