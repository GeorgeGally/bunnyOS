package com.bunnyos

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.ambient.AmbientLifecycleObserver
import com.bunnyos.face.AmbientFace
import com.bunnyos.face.Expression
import com.bunnyos.face.FaceWorld
import com.bunnyos.face.ReelRecorder
import com.bunnyos.pages.PageContext
import com.bunnyos.pages.PageRegistry
import kotlinx.coroutines.delay
import kotlin.math.abs

class MainActivity : ComponentActivity() {
    private var ambient by mutableStateOf(false)
    private var ambientTick by mutableLongStateOf(0L)
    private var burnIn by mutableStateOf(true)
    private var showDiagnostics by mutableStateOf(false)
    private var homeRequest by mutableLongStateOf(0L)

    private val ambientObserver = AmbientLifecycleObserver(
        this,
        object : AmbientLifecycleObserver.AmbientLifecycleCallback {
            override fun onEnterAmbient(ambientDetails: AmbientLifecycleObserver.AmbientDetails) {
                burnIn = true
                ambient = true
                ambientTick++
            }

            override fun onUpdateAmbient() { ambientTick++ }

            override fun onExitAmbient() {
                ambient = false
                homeRequest++
                FaceWorld.brain.setClock(false)
                FaceWorld.brain.blinkNow()
            }
        }
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycle.addObserver(ambientObserver)
        setImmersive()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { homeRequest++ }
        })
        applyDemoExtras(intent)
        setContent {
            if (ambient) AmbientFace(ambientTick, burnIn) else Home(homeRequest, showDiagnostics)
        }
    }

    override fun onResume() {
        super.onResume()
        setImmersive()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        setImmersive()
        applyDemoExtras(intent)
    }

    /**
     * Debug-only staging for screenshots and review renders, e.g.
     * `adb shell am start -n com.bunnyos/.MainActivity --es pose love --ef hour 22.5 --ez clock true`.
     */
    private fun applyDemoExtras(intent: Intent) {
        if (!BuildConfig.DEBUG) return
        val brain = FaceWorld.brain
        intent.getStringExtra("pose")?.let { name ->
            Expression.byName(name)?.let { e ->
                FaceWorld.frozen = true
                brain.autonomous = false
                brain.puppet = true
                brain.show(e)
            }
        }
        if (intent.getBooleanExtra("live", false)) {
            FaceWorld.frozen = false
            brain.autonomous = true
            brain.puppet = false
        }
        if (intent.hasExtra("hour")) FaceWorld.hourOverride = intent.getFloatExtra("hour", 12f).takeIf { it >= 0f }
        if (intent.hasExtra("clock")) brain.setClock(intent.getBooleanExtra("clock", false))
        if (intent.hasExtra("ambient")) { ambient = intent.getBooleanExtra("ambient", false); ambientTick++ }
        if (intent.hasExtra("page")) homeRequest = -1L - intent.getIntExtra("page", 0)
        showDiagnostics = intent.getBooleanExtra("diagnostics", showDiagnostics)
        if (intent.getBooleanExtra("reel", false)) Thread { ReelRecorder.renderReel(applicationContext) }.start()
        if (intent.getBooleanExtra("poses", false)) Thread { ReelRecorder.renderPoses(applicationContext) }.start()
    }

    @Suppress("DEPRECATION")
    private fun setImmersive() {
        window.decorView.systemUiVisibility = (
            android.view.View.SYSTEM_UI_FLAG_FULLSCREEN or
                android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            )
    }
}

/**
 * The home world: a horizontal pager over [PageRegistry]. Horizontal swipes always move
 * between pages in both directions; vertical gestures, taps and the crown belong to the page.
 * `homeRequest` > 0 springs back to the face; a negative value -1-n jumps to page n.
 */
@Composable
private fun Home(homeRequest: Long, showDiagnostics: Boolean) {
    val pages = PageRegistry.pages
    val pager = rememberPagerState(initialPage = PageRegistry.HOME) { pages.size }

    LaunchedEffect(homeRequest) {
        when {
            homeRequest > 0 -> pager.animateScrollToPage(PageRegistry.HOME, animationSpec = spring(dampingRatio = 0.82f, stiffness = 260f))
            homeRequest < 0 -> pager.scrollToPage((-1 - homeRequest).toInt().coerceIn(0, pages.size - 1))
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = 0,
            flingBehavior = PagerDefaults.flingBehavior(
                state = pager,
                snapAnimationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow),
            ),
            key = { pages[it].id },
        ) { index ->
            val active = !pager.isScrollInProgress && pager.currentPage == index
            pages[index].content(PageContext(active = active || pager.settledPage == index, ambient = false))
        }
        PageIndicator(pager, Modifier.align(Alignment.BottomCenter))
        if (BuildConfig.DEBUG && showDiagnostics) Diagnostics(pager)
    }
}

/** Three small marks near the bottom edge; visible while swiping and briefly after. */
@Composable
private fun PageIndicator(pager: PagerState, modifier: Modifier) {
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(pager) {
        snapshotFlow { pager.isScrollInProgress to pager.settledPage }.collect { (scrolling, _) ->
            if (scrolling) alpha.animateTo(1f, tween(120)) else {
                delay(1100)
                alpha.animateTo(0f, tween(420))
            }
        }
    }
    Canvas(modifier.padding(bottom = 22.dp).fillMaxSize()) {
        val a = alpha.value
        if (a <= 0.01f) return@Canvas
        val n = pager.pageCount
        val u = size.minDimension / 60f
        val pos = pager.currentPage + pager.currentPageOffsetFraction
        val gap = 3.2f * u
        val y = size.height - 1.2f * u
        val x0 = size.width / 2f - (n - 1) * gap / 2f
        for (i in 0 until n) {
            val near = (1f - abs(pos - i)).coerceIn(0f, 1f)
            val w = (1.3f + 1.6f * near) * u
            val h = 1.3f * u
            val cx = x0 + i * gap
            drawRoundRect(
                Color(0xFFFFF6EA).copy(alpha = a * (0.32f + 0.68f * near)),
                Offset(cx - w / 2f, y - h / 2f), Size(w, h), CornerRadius(h / 2f)
            )
        }
    }
}

@Composable
private fun Diagnostics(pager: PagerState) {
    val context = LocalContext.current
    val battery = context.getSystemService(android.os.BatteryManager::class.java)
        .getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
    val freeMemory = Runtime.getRuntime().freeMemory() / (1024 * 1024)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        BasicText(
            text = "page ${PageRegistry.pages[pager.currentPage].id} · ${FaceWorld.brain.expression.label}\nRAM $freeMemory MB · battery $battery%",
            modifier = Modifier.padding(top = 40.dp),
            style = TextStyle(color = Color.White, fontSize = 10.sp, textAlign = TextAlign.Center)
        )
    }
}
