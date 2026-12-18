package com.bunnyos.steps

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

class StepsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        debugSteps(intent)
        setContent { StepsPage(active = true) }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        debugSteps(intent)
    }

    /** Debug builds only: `--el steps 6200` sets today's count for a test on the emulator, where no one walks. */
    private fun debugSteps(intent: android.content.Intent?) {
        if (!com.bunnyos.BuildConfig.DEBUG || intent?.hasExtra("steps") != true) return
        StepHistoryStore.get(this).debugSet(intent.getLongExtra("steps", 0))
    }
}
