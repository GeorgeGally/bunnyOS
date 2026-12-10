package com.bunnyos.compass

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import com.bunnyos.BuildConfig

/**
 * Standalone entry point for the compass:
 * `adb shell am start -n com.bunnyos/.compass.CompassActivity`.
 *
 * Debug builds accept `--ef heading <degrees>` to pin the heading and `--ez calibrate true`
 * to force the calibration hint, so screenshots do not depend on emulator sensor fusion.
 */
class CompassActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pinned = if (BuildConfig.DEBUG && intent.hasExtra(EXTRA_HEADING)) intent.getFloatExtra(EXTRA_HEADING, 0f) else null
        val forceHint = BuildConfig.DEBUG && intent.getBooleanExtra(EXTRA_CALIBRATE, false)
        setContent {
            if (pinned == null && !forceHint) {
                CompassScreen()
            } else {
                val reading by rememberHeading()
                CompassFace(heading = pinned ?: reading.heading, lowAccuracy = forceHint || reading.lowAccuracy)
            }
        }
    }

    private companion object {
        const val EXTRA_HEADING = "heading"
        const val EXTRA_CALIBRATE = "calibrate"
    }
}
