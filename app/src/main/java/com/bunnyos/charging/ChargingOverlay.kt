package com.bunnyos.charging

import android.content.Context
import android.graphics.PixelFormat
import android.os.PowerManager
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/** One full-screen [ChargingScreen] window above all activities. Used once: [show], then [hide]. */
internal class ChargingOverlay(
    private val context: Context,
    type: Int,
    wake: Boolean,
    private val onExit: () -> Unit,
) : SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry get() = saved.savedStateRegistry

    private val windows = context.getSystemService(WindowManager::class.java)
    private val view = ComposeView(context)

    /** With the watch screen off the light goes out, the Friend holds still and the clock moves once a minute. */
    var awake by mutableStateOf(context.getSystemService(PowerManager::class.java).isInteractive)
        private set
    private var torch by mutableStateOf(false)

    // The window flags for "over the lock screen" and "turn the screen on" are deprecated only for
    // activities; a plain window has no other way to ask.
    @Suppress("DEPRECATION")
    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, type,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
            (if (wake) WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON else 0),
        PixelFormat.OPAQUE,
    ).apply {
        title = "bunnyOS charging"
        screenBrightness = ChargingPolicy.NIGHT_BRIGHTNESS
    }

    fun show() {
        saved.performRestore(null)
        view.setViewTreeLifecycleOwner(this)
        view.setViewTreeSavedStateRegistryOwner(this)
        view.setContent {
            ChargingScreen(
                awake = awake,
                torch = torch,
                onTorch = { light(!torch) },
                // After the gesture: closing the window from inside its own touch handling crashes Compose.
                onExit = { view.post(onExit) },
            )
        }
        windows.addView(view, params)
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun setScreenOn(on: Boolean) {
        awake = on
        if (!on && torch) light(false)
    }

    private fun light(on: Boolean) {
        torch = on
        params.screenBrightness = if (on) ChargingPolicy.TORCH_BRIGHTNESS else ChargingPolicy.NIGHT_BRIGHTNESS
        windows.updateViewLayout(view, params)
    }

    fun hide() {
        registry.currentState = Lifecycle.State.DESTROYED
        windows.removeViewImmediate(view)
    }
}
