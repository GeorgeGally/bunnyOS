package com.bunnyos

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.ambient.AmbientLifecycleObserver
import com.bunnyos.face.AmbientClock
import com.bunnyos.face.ClockWorld
import com.bunnyos.face.Expression
import com.bunnyos.face.FaceWorld
import com.bunnyos.face.ReelRecorder
import com.bunnyos.pages.PageContext
import com.bunnyos.pages.Once
import com.bunnyos.pages.PageNav
import com.bunnyos.pages.keepInPage
import com.bunnyos.pages.PageRequest
import com.bunnyos.pages.PageRegistry
import com.bunnyos.pages.PressFling
import com.bunnyos.pages.PressViewConfiguration
import com.bunnyos.pages.Vertical
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.first
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class MainActivity : ComponentActivity() {
    private var ambient by mutableStateOf(false)
    private var ambientTick by mutableLongStateOf(0L)
    private var showDiagnostics by mutableStateOf(false)
    /** Incremented to ask the pager for the next app (side button). */
    private var nextAppRequest by mutableLongStateOf(0L)
    private val nextAppOnce = Once()
    /** Resumed and focused: a slide started now is actually seen, not hidden behind a system transition. */
    private var interactive by mutableStateOf(false)
    /** Started, so seen or about to be: the pages and everything they run are composed only then. */
    private var started by mutableStateOf(false)
    private var foreground = false
    private var lastHomeAt = 0L
    /** Crown rotation in pixels, positive = forward (scroll down). */
    private val crown = MutableSharedFlow<Float>(extraBufferCapacity = 64)

    /** The screen went off with bunnyOS in front: the next look at the watch starts on home. Ambient is not entered on a quick off and on. */
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = PageNav.start(com.bunnyos.location.WalkService.walking)
    }

    private val ambientObserver = AmbientLifecycleObserver(
        this,
        object : AmbientLifecycleObserver.AmbientLifecycleCallback {
            override fun onEnterAmbient(ambientDetails: AmbientLifecycleObserver.AmbientDetails) {
                ambient = true
                ambientTick++
                // the next look at the watch starts on home
                PageNav.start(com.bunnyos.location.WalkService.walking)
            }

            override fun onUpdateAmbient() { ambientTick++ }

            override fun onExitAmbient() {
                ambient = false
                holdAwake()
                ClockWorld.woke()
                FaceWorld.brain.blinkNow()
                com.bunnyos.friends.FriendWorld.brain.wake()
            }
        }
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycle.addObserver(ambientObserver)
        ClockWorld.context = applicationContext
        // the chosen face loads now, before the clock is swiped to, and until it has the clock shows no dial instead
        com.bunnyos.faces.FacesWorld.expect(applicationContext, ClockWorld.scene)
        lifecycleScope.launch { com.bunnyos.faces.FacesWorld.wear(applicationContext, ClockWorld.scene) }
        com.bunnyos.music.MusicWorld.init(applicationContext)
        com.bunnyos.volume.Volume.init(applicationContext)
        setImmersive()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { goHome() }
        })
        PageNav.start(com.bunnyos.location.WalkService.walking)
        // an activity built again, or reopened from recents, carries the intent of an older start
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) {
            applyDemoExtras(intent)
            sayAloud(intent)
            openLittleNotes(intent)
            if (intent.action == OPEN_CLOCK) showClock()
            if (intent.action == OPEN_BUNNYTALK) { playIfAsked(intent); showBunnyTalk() }
        }
        com.bunnyos.settings.ScreenGlow.init(applicationContext)
        setContent {
            // the always-on clock keeps the system's own dim light
            val glow = com.bunnyos.settings.ScreenLogic.window(com.bunnyos.settings.ScreenGlow.own.takeUnless { ambient })
            LaunchedEffect(glow) { window.attributes = window.attributes.apply { screenBrightness = glow } }
            Box(Modifier.fillMaxSize()) {
                // stopped (behind the charging screen, an alarm, the PIN pad, or a second instance of bunnyOS) the
                // pages are not composed at all: their animations and polling loops ran on unseen and drained the battery
                if (ambient) AmbientClock(ambientTick)
                else if (started) Home(nextAppRequest, nextAppOnce, PageNav.request, interactive, crown, showDiagnostics, ::goHome)
                com.bunnyos.volume.VolumeIndicator()
                if (!ambient) com.bunnyos.track.TrackIntro()
                com.bunnyos.alarms.RingingLayer()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        started = true
        registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF))
        com.bunnyos.face.SleepClock.hold(this)
    }

    override fun onResume() {
        super.onResume()
        holdAwake()
        // left the charging screen for bunnyOS: it stays over Google's until a frame of ours is on the screen
        window.decorView.post { android.view.Choreographer.getInstance().postFrameCallback { com.bunnyos.charging.ChargingTrigger.appShown() } }
        ClockWorld.woke()
        foreground = true
        lastInFrontAt = Long.MAX_VALUE
        setImmersive()
        interactive = hasWindowFocus()
        com.bunnyos.talk.TalkSignals.focused.value = interactive
        com.bunnyos.find.FindRingService.checkSoon(applicationContext)
        com.bunnyos.track.TrackWorld.looked(applicationContext)
        com.bunnyos.volume.Volume.enforce()
        com.bunnyos.game.GamesCurfew.refresh()
        com.bunnyos.game.GamesCurfew.syncSoon(applicationContext, 60_000)
        // what day it is, for the special days; the settings are decrypted, so not here on the main thread
        Thread { com.bunnyos.occasions.OccasionWorld.refresh(applicationContext) }.start()
    }

    override fun onPause() {
        super.onPause()
        interactive = false
        com.bunnyos.talk.TalkSignals.focused.value = false
        lastInFrontAt = SystemClock.uptimeMillis()
    }

    /**
     * Wear's own "ungaze" puts the screen to sleep the moment the wrist turns a little, often a second or two after a
     * press or a tap, whatever the screen timeout (the watch ignores ungaze_sleep_enabled). A touch, a key or a wake
     * keeps the screen on for [AWAKE_HOLD_MS] after it; then the watch's own timeout and ungaze decide again.
     */
    private val awake = android.os.Handler(android.os.Looper.getMainLooper())
    private val letSleep = Runnable { window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }

    private fun holdAwake() {
        if (!started || ambient) return
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        awake.removeCallbacks(letSleep)
        awake.postDelayed(letSleep, AWAKE_HOLD_MS)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN || ev.actionMasked == MotionEvent.ACTION_UP) holdAwake()
        return super.dispatchTouchEvent(ev)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        holdAwake()
        return super.dispatchKeyEvent(event)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        interactive = hasFocus && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
        com.bunnyos.talk.TalkSignals.focused.value = interactive
    }

    override fun onStop() {
        super.onStop()
        started = false
        awake.removeCallbacks(letSleep)
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        foreground = false
        unregisterReceiver(screenOff)
        com.bunnyos.face.SleepClock.letGo(this)
        // stopped by the screen going dark, perhaps before the broadcast came
        if (!getSystemService(PowerManager::class.java).isInteractive) PageNav.start(com.bunnyos.location.WalkService.walking)
        com.bunnyos.face.SpeakingClock.cancel("app stopped")
    }

    /**
     * Side button, short press only: next app. Key-down is never consumed and long presses are
     * never tracked, so a long press always reaches the system (power menu / Assistant).
     */
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (isSideButton(keyCode)) {
            val held = event.eventTime - event.downTime
            Log.i(TAG, "side button up: $keyCode held ${held}ms canceled=${event.isCanceled}")
            if (!event.isCanceled && held < LONG_PRESS_MS) {
                nextPage()
                return true
            }
        }
        return super.onKeyUp(keyCode, event)
    }

    /**
     * The crown arrives as a rotary-encoder scroll. Reading it here, before focus dispatch, means
     * it works whichever page is showing and whatever that page has focused.
     */
    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        holdAwake()
        if (ev.action == MotionEvent.ACTION_SCROLL && ev.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)) {
            val px = -ev.getAxisValue(MotionEvent.AXIS_SCROLL) * ViewConfiguration.get(this).scaledVerticalScrollFactor
            if (BuildConfig.DEBUG) Log.d(TAG, "crown $px")
            crown.tryEmit(px)
            // pages that own a rotary handler (weather's day pager) get the event too
            super.dispatchGenericMotionEvent(ev)
            return true
        }
        return super.dispatchGenericMotionEvent(ev)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            com.bunnyos.volume.Volume.step(if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) 1 else -1)
            return true
        }
        if (isSideButton(keyCode)) Log.i(TAG, "side button down: $keyCode repeat=${event.repeatCount}")
        return super.onKeyDown(keyCode, event)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        setImmersive()
        if (intent.action == OPEN_CLOCK) { showClock(); return }
        if (intent.action == OPEN_BUNNYTALK) { playIfAsked(intent); showBunnyTalk(); return }
        // On the watch a press of the crown reaches bunnyOS as a HOME intent from the system. If bunnyOS
        // is already in front, that means "next app".
        // the button-protection service says which it means; it has to bring bunnyOS back over Recents either way
        intent.getStringExtra(OPEN_PAGE)?.let { PageNav.jump(it); return }
        if (intent.hasExtra(NEXT_PAGE)) { if (intent.getBooleanExtra(NEXT_PAGE, false)) nextPage(); return }
        // started again from the watch face or the app list; an extra or action below may still name a page
        // (already in front, the system pauses us only for a moment to hand this over; onStop can come late)
        val inFront = foreground && SystemClock.uptimeMillis() - lastInFrontAt < HANDOVER_MS
        if (!inFront) PageNav.start(com.bunnyos.location.WalkService.walking)
        val isHome = intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)
        if (isHome && inFront && SystemClock.uptimeMillis() - lastHomeAt > 250) {
            lastHomeAt = SystemClock.uptimeMillis()
            // a press of the crown (the watch sends it as HOME): the next app, as ever
            Log.i(TAG, "home intent while in front: next app")
            nextPage()
        }
        applyDemoExtras(intent)
        sayAloud(intent)
        openLittleNotes(intent)
    }

    /**
     * Debug-only test aid with no on-screen control (release builds ignore it, so no app can put words in the Friend's mouth):
     * `adb shell am start -n com.bunnyos/.MainActivity --es say "Hello" [--es friend bear]`
     * opens the Friend home and speaks exactly that text through the Friend's own voice with the mouth moving.
     * It uses no microphone and no network, and the friend extra changes the saved Friend (the old one is logged).
     */
    private fun sayAloud(intent: Intent) {
        if (!BuildConfig.DEBUG) return
        val text = intent.getStringExtra("say")?.trim().orEmpty()
        if (text.isEmpty()) return
        intent.getStringExtra("friend")?.let { name ->
            val animal = com.bunnyos.friends.Animal.values().firstOrNull { it.name.equals(name.trim(), true) }
            val now = com.bunnyos.friends.FriendStore.get(applicationContext)
            if (animal != null && animal != now.current) {
                Log.i(TAG, "say: friend was ${now.current.name}")
                com.bunnyos.friends.FriendStore.set(applicationContext, now.copy(current = animal))
            }
        }
        goHome()
        com.bunnyos.voice.VoiceWorld.requestSay(text)
    }

    /**
     * Debug-only Friend voice test hooks (see docs/voice-testing.md):
     *   --es voiceurl https://host --es voicetoken T   voice on, gateway and token for this run (memory only)
     *   --es voicenames "Test Child,Nicky"             names as the parent would set them, for the greeting
     *   --ez voiceoff true                             voice off, as when a parent has not switched it on
     *   --es talkid ID --es talktoken T                pairs the watch to the BunnyTalk origin it was built with (tools/voice/e2e-voice-sync.sh)
     *   --ez songsnow true|false                       the parent-songs push arrived, with or without Send now
     * To type a sentence instead of speaking it use the debug receiver:
     *   adb shell am broadcast -n <pkg>/com.bunnyos.voice.VoiceDebugReceiver --es text "a child sentence"
     */
    private fun applyVoiceExtras(intent: Intent) {
        val talkId = intent.getStringExtra("talkid"); val talkToken = intent.getStringExtra("talktoken")
        if (talkId != null && talkToken != null) com.bunnyos.talk.TalkStore(this).setIdentity(com.bunnyos.talk.TalkIdentity(talkId, talkToken))
        // as if the music push arrived: --ez songsnow true is a parent's Send now (tools/voice/e2e-music.sh)
        if (intent.hasExtra("songsnow")) com.bunnyos.music.SongSync.onPush(this, intent.getBooleanExtra("songsnow", false))
        if (intent.getBooleanExtra("voiceoff", false)) {
            com.bunnyos.voice.VoiceSettings.debugOverride = com.bunnyos.voice.VoiceConfig.OFF
        } else if (intent.hasExtra("voicetoken")) {
            val url = com.bunnyos.voice.VoiceConfig.cleanUrl(intent.getStringExtra("voiceurl")) ?: intent.getStringExtra("voiceurl")
            com.bunnyos.voice.VoiceSettings.debugOverride =
                com.bunnyos.voice.VoiceConfig(true, url, intent.getStringExtra("voicetoken"),
                    com.bunnyos.voice.VoiceConfig.cleanNames(intent.getStringExtra("voicenames").orEmpty().split(',')))
        }
    }

    /**
     * Debug-only staging of the special days (release builds ignore it):
     *   --es occasiondate 2026-12-25     the day the watch pretends it is; "" for the real day
     *   --es birthday 17-6-2019          day-month[-year] as a parent would set it; "" for none (an invented date, memory only)
     *   --ez occasionsoff true           as when a parent has the special touches off
     *   --ez occasionreset true          forget today's greeting, eggs and hat choice
     *   --ez occasionsurprise true       the hat's hidden surprise, as after three taps
     */
    private fun applyOccasionExtras(intent: Intent) {
        val world = com.bunnyos.occasions.OccasionWorld
        val settings = com.bunnyos.occasions.OccasionSettings
        var changed = false
        intent.getStringExtra("occasiondate")?.let { world.dateOverride = runCatching { java.time.LocalDate.parse(it) }.getOrNull(); changed = true }
        if (intent.hasExtra("birthday") || intent.hasExtra("occasionsoff")) {
            val now = settings.debugOverride ?: com.bunnyos.occasions.OccasionConfig.DEFAULT
            val parts = intent.getStringExtra("birthday")?.split('-')?.mapNotNull { it.toIntOrNull() }
            val birthday = if (parts == null) now.birthday else if (parts.size < 2) null else com.bunnyos.occasions.Birthday.of(parts[0], parts[1], parts.getOrNull(2))
            settings.debugOverride = com.bunnyos.occasions.OccasionConfig(!intent.getBooleanExtra("occasionsoff", !now.enabled), birthday)
            changed = true
        }
        if (intent.getBooleanExtra("occasionreset", false)) { world.forget(applicationContext); changed = true }
        if (changed) Thread { world.refresh(applicationContext) }.start()
        if (intent.getBooleanExtra("occasionsurprise", false)) world.surprised()
    }

    /** A press of the crown: the same slide as a swipe to the left. A ringing alarm or timer covers the pages, so nothing turns behind it. */
    private fun nextPage() {
        if (com.bunnyos.alarms.AlarmPlaybackService.ringing != null || com.bunnyos.alarms.TimerRingService.state.audible) return
        nextAppRequest++
    }

    private fun goHome() {
        PageNav.open(PageRegistry.HOME)
    }

    private fun openLittleNotes(intent: Intent) {
        if (intent.action != OPEN_LITTLE_NOTES) return
        LittleNotesDeck.reset()
        PageNav.open(LITTLE_NOTES_PAGE_ID)
    }

    internal fun showClock() {
        PageNav.open("clock")
    }

    internal fun openWalkie() = showBunnyTalk()

    private fun playIfAsked(intent: Intent) {
        if (intent.getBooleanExtra(EXTRA_PLAY, false)) com.bunnyos.talk.TalkUnread.playFirst.value = true
    }

    private fun showBunnyTalk() {
        com.bunnyos.talk.TalkSignals.changed()
        PageNav.open("bunnytalk")
    }

    private fun isSideButton(keyCode: Int) = keyCode == KeyEvent.KEYCODE_STEM_PRIMARY ||
        keyCode == KeyEvent.KEYCODE_STEM_1 || keyCode == KeyEvent.KEYCODE_STEM_2 || keyCode == KeyEvent.KEYCODE_STEM_3

    /**
     * Debug-only staging for screenshots and review renders, e.g.
     * `adb shell am start -n com.bunnyos/.MainActivity --es pose love --ei page 0`
     * `adb shell am start -n com.bunnyos/.MainActivity --ei page 1 --ef time 10.15`
     */
    private fun applyDemoExtras(intent: Intent) {
        if (!BuildConfig.DEBUG) return
        val brain = FaceWorld.brain
        applyVoiceExtras(intent)
        applyOccasionExtras(intent)
        intent.getStringExtra("walkie")?.let { id ->
            // staging: "walkie" = fake unread message id; "alert" = hour of day for the arrival alert
            com.bunnyos.talk.TalkUnread.tracker.arrived(id)
            if (intent.hasExtra("alert")) com.bunnyos.talk.TalkAlert.post(this, id, intent.getIntExtra("alert", 12))
        }
        // staging: "notice" = parent-a, parent-b or both (comma), "noticecount" = how many notes; shows the up-front notice
        intent.getStringExtra("notice")?.let { from ->
            val n = intent.getIntExtra("noticecount", 1).coerceIn(1, 9)
            val due = com.bunnyos.talk.TalkDue((1..n).map { "00000000-0000-0000-0000-00000000000$it" },
                from.split(",").filter { it.startsWith("parent-") }.toSet())
            due.ids.forEach { com.bunnyos.talk.TalkUnread.tracker.arrived(it) }
            window.decorView.postDelayed({ com.bunnyos.talk.TalkNotice.show(applicationContext, due) }, intent.getLongExtra("noticedelay", 0L))
        }
        intent.getStringExtra("pose")?.let { name ->
            Expression.byName(name)?.let { e ->
                brain.autonomous = false
                brain.puppet = true
                brain.show(e)
            }
        }
        if (intent.getBooleanExtra("live", false)) {
            brain.autonomous = true
            brain.puppet = false
            FaceWorld.hourOverride = null
            ClockWorld.timeOverride = null
        }
        if (intent.hasExtra("hour")) FaceWorld.hourOverride = intent.getFloatExtra("hour", 12f).takeIf { it >= 0f }
        if (intent.hasExtra("time")) ClockWorld.timeOverride = intent.getFloatExtra("time", 10f).takeIf { it >= 0f }
        if (intent.hasExtra("clockmode")) ClockWorld.scene.mode = intent.getIntExtra("clockmode", 0).coerceIn(0, com.bunnyos.face.ClockScene.FACES - 1)
        if (intent.hasExtra("compasslevel")) com.bunnyos.location.CompassWorld.level = intent.getIntExtra("compasslevel", 0).coerceIn(0, 2)
        if (intent.getBooleanExtra("speakprobe", false)) com.bunnyos.face.SpeakingClock.probe(applicationContext, intent.getFloatExtra("speakrate", 1f), intent.getFloatExtra("speakpitch", 1f), intent.getBooleanExtra("speakdirect", false))
        if (intent.hasExtra("game")) com.bunnyos.game.GamesWorld.show(intent.getIntExtra("game", 0))
        // pretend clock and limits for the games curfew: --es gamesclock 2026-12-18T18:59:50 (runs on from there; "off" = the real one)
        // and --es gameslimits '<the GET games answer>' ("off" = the defaults)
        intent.getStringExtra("gameslimits")?.let { com.bunnyos.game.GamesCurfew.debugLimits(applicationContext, it) }
        intent.getStringExtra("gamesclock")?.let { com.bunnyos.game.GamesCurfew.debugClock(it) }
        intent.getStringExtra("moonshot")?.let { com.bunnyos.game.MoonshotWorld.debugStage(it) }
        intent.getStringExtra("ski")?.let { com.bunnyos.game.SkiWorld.debugStage(it) }
        intent.getStringExtra("race")?.let { com.bunnyos.game.RaceWorld.debugStage(it) }
        intent.getStringExtra("hop")?.let { com.bunnyos.game.HopWorld.debugStage(it) }
        intent.getStringExtra("maze")?.let { com.bunnyos.game.MazeWorld.debugStage(it) }
        intent.getStringExtra("noughts")?.let { com.bunnyos.game.NoughtsWorld.debugStage(it) }
        // the calculator with keys already pressed: --es calc "12+34=" (x times, / divide, c clear)
        intent.getStringExtra("calc")?.let { com.bunnyos.calc.CalcWorld.debugStage(it) }
        if (intent.getBooleanExtra("drawdemo", false)) com.bunnyos.location.DrawWorld.demoHeart()
        // steps staging: "steps" = today's count; "wear" = "HAT:FLOWER_CROWN" etc. on the Friend; "picker" = open the Friend's editor on a ring
        if (intent.hasExtra("steps")) com.bunnyos.steps.StepHistoryStore.get(this).debugSet(intent.getLongExtra("steps", 0))
        intent.getStringExtra("wear")?.let { com.bunnyos.friends.FriendHome.debugWear(applicationContext, it) }
        intent.getStringExtra("picker")?.let { com.bunnyos.friends.FriendHome.debugPicker(it) }
        // staging the Water's asleep options: a wave, b wave and fish, c no water
        intent.getStringExtra("waterasleep")?.let { com.bunnyos.faces.AsleepWater.style = it }
        if (intent.hasExtra("ambient")) { ambient = intent.getBooleanExtra("ambient", false); ambientTick++ }
        if (intent.hasExtra("volume")) com.bunnyos.volume.Volume.set(intent.getIntExtra("volume", 4))
        if (intent.hasExtra("page")) {
            PageNav.open(intent.getIntExtra("page", 0).coerceIn(0, PageRegistry.pages.size - 1))
        }
        // --es settings BLUETOOTH opens that setting, below the Friend's options
        intent.getStringExtra("settings")?.let { name -> com.bunnyos.settings.SettingsStep.entries.firstOrNull { it.name == name }?.let(com.bunnyos.settings.SettingsNav::open) }
        if (intent.getStringExtra("settings") == "JOIN") com.bunnyos.settings.SettingsNav.network(
            com.bunnyos.settings.WifiItem("Lab net", com.bunnyos.settings.Security.PSK, 3))
        showDiagnostics = intent.getBooleanExtra("diagnostics", showDiagnostics)
        if (intent.getBooleanExtra("reel", false)) Thread { ReelRecorder.renderReel(applicationContext) }.start()
        if (intent.getBooleanExtra("poses", false)) Thread { ReelRecorder.renderPoses(applicationContext) }.start()
        if (intent.getBooleanExtra("loops", false)) Thread { ReelRecorder.renderLoops(applicationContext) }.start()
        com.bunnyos.music.MusicWorld.applyDemoExtras(intent)
        if (intent.getBooleanExtra("facepreviews", false)) Thread { com.bunnyos.face.WatchFaceAssets.previews(applicationContext) }.start()
        if (intent.getBooleanExtra("wffassets", false)) Thread { com.bunnyos.face.WatchFaceAssets.export(applicationContext) }.start()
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

    companion object {
        /** When bunnyOS was last on screen ([Long.MAX_VALUE] while it is): the side button is only ours then. */
        @Volatile
        var lastInFrontAt = 0L
            private set

        private const val NEXT_PAGE = "nextapp"

        /** Brings bunnyOS back over the watch's own screen, on the page it was left on or, with [nextPage], sliding to the next. */
        internal fun backInFront(context: Context, nextPage: Boolean): Intent = Intent(context, MainActivity::class.java)
            .putExtra(NEXT_PAGE, nextPage)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_NO_ANIMATION)

        private const val OPEN_PAGE = "openpage"

        /** Brings bunnyOS back in front, straight on page [id] (the music player or the Friend, from a double press of the crown). */
        internal fun openPage(context: Context, id: String): Intent = backInFront(context, nextPage = false).putExtra(OPEN_PAGE, id)

        internal const val OPEN_LITTLE_NOTES = "com.bunnyos.OPEN_LITTLE_NOTES"
        internal const val OPEN_CLOCK = "com.bunnyos.OPEN_CLOCK"
        internal const val OPEN_BUNNYTALK = "com.bunnyos.OPEN_BUNNYTALK"
        /** With [OPEN_BUNNYTALK]: go straight to the voice message that waits, and play it (the walkie notification). */
        internal const val EXTRA_PLAY = "play"
        private const val TAG = "bunnyOS.nav"
        private const val LONG_PRESS_MS = 450L
        private const val HANDOVER_MS = 1000L
    }
}

/** How far the crown turns for one step: one firm flick, not a brush. */
private const val CROWN_STEP_PX = 90f
/** After a step the crown rests this long, so a flick that keeps spinning still moves only one step. */
private const val CROWN_COOLDOWN_MS = 350L

/**
 * The apps in an endless horizontal pager over [PageRegistry]: a long run of virtual pages mapped
 * onto the registry by modulo, starting in the middle, so swiping or pressing on past the last app
 * slides straight into the first (and back), for any number of apps.
 * Side button: next app. Crown: one scroll step inside the app per detent.
 * Swipes: horizontal moves between apps both ways; vertical does what the crown does.
 */
@Composable
private fun Home(
    nextAppRequest: Long,
    nextAppOnce: Once,
    pageRequest: PageRequest,
    interactive: Boolean,
    crown: SharedFlow<Float>,
    showDiagnostics: Boolean,
    goHome: () -> Unit,
) {
    val pages = PageRegistry.pages
    val n = pages.size
    val middle = VIRTUAL_PAGES / 2 - (VIRTUAL_PAGES / 2) % n
    // not saveable: an app the system rebuilds opens on home, not on the page it was killed on. Kept while bunnyOS is
    // only stopped (the pages are not composed then), so it comes back on the page it left
    val pager = remember { PagerState(keptPage ?: (middle + PageRegistry.HOME)) { VIRTUAL_PAGES } }
    DisposableEffect(pager) { onDispose { keptPage = pager.currentPage } }
    val canSlide = rememberUpdatedState(interactive)
    /** Wait until the window is in front and focused, so the slide is not hidden behind a system transition. */
    suspend fun whenSeen() = snapshotFlow { canSlide.value }.first { it }
    /** The nearest virtual page showing app `app`. */
    fun nearest(app: Int): Int {
        val here = pager.currentPage
        val base = here - here.mod(n) + app
        return listOf(base - n, base, base + n).minBy { abs(it - here) }
    }
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    // done once within half a pixel: until the slide ends the pager takes every touch, so a press just after it would be lost
    val snappy = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow, visibilityThreshold = 0.5f)
    // button and back: a short eased slide, the same direction as swiping to the next page
    val slide = tween<Float>(SLIDE_MS, easing = FastOutSlowInEasing)
    // slides under way: the pager keeps its hands off meanwhile, so a tap on the page coming in (its splash) is not lost
    var slides by remember { mutableIntStateOf(0) }
    /**
     * Slide to [target]. The incoming page is first shown by one pixel and given two frames to
     * draw, so its first (slowest) draw happens before the eased slide starts, not in the middle.
     */
    suspend fun slideTo(target: Int) {
        val dir = (target - pager.currentPage).coerceIn(-1, 1)
        if (dir == 0) return
        slides++
        try {
            pager.scroll { scrollBy(dir.toFloat()) }
            withFrameNanos {}
            withFrameNanos {}
            pager.animateScrollToPage(target, animationSpec = slide)
        } finally {
            slides--
        }
    }

    fun scrollPage(dir: Int, fromSwipe: Boolean = false) {
        val page = pages[pager.currentPage.mod(n)]
        if (BuildConfig.DEBUG) Log.d("bunnyOS.nav", "${if (fromSwipe) "swipe" else "scroll"} ${page.id} $dir")
        (if (fromSwipe) page.swipe else page.scroll)?.let {
            it(dir)
            if (page.ticks()) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    // the settled section's lock (a game in play) and vertical stack, polled: they live in the
    // pages' own worlds, which are not all snapshot state. A few times a frame is plenty for an
    // indicator, and it keeps the UI thread asleep between frames when a page is still.
    var locked by remember { mutableStateOf(false) }
    var held by remember { mutableStateOf(false) }
    var owned by remember { mutableStateOf(false) }
    var stack by remember { mutableStateOf<Vertical?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(POLL_MS)
            val page = pages[pager.settledPage.mod(n)]
            val l = page.locked()
            if (l != locked) locked = l
            val h = page.holds()
            if (h != held) held = h
            val o = page.ownsSwipes()
            if (o != owned) owned = o
            val v = page.vertical?.invoke()
            if (v != stack) stack = v
        }
    }

    LaunchedEffect(nextAppRequest) {
        if (nextAppRequest == 0L) return@LaunchedEffect
        // always one page to the right, so the last app wraps forward to the first
        val next = pager.targetPage + 1
        whenSeen()
        if (!nextAppOnce.take(nextAppRequest)) return@LaunchedEffect
        if (BuildConfig.DEBUG) Log.d("bunnyOS.nav", "slide to ${pages[next.mod(n)].id}")
        slideTo(next)
    }
    LaunchedEffect(pageRequest) {
        if (!pageRequest.jump) whenSeen()
        if (!PageNav.take(pageRequest)) return@LaunchedEffect
        val target = nearest(pageRequest.app)
        if (pageRequest.jump) { pager.scrollToPage(target); return@LaunchedEffect }
        if (target == pager.currentPage) return@LaunchedEffect
        if (BuildConfig.DEBUG) Log.d("bunnyOS.nav", "slide to ${pages[target.mod(n)].id}")
        slideTo(target)
    }
    LaunchedEffect(pager.settledPage) {
        PageNav.showing = pages[pager.settledPage.mod(n)].id
        if (BuildConfig.DEBUG) Log.d("bunnyOS.nav", "page ${pages[pager.settledPage.mod(n)].id}")
    }
    LaunchedEffect(crown) {
        var accum = 0f
        var lastStepAt = 0L
        crown.collect { px ->
            accum += px
            val now = SystemClock.uptimeMillis()
            // the rest of a flick after a step is dropped, so one flick moves one step
            if (now - lastStepAt < CROWN_COOLDOWN_MS) { accum = 0f; return@collect }
            if (abs(accum) >= CROWN_STEP_PX) {
                val dir = if (accum > 0) 1 else -1
                accum = 0f
                lastStepAt = now
                val here = pages[pager.settledPage.mod(n)].id
                // while a Friend reply or walkie message is playing the crown is the volume; a song leaves it to the page
                if (here != "music" && !com.bunnyos.volume.Volume.onPage && com.bunnyos.volume.Volume.crownOwns(com.bunnyos.music.MusicWorld.going)) com.bunnyos.volume.Volume.step(dir)
                else scrollPage(dir)
            }
        }
    }

    val covered = pages[pager.settledPage.mod(n)].covered()
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            // where the finger has gone since it came down, for the pager to tell a sideways swipe from a wobble
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    com.bunnyos.pages.SwipeTrack.start()
                    do {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                        val d = change.position - down.position
                        com.bunnyos.pages.SwipeTrack.moved(d.x, d.y)
                    } while (change.pressed)
                }
            }
    ) {
        val touch = LocalViewConfiguration.current
        val swipeTouch = remember(touch) { PressViewConfiguration(touch) }
        val fling = PagerDefaults.flingBehavior(state = pager, snapAnimationSpec = snappy)
        CompositionLocalProvider(LocalViewConfiguration provides swipeTouch) {
            HorizontalPager(
                state = pager,
                // a game in play keeps its swipes; leave with pause, the side button or an edge swipe. A picker or
                // editor in use keeps every swipe: only the side button leaves it
                userScrollEnabled = !locked && !covered && !held && slides == 0,
                modifier = Modifier.fillMaxSize(),
                // neighbours stay composed (idle: pages only animate while active), so a button slide
                // never waits on a page being built mid-way
                beyondViewportPageCount = 1,
                flingBehavior = remember(fling) { PressFling(fling, { pager.currentPageOffsetFraction }) },
            ) { index ->
                val page = pages[index.mod(n)]
                // a game in play keeps vertical swipes too: no detector here to take a wobbling press from its buttons
                val vertical = if (page.swipe == null || owned && pager.settledPage == index) Modifier else Modifier.pointerInput(page.id) {
                    var total = 0f
                    detectVerticalDragGestures(
                        onDragStart = { total = 0f },
                        onDragEnd = {
                            // swipe up = scroll down, like turning the crown forward
                            if (total < -36f) scope.launch { scrollPage(1, fromSwipe = true) } else if (total > 36f) scope.launch { scrollPage(-1, fromSwipe = true) }
                        },
                    ) { change, dy -> change.consume(); total += dy }
                }
                // clipped, so a page that paints its whole canvas (drawColor) can not black out its neighbour mid-slide;
                // every page stands on the system colour unless it paints its own
                Box(Modifier.fillMaxSize().clipToBounds().background(Ground.color).then(vertical).keepInPage()) {
                    CompositionLocalProvider(LocalViewConfiguration provides touch) {
                        page.content(PageContext(active = pager.settledPage == index, goHome = goHome))
                        if (!page.covered()) with(com.bunnyos.occasions.Eggs) { Spot(page.id, pager.settledPage == index) }
                    }
                }
            }
        }
        if (locked && !held) EdgeSwipe { dir -> scope.launch { slideTo(pager.currentPage + dir) } }
        // a game in play owns the whole dial
        if (!locked && !covered) stack?.let { VerticalIndicator(it) }
        if (BuildConfig.DEBUG && showDiagnostics) Diagnostics(pager)
    }
}

/**
 * While a game is in play, sideways swipes belong to the game; a deliberate swipe that starts on
 * the very edge of the screen still moves to the next or previous section.
 */
@Composable
private fun EdgeSwipe(onSwipe: (dir: Int) -> Unit) {
    Box(Modifier.fillMaxSize()) {
        for (side in listOf(-1, 1)) {
            Box(
                Modifier
                    .align(if (side < 0) Alignment.CenterStart else Alignment.CenterEnd)
                    .fillMaxHeight()
                    .fillMaxWidth(EDGE_FRACTION)
                    .pointerInput(side) {
                        var total = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { total = 0f },
                            onDragEnd = { if (abs(total) > EDGE_SWIPE_PX) onSwipe(if (total < 0) 1 else -1) },
                        ) { change, dx -> change.consume(); total += dx }
                    }
            )
        }
    }
}

/**
 * Inside a section with more than one vertical page: a short column of pills at three o'clock,
 * inset from the round edge. The current page's pill is longer; it moves the short way round
 * when the stack loops.
 */
@Composable
private fun VerticalIndicator(v: Vertical) {
    if (v.count < 2) return
    // follow the index around the loop, so the last page hands over to the first without a jump
    val goal = remember { mutableIntStateOf(v.index) }
    val cur = goal.intValue
    val wanted = com.bunnyos.pages.Loop.nearest(cur, v.index, v.count)
    if (wanted != cur) goal.intValue = wanted
    val pos by androidx.compose.animation.core.animateFloatAsState(goal.intValue.toFloat(), spring(dampingRatio = 0.8f, stiffness = 300f), label = "vertical-indicator")
    Canvas(Modifier.fillMaxSize()) {
        val r = size.minDimension / 2f
        val c = Offset(size.width / 2f, size.height / 2f)
        val ring = r * 0.93f
        val step = 4.6f
        val start = 90f - (v.count - 1) * step / 2f
        for (i in 0 until v.count) {
            val d = abs(com.bunnyos.pages.Loop.distance(i, pos, v.count))
            val near = (1f - d).coerceIn(0f, 1f)
            val deg = start + i * step
            val rad = Math.toRadians(deg.toDouble())
            val x = c.x + ring * sin(rad).toFloat()
            val y = c.y - ring * cos(rad).toFloat()
            val w = r * 0.022f
            val h = r * (0.024f + 0.03f * near)
            // a faint dark halo keeps the pill readable on the cream dials as well as on black
            drawRoundRect(Color.Black.copy(alpha = 0.22f), Offset(x - w / 2f - 1.5f, y - h / 2f - 1.5f), Size(w + 3f, h + 3f), CornerRadius(w / 2f + 1.5f))
            drawRoundRect(Color(0xFFFFF6EA).copy(alpha = 0.35f + 0.6f * near), Offset(x - w / 2f, y - h / 2f), Size(w, h), CornerRadius(w / 2f))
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
            text = "app ${PageRegistry.pages[pager.currentPage.mod(PageRegistry.pages.size)].id} · ${FaceWorld.brain.expression.label}\nRAM $freeMemory MB · battery $battery%",
            modifier = Modifier.padding(top = 40.dp),
            style = TextStyle(color = Color.White, fontSize = 10.sp, textAlign = TextAlign.Center)
        )
    }
}

/** Virtual pages behind the endless pager; far more than anyone will ever swipe through. */
private const val VIRTUAL_PAGES = 100_000
/** The page Home was on when it was last taken out of composition, while bunnyOS lives on. */
private var keptPage: Int? = null
/** How long a touch, a key or a wake keeps the screen on, against Wear's ungaze. */
private const val AWAKE_HOLD_MS = 10_000L
/** Width of the edge strips that still swipe between sections while a game is in play. */
private const val EDGE_FRACTION = 0.1f
private const val EDGE_SWIPE_PX = 48f
/** Length of the button and back slide. */
private const val SLIDE_MS = 320
/** How often the settled page's lock and vertical stack are re-read. */
private const val POLL_MS = 50L

