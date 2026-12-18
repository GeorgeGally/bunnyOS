package com.bunnyos.friends

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.bunnyos.Accent
import com.bunnyos.steps.Reward
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A step reward of the Friend's, drawn by itself as in the choice ring; null when the reward is not one of the Friend's. */
internal suspend fun friendRewardPicture(reward: Reward, side: Int = 168): ImageBitmap? {
    val base = Look(Animal.BUNNY, Accent.DEFAULT and 0xFFFFFF)
    val look = Hat.entries.find { it.reward == reward }?.let { base.copy(hat = it) }
        ?: Glasses.entries.find { it.reward == reward }?.let { base.copy(glasses = it) }
        ?: Accessory.entries.find { it.reward == reward }?.let { base.copy(accessory = it) }
        ?: return null
    return withContext(Dispatchers.Default) {
        val colors = FriendModel(look).iconMesh().thumbnail(side)
        Bitmap.createBitmap(colors, side, side, Bitmap.Config.ARGB_8888).asImageBitmap()
    }
}
