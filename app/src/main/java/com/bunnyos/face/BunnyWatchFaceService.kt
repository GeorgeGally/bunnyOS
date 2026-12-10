package com.bunnyos.face

import android.graphics.Canvas
import android.graphics.Rect
import android.view.SurfaceHolder
import androidx.wear.watchface.CanvasType
import androidx.wear.watchface.ComplicationSlotsManager
import androidx.wear.watchface.DrawMode
import androidx.wear.watchface.Renderer
import androidx.wear.watchface.TapEvent
import androidx.wear.watchface.TapType
import androidx.wear.watchface.WatchFace
import androidx.wear.watchface.WatchFaceService
import androidx.wear.watchface.WatchFaceType
import androidx.wear.watchface.WatchState
import androidx.wear.watchface.ComplicationSlot
import androidx.wear.watchface.style.CurrentUserStyleRepository
import java.time.ZonedDateTime
import kotlin.math.cos
import kotlin.math.sin

/**
 * The creature as a system watch face: eyes above the time, alive while the screen is awake
 * (blinks, glances at the numerals, hops on each new minute, sleepy after bedtime), and a
 * very low-power resting version in ambient that drifts to protect the panel.
 */
class BunnyWatchFaceService : WatchFaceService() {
    override suspend fun createWatchFace(
        surfaceHolder: SurfaceHolder,
        watchState: WatchState,
        complicationSlotsManager: ComplicationSlotsManager,
        currentUserStyleRepository: CurrentUserStyleRepository,
    ): WatchFace {
        val renderer = BunnyRenderer(surfaceHolder, watchState, currentUserStyleRepository)
        return WatchFace(WatchFaceType.DIGITAL, renderer).setTapListener(renderer)
    }
}

private class BunnyAssets : Renderer.SharedAssets {
    override fun onDestroy() = Unit
}

private class BunnyRenderer(
    surfaceHolder: SurfaceHolder,
    private val watchState: WatchState,
    repo: CurrentUserStyleRepository,
) : Renderer.CanvasRenderer2<BunnyAssets>(
    surfaceHolder, repo, watchState, CanvasType.HARDWARE,
    interactiveDrawModeUpdateDelayMillis = 33L,
    clearWithBackgroundTintBeforeRenderingHighlightLayer = false,
), WatchFace.TapListener {

    private val brain = FaceBrain().apply {
        watchFaceMode = true
        setClock(true, instant = true)
    }
    private val faceRenderer = FaceRenderer()
    private var lastNanos = 0L

    override suspend fun createSharedAssets() = BunnyAssets()

    override fun render(canvas: Canvas, bounds: Rect, zonedDateTime: ZonedDateTime, sharedAssets: BunnyAssets) {
        val hour = zonedDateTime.hour + zonedDateTime.minute / 60f
        val h12 = if (zonedDateTime.hour % 12 == 0) 12 else zonedDateTime.hour % 12
        val text = "$h12:" + zonedDateTime.minute.toString().padStart(2, '0')
        val size = bounds.width().toFloat()
        if (renderParameters.drawMode == DrawMode.AMBIENT) {
            lastNanos = 0L
            val m = zonedDateTime.toEpochSecond() / 60
            // Always drift: the panel is OLED whether or not the platform asks for protection.
            val dx = (sin(m * 0.7) * 1.6).toFloat()
            val dy = (cos(m * 1.3) * 1.6).toFloat()
            faceRenderer.draw(canvas, size, brain, text, ambient = true, driftX = dx, driftY = dy)
            return
        }
        val now = System.nanoTime()
        val dt = if (lastNanos == 0L) 0.016f else ((now - lastNanos) / 1e9f).coerceAtMost(0.1f)
        lastNanos = now
        brain.hour = hour
        brain.setClock(true)
        brain.update(dt, zonedDateTime.hour * 60 + zonedDateTime.minute)
        val colon = 0.55f + 0.45f * (0.5f + 0.5f * cos(zonedDateTime.nano / 1e9f * 2f * Math.PI.toFloat()))
        faceRenderer.draw(canvas, size, brain, text, colonAlpha = colon)
    }

    override fun renderHighlightLayer(canvas: Canvas, bounds: Rect, zonedDateTime: ZonedDateTime, sharedAssets: BunnyAssets) = Unit

    override fun onTapEvent(tapType: Int, tapEvent: TapEvent, complicationSlot: ComplicationSlot?) {
        if (tapType != TapType.UP) return
        val w = surfaceHolder.surfaceFrame.width().toFloat().coerceAtLeast(1f)
        val h = surfaceHolder.surfaceFrame.height().toFloat().coerceAtLeast(1f)
        val nx = tapEvent.xPos / w * 2f - 1f
        val ny = tapEvent.yPos / h * 2f - 1f
        brain.touch(nx, ny)
        brain.release()
        brain.tap(0)
    }
}
