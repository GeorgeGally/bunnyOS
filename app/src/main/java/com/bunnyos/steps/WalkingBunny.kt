package com.bunnyos.steps

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.bunnyos.R
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
internal fun WalkingBunny(active: Boolean, modifier: Modifier = Modifier) {
    val sheet = ImageBitmap.imageResource(R.drawable.steps_walk)
    val cell = sheet.width / 6
    val owner = LocalLifecycleOwner.current
    var frame by remember { mutableIntStateOf(0) }
    LaunchedEffect(active, owner) {
        if (active) owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(50)
                frame = (frame + 1) % 24
            }
        }
    }
    Canvas(modifier) {
        drawImage(sheet, srcOffset = IntOffset(frame % 6 * cell, frame / 6 * cell),
            srcSize = IntSize(cell, cell), dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
    }
}
