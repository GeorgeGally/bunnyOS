package com.bunnyos.orbit

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.bunnyos.pages.PageContext

/** Orbit's place in the games stack: its splash shows until the game begins, and again after each visit. */
internal object OrbitWorld {
    var atSplash by mutableStateOf(true)
        private set

    fun begin() { atSplash = false }

    fun leave() { atSplash = true }
}

@Composable
internal fun OrbitPage(page: PageContext) {
    val context = LocalContext.current
    val activity = remember(context) { context.orbitActivity() }
    val lifecycle = activity?.lifecycle
    var resumed by remember(lifecycle) {
        mutableStateOf(lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true)
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed = lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }
    OrbitScreen(active = page.active && resumed)
}

private fun Context.orbitActivity(): ComponentActivity? {
    var current = this
    while (current is ContextWrapper) {
        if (current is ComponentActivity) return current
        current = current.baseContext
    }
    return null
}
