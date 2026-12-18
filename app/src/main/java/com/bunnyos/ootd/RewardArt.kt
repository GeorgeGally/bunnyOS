package com.bunnyos.ootd

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.bunnyos.steps.Reward
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A step reward outfit on its character, small; null when the reward is not an outfit. */
internal suspend fun outfitRewardPicture(context: Context, reward: Reward): ImageBitmap? = withContext(Dispatchers.Default) {
    runCatching {
        val assets = context.applicationContext.assets
        val m = Manifest.parse(assets.open("ootd/items.json").bufferedReader().use { it.readText() })
        val wardrobe = Wardrobe(m)
        val look = wardrobe.rewardLooks().firstOrNull { it.first == reward }?.second ?: return@runCatching null
        val full = Figure(assets, m, wardrobe).compose(look)
        Bitmap.createScaledBitmap(full, 240, 240 * full.height / full.width, true).asImageBitmap()
    }.getOrNull()
}
