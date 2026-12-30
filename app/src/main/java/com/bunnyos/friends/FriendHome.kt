package com.bunnyos.friends

import com.bunnyos.face.WalkieSign
import android.content.Context
import android.graphics.Bitmap
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlin.math.PI
import kotlin.math.sin
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.geometry.CornerRadius
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import com.bunnyos.BuildConfig
import com.bunnyos.face.FaceWorld
import com.bunnyos.face.TiltEyes
import com.bunnyos.friends.face.FriendFaceController
import com.bunnyos.location.rememberResumed
import com.bunnyos.pages.PageContext
import com.bunnyos.settings.SettingsNav
import com.bunnyos.settings.SettingsPages
import com.bunnyos.settings.SettingsStep
import com.bunnyos.music.MusicWorld
import com.bunnyos.occasions.occasionBackdrop
import com.bunnyos.voice.ActionRouter
import com.bunnyos.voice.AndroidRecognizer
import com.bunnyos.voice.GatewayClient
import com.bunnyos.voice.Greeting
import com.bunnyos.voice.CloudPrefetch
import com.bunnyos.voice.CloudSpeaker
import com.bunnyos.voice.TtsSpeaker
import com.bunnyos.voice.VoiceSession
import com.bunnyos.voice.VoiceRecheck
import com.bunnyos.voice.VoiceSettings
import com.bunnyos.voice.VoiceWorld
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.awaitCancellation
import com.bunnyos.friends.face.FaceState
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** The friend outlives its page: it keeps its mood while you visit other apps. */
internal object FriendWorld {
    val brain = FriendBrain()
    /** What a voice drives; it also steps the brain. */
    val face = FriendFaceController(brain)
    val tilt = TiltEyes()
}

/** The outfit, shared by the home friend and its editor so an edit shows up at once. */
internal object FriendStore {
    private const val FILE = "bunnyos_friends"
    private var loaded by mutableStateOf<Wardrobe?>(null)

    fun get(context: Context): Wardrobe = loaded ?: Wardrobe.load {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(it, null)
    }.also { loaded = it }

    fun set(context: Context, next: Wardrobe) {
        if (next == loaded) return
        val another = next.current != loaded?.current
        // a hat she chose herself today stays on, whatever the day is
        if (!another && loaded != null && next.look.hat != loaded?.look?.hat) com.bunnyos.occasions.OccasionWorld.choseOwnHat(context)
        loaded = next
        val edit = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
        next.save { key, value -> edit.putString(key, value) }
        edit.apply()
        // the watch face shows the chosen Friend
        if (another) com.bunnyos.faces.FaceChoiceService.send(context)
    }
}

/** Home is the friend; swiping up from it opens the editor, and on from there each of the settings. Swiping down returns. */
internal object FriendHome {
    var editing by mutableStateOf(false)
        private set

    /** The editor's open ring, kept here so closing the editor and coming back lands where the user was. */
    var picker by mutableStateOf<Picker?>(null)

    /** A picker the editor should open on, asked for from outside (the voice). */
    var pickerRequest by mutableStateOf<Picker?>(null)

    fun open() { editing = true }

    /** How far down the stack the dial is: the Friend, its options, then the settings. */
    val level get() = if (!editing) 0 else 1 + SettingsStep.stack.indexOf(SettingsNav.page) + 1
    val levels = 2 + SettingsStep.stack.size

    fun openColours() { SettingsNav.close(); pickerRequest = Picker.COLOR; editing = true }
    /** Back up to the home friend, the one full-screen friend. The editor keeps its ring and choices for the return. */
    fun close() { editing = false }

    /** Leaving the app: the editor starts afresh next time, above the settings. */
    fun leave() { editing = false; picker = null; SettingsNav.close() }

    /** Swiping up goes down the stack a page at a time, swiping down comes back up it. */
    fun swipe(dir: Int) {
        when {
            !editing -> if (dir > 0) open()
            dir < 0 && !SettingsNav.showing -> close()
            else -> SettingsNav.turn(dir)
        }
    }

    /** Debug builds only: dress the current Friend from "HAT:CROWN,GLASSES:THREE_D,EXTRA:HERO_CAPE". */
    fun debugWear(context: Context, spec: String) {
        var wardrobe = FriendStore.get(context)
        for (part in spec.split(',')) {
            val (slot, name) = part.trim().split(':').takeIf { it.size == 2 } ?: continue
            val look = wardrobe.look
            wardrobe = wardrobe.wearing(when (slot.uppercase()) {
                "HAT" -> look.copy(hat = Hat.entries.find { it.name == name } ?: continue)
                "GLASSES" -> look.copy(glasses = Glasses.entries.find { it.name == name } ?: continue)
                "EXTRA" -> look.copy(accessory = Accessory.entries.find { it.name == name } ?: continue)
                else -> continue
            })
        }
        FriendStore.set(context, wardrobe)
    }

    /** Debug builds only: open the editor on the ring called [name]. */
    fun debugPicker(name: String) {
        pickerRequest = Picker.entries.find { it.name == name } ?: return
        editing = true
    }

    /** Crown: works the setting on screen, steps the wardrobe while editing, otherwise turns the friend round. */
    fun crown(dir: Int) {
        when {
            SettingsNav.showing -> SettingsNav.scroll(dir)
            editing -> FriendsNav.step?.invoke(dir)
            else -> FriendWorld.brain.crown(dir)
        }
    }

    /** The settings' lists scroll without a tick for every step; the volume has one. */
    fun ticks() = !SettingsNav.showing || SettingsNav.step == SettingsStep.VOLUME
}

/** The Friend's own screens sit on the system colour, solid; the Friend wears a candy colour picked to go with it. */
internal fun DrawScope.friendBackdrop() = drawRect(Color(com.bunnyos.Accent.base))

internal fun DrawScope.toyBackdrop() {
    // the settings stand on the system colour, lit softly from the upper left
    val t = com.bunnyos.Accent.tints(com.bunnyos.Ground.colour)
    drawRect(Brush.radialGradient(listOf(Color(t.lit), Color(t.base)),
        Offset(size.width * .38f, size.height * .32f), size.width * .76f))
}

private const val FRAME_TOP = TOY_TOP - .3f
private const val FRAME_BOTTOM = TOY_BOTTOM + .06f
private const val BUFFERS = 3
/** Long enough for the page to settle and a hold to win. */
private const val GREET_AFTER_MS = 700L
private const val DEEP_NIGHT_FROM = 21f
private const val DEEP_NIGHT_TO = 6f

/**
 * The home page: the friend, full size, wearing the saved outfit. The animation loop runs only
 * while this is the settled page with the editor closed; it draws every frame while something
 * moves, a few times a second while it just breathes, and rarely while it sleeps. The editor
 * waits just below, and the settings below that.
 */
@Composable
fun FriendHomePage(ctx: PageContext) {
    val editing = FriendHome.editing
    val view = LocalView.current
    val position = animateFloatAsState(FriendHome.level.toFloat(), tween(300, easing = FastOutSlowInEasing), label = "friend-stack")
    val at = remember(position) { { position.value } }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val height = constraints.maxHeight.toFloat()
        // above a setting nothing is there to be read out
        val under = if (SettingsNav.showing) Modifier.clearAndSetSemantics {} else Modifier
        Box(Modifier.fillMaxSize().then(under).graphicsLayer { val away = at().coerceAtMost(1f); translationY = -away * height * .3f; alpha = 1f - away * .6f }) {
            FriendStage(ctx.active && !editing)
        }
        Box(Modifier.fillMaxSize().then(under).graphicsLayer { translationY = (1f - at()) * height }) {
            FriendsPage(ctx.active && editing && !SettingsNav.showing, onClose = FriendHome::close, onFriendTap = {
                // home to the full-size friend, who is pleased to see you
                FriendHome.close()
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                FriendWorld.brain.tap(0f, 0f)
            })
        }
        SettingsPages(ctx.active, at, first = 2)
    }
    // arriving back from other apps counts as someone being there; leaving closes the editor
    DisposableEffect(ctx.active) {
        if (ctx.active) FriendWorld.brain.arrive()
        onDispose { if (ctx.active) FriendHome.leave() }
    }
}

@Composable
private fun FriendStage(running: Boolean) {
    val context = LocalContext.current
    val brain = FriendWorld.brain
    val face = FriendWorld.face
    val tilt = FriendWorld.tilt
    val moment = com.bunnyos.occasions.OccasionWorld.moment
    val eggs = com.bunnyos.occasions.OccasionWorld.eggs
    // on a special day she is dressed for it; the saved outfit is not touched
    val look = FriendStore.get(context).look.copy(occasion = moment?.occasion, keepHat = com.bunnyos.occasions.OccasionWorld.keepHat)
    val live = running && rememberResumed()
    val settle by com.bunnyos.occasions.rememberSettle(live, moment, eggs)
    val hatTaps = remember { com.bunnyos.occasions.HatTaps() }
    FriendSensor(live)
    val voice = rememberVoice(live)
    val talk by rememberUpdatedState(voice)
    val view = LocalView.current
    // the line in the bubble under the Friend: how to talk, or why she cannot
    var note by remember { mutableStateOf<String?>(null) }
    var noteSeq by remember { mutableIntStateOf(0) }
    fun show(line: String) { note = line; noteSeq++ }
    val notice = com.bunnyos.voice.VoiceNotice.of(note)
    val shrink by animateFloatAsState(if (notice != null) .38f else 1f, tween(260, easing = FastOutSlowInEasing), label = "noticeShrink")
    LaunchedEffect(noteSeq) {
        if (note == null) return@LaunchedEffect
        // a notice fades by itself and goes away when it is done; hints and long reasons keep their own times
        delay(if (com.bunnyos.voice.VoiceNotice.of(note) != null) com.bunnyos.voice.VoiceNotice.SHOWN_MS + 200 else if (note!!.length < 16) HINT_MS else REASON_MS)
        note = null
    }
    // she looks sleepy while a notice says she cannot talk
    LaunchedEffect(notice, noteSeq) {
        if (notice == null) return@LaunchedEffect
        if (face.state == FaceState.IDLE) face.setState(FaceState.SLEEPY)
        try { awaitCancellation() } finally { if (face.state == FaceState.SLEEPY) face.setState(FaceState.IDLE) }
    }
    VoiceSettings.revision
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    val cueState = if (checking) com.bunnyos.voice.VoiceState.THINKING
        else voice?.shownState?.value ?: com.bunnyos.voice.VoiceState.IDLE
    // a parent may have switched voice on since the watch last asked: ask when she comes to the front, then now and then
    LaunchedEffect(live) {
        if (!live || !VoiceSettings.pairedForSync(context)) return@LaunchedEffect
        var gap = VoiceRecheck.RESUME_GAP_MS
        while (true) {
            if (VoiceRecheck.due(SystemClock.elapsedRealtime(), VoiceSettings.lastSyncAt, gap)) {
                withContext(Dispatchers.IO) { VoiceSettings.sync(context.applicationContext); com.bunnyos.occasions.OccasionWorld.sync(context.applicationContext) }
            }
            gap = VoiceRecheck.PERIOD_MS
            delay(VoiceRecheck.PERIOD_MS)
        }
    }
    // when the check could not reach BunnyTalk, ask again as soon as a network turns up (no polling)
    val cantReach = VoiceSettings.unreachable
    DisposableEffect(live, cantReach) {
        val cm = context.getSystemService(android.net.ConnectivityManager::class.java)
        if (!live || !cantReach || cm == null || !VoiceSettings.pairedForSync(context)) return@DisposableEffect onDispose { }
        val app = context.applicationContext
        val cb = object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) { Thread { VoiceSettings.sync(app) }.start() }
        }
        runCatching { cm.registerDefaultNetworkCallback(cb) }
        onDispose { runCatching { cm.unregisterNetworkCallback(cb) } }
    }
    // why she cannot talk; a watch that must be paired (again) goes on to BunnyTalk's pairing code
    fun cannotTalk() {
        VoiceSettings.offReason(context)?.let { show(it) }
        if (!VoiceSettings.needsPairing(context)) return
        scope.launch {
            delay(PAIR_GAP_MS)
            context.startActivity(android.content.Intent(context, com.bunnyos.MainActivity::class.java).setAction(com.bunnyos.MainActivity.OPEN_BUNNYTALK))
        }
    }
    // a press while voice reads off asks the server first, then talks if it is on now or says why not
    fun recheck(stillDown: () -> Boolean, then: (VoiceHold) -> Unit) {
        if (checking) return
        checking = true
        show("Checking...")
        scope.launch {
            val done = CompletableDeferred<Unit>()
            val app = context.applicationContext
            Thread { try { VoiceSettings.sync(app) } finally { done.complete(Unit) } }.start()
            withTimeoutOrNull(VoiceRecheck.WAIT_MS) { done.await() }
            val now = withTimeoutOrNull(1000) { snapshotFlow { talk }.filterNotNull().first() }
            checking = false
            if (now != null && stillDown()) then(now)
            else if (now != null) show(HOLD_LINE)
            else cannotTalk()
        }
    }
    // the watch needs a second or more to open the microphone: a dim ring and a tick the moment the hold starts say "not yet",
    // the full ring and a firmer tick once it is open say "talk now"
    val micOpen = com.bunnyos.voice.VoiceWorld.micOpen
    LaunchedEffect(micOpen) { if (micOpen) view.performHapticFeedback(HapticFeedbackConstants.CONFIRM) }
    // a story is longer than the screen stays on, and a dark screen stops her
    val talking = cueState != com.bunnyos.voice.VoiceState.IDLE
    DisposableEffect(talking) {
        view.keepScreenOn = talking
        onDispose { view.keepScreenOn = false }
    }
    // the microphone while she listens (a gentle breath when the device reports none), her mouth while she talks
    val mic by animateFloatAsState(com.bunnyos.voice.VoiceWorld.micLevel, tween(110), label = "mic")
    var shaking by remember { mutableStateOf(false) }
    val shake by animateFloatAsState(if (shaking) 1f else 0f, tween(if (shaking) 460 else 0, easing = LinearEasing), label = "shake") { if (shaking) shaking = false }
    val nothing = com.bunnyos.voice.VoiceWorld.nothingHeard
    val seen = remember { nothing }
    LaunchedEffect(nothing) { if (nothing > seen) { shaking = true; show(if (com.bunnyos.voice.VoiceWorld.tooEarly) EARLY_LINE else "Hold and talk") } }
    val trouble = com.bunnyos.voice.VoiceWorld.trouble
    val troubleSeen = remember { trouble.seq }
    LaunchedEffect(trouble.seq) { if (trouble.seq > troubleSeen) { shaking = true; show(trouble.line) } }
    val pulse by rememberInfiniteTransition(label = "listening").animateFloat(
        0f, 1f, infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart), label = "ring",
    )

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val side = constraints.maxWidth.coerceAtMost(constraints.maxHeight).coerceIn(240, RENDER_MAX)
        val bitmaps = remember(side) { Array(BUFFERS) { Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888) } }
        val images = remember(bitmaps) { Array(BUFFERS) { bitmaps[it].asImageBitmap() } }
        var shown by remember(side) { mutableIntStateOf(-1) }
        var hop by remember { mutableFloatStateOf(0f) }
        val mesh by produceState<ToyMesh?>(null, look) { value = withContext(Dispatchers.Default) { FriendModel(look).build() } }

        LaunchedEffect(live, mesh, side) {
            val toy = mesh ?: return@LaunchedEffect
            val rig = Rig()
            rig.fit(look)
            val rgb = IntArray(side * side)
            val depth = FloatArray(side * side)
            var next = 0
            suspend fun draw() {
                val target = next
                withContext(Dispatchers.Default) {
                    face.shape(toy)
                    toy.render(rig, side, rgb, depth, FRAME_TOP, FRAME_BOTTOM)
                    bitmaps[target].setPixels(rgb, 0, side, 0, 0, side, side)
                }
                shown = target
                next = (next + 1) % BUFFERS
            }
            if (!live) {
                face.settle()
                face.apply(rig)
                draw()
                return@LaunchedEffect
            }
            var lastNanos = 0L
            var clockAt = -1L
            var landings = brain.landings
            while (true) {
                val wait = when (face.mood) {
                    Mood.BUSY -> 0L
                    Mood.IDLE -> IDLE_GAP_MS
                    Mood.ASLEEP -> ASLEEP_GAP_MS
                }
                if (wait > 0) delay(wait)
                val now = withFrameNanos { it }
                val dt = if (lastNanos == 0L) .016f else ((now - lastNanos) / 1e9f).coerceAtMost(.1f)
                lastNanos = now
                if (clockAt < 0 || now - clockAt > 60_000_000_000L) {
                    clockAt = now
                    val hour = FaceWorld.hourNow()
                    brain.night = hour >= DEEP_NIGHT_FROM || hour < DEEP_NIGHT_TO
                }
                tilt.step(dt)
                brain.tilt(tilt.x, tilt.y)
                face.update(dt * 1000f)
                face.apply(rig)
                hop = brain.hop
                if (brain.landings != landings) { landings = brain.landings; view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
                draw()
            }
        }

        Canvas(
            Modifier
                .fillMaxSize()
                .semantics {
                    contentDescription = "Your friend, ${look.animal.label}. " +
                        (if (voice != null) "Tap to play, hold to talk, swipe up to dress up" else "Tap to play, swipe up to dress up")
                }
                .pointerInput(Unit) {
                    // follow the finger with the eyes and head; observe only, so swipes still work
                    awaitPointerEventScope {
                        while (true) {
                            val e = awaitPointerEvent(PointerEventPass.Initial)
                            val p = e.changes.firstOrNull() ?: continue
                            // in the Friend's own units, as she is drawn HOME_SCALE about the middle
                            if (p.pressed) brain.touch((p.position.x / size.width * 2f - 1f) / HOME_SCALE, (p.position.y / size.height * 2f - 1f) / HOME_SCALE)
                            else brain.release()
                        }
                    }
                }
                .pointerInput(Unit) {
                    var holding = false
                    var down = false
                    var downAt = 0L
                    fun listening() {
                        holding = true
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        android.util.Log.d("FriendHold", "listening +${SystemClock.uptimeMillis() - downAt}ms after touch-down")
                    }
                    // only a deliberate hold talks; a tap plays with her and never reaches the voice or the editor
                    val touch = FriendTouch(play = {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        // three quick taps on her hat on a special day: the hidden surprise, and a jump for joy
                        val special = com.bunnyos.occasions.OccasionWorld.moment != null
                        if (special && hatTaps.tap(SystemClock.uptimeMillis(), com.bunnyos.occasions.HatTaps.onHat(brain.touchedX, brain.touchedY))) {
                            brain.doubleTap()
                            com.bunnyos.occasions.OccasionWorld.surprised()
                            return@FriendTouch
                        }
                        brain.tap()
                        talk?.tapped?.invoke()
                    }, talk = {
                        val v = talk
                        if (v == null) brain.longPress()
                        when {
                            v != null -> if (v.press()) listening()
                            VoiceRecheck.checkOnPress(false, VoiceSettings.pairedForSync(context)) -> recheck({ down }) { h -> if (h.press()) listening() }
                            else -> cannotTalk()
                        }
                    })
                    detectHold(
                        onDown = {
                            down = true
                            downAt = SystemClock.uptimeMillis()
                            // the recogniser is made ready now, so the hold finds it waiting
                            talk?.warm()
                        },
                        onHold = {
                            android.util.Log.d("FriendHold", "hold recognised +${SystemClock.uptimeMillis() - downAt}ms after touch-down")
                            touch.hold()
                        },
                        onTap = { touch.tap() },
                        onEnd = { _, cancelled ->
                            down = false
                            brain.longPressEnd()
                            if (holding) {
                                holding = false
                                // a clear drag throws the phrase away; a lifted finger sends it at once
                                if (cancelled) talk?.stop() else talk?.release()
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            }
                        },
                    )
                },
        ) {
            friendBackdrop()
            occasionBackdrop(moment, eggs, settle, com.bunnyos.Accent.base, ground = false)
            // while a notice is up the Friend shrinks toward the top, backdrop stays; alone she stands a little smaller than the dial
            withTransform({ scale(shrink, shrink, Offset(center.x, size.height * .04f)); scale(HOME_SCALE, HOME_SCALE, center) }) {
                val nudge = shakeOffset(shake) * size.minDimension
                val scale = .94f * size.minDimension / (FRAME_BOTTOM - FRAME_TOP)
                val top = (size.height - size.minDimension) / 2f
                val floorY = top + size.minDimension * .5f + (TOY_BOTTOM - (FRAME_TOP + FRAME_BOTTOM) * .5f) * scale
                val lift = 1f - hop.coerceIn(0f, .7f) * .5f
                val floor = Offset(center.x, floorY - scale * .05f)
                val radius = scale * .82f * lift
                val shadow = Brush.radialGradient(listOf(Color(0x594c2739), Color(0x20613c45), Color(0x00613c45)), floor, radius)
                withTransform({ scale(1f, .16f, floor) }) { drawCircle(shadow, radius, floor) }
                if (shown >= 0) {
                    val s = size.minDimension.roundToInt()
                    withTransform({ translate((size.width - s) / 2f + nudge, top) }) {
                        drawImage(images[shown], dstSize = IntSize(s, s))
                    }
                }
                val breath = .22f + .12f * sin(pulse * 2f * PI.toFloat())
                val level = when (cueState) {
                    com.bunnyos.voice.VoiceState.LISTENING -> maxOf(mic, breath)
                    com.bunnyos.voice.VoiceState.SPEAKING -> (face.mouth[com.bunnyos.friends.face.Mouth.OPEN] / com.bunnyos.friends.face.Viseme.A.shape[com.bunnyos.friends.face.Mouth.OPEN]).coerceIn(0f, 1f)
                    else -> 0f
                }
                voiceCue(cueFor(cueState, face.state), pulse, level, ready = micOpen)
            }
        }
        com.bunnyos.occasions.OccasionFront(
            live, say = com.bunnyos.voice.VoiceWorld::requestSay,
            name = { VoiceSettings.names(context.applicationContext).firstOrNull() }, show = ::show,
        )
        if (notice == null && note == null) WalkieSign()
        if (notice != null) com.bunnyos.voice.VoiceNoticeView(notice, noteSeq, onDone = { note = null })
        else if (note != null) Box(
            Modifier.align(Alignment.BottomCenter).padding(start = 26.dp, end = 26.dp, bottom = 26.dp)
                .background(Color(0xf2fff6e8), RoundedCornerShape(22.dp)).padding(horizontal = 16.dp, vertical = 9.dp),
        ) {
            BasicText(
                note.orEmpty(),
                style = TextStyle(color = Color(0xff5a3340), fontSize = if (note.orEmpty().length < 16) 18.sp else 14.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center),
            )
        }
    }
}

/**
 * Talking to the friend. Returns the hold-to-talk handle, or null while voice is off, so the friend then
 * plays as before. The session stops the moment the page stops being the live, visible one (screen
 * off, ambient, another app) and the microphone is only asked for on the first talk.
 */
@Composable
private fun rememberVoice(live: Boolean): VoiceHold? {
    val context = LocalContext.current
    val app = context.applicationContext
    val scope = rememberCoroutineScope()
    val speaker = remember(app) {
        val offline = TtsSpeaker(app, friend = { FriendStore.get(app).look.animal })
        CloudSpeaker(
            app, friend = { FriendStore.get(app).look.animal }, fallback = offline,
            enabled = { VoiceSettings.enabled(app) },
            gateway = { VoiceSettings.gatewayToken(app)?.let { VoiceSettings.gatewayUrl(app) to it } },
        )
    }
    val effects = remember(app) { FriendEffects(app) }
    val weather = remember(app) { com.bunnyos.weather.WeatherRepository(app) }
    val router = remember(app) {
        ActionRouter(
            now = { com.bunnyos.occasions.OccasionWorld.today().atTime(java.time.LocalTime.now()) },
            friend = { FriendStore.get(app).look.animal.name }, songs = MusicWorld::songs, musicOn = { MusicWorld.going },
            birthday = { com.bunnyos.occasions.OccasionSettings.config(app).birthday }, school = com.bunnyos.game.GamesCurfew::school,
            weather = weather::cached,
        )
    }
    val session = remember(app) {
        VoiceSession(
            scope = scope,
            face = FriendWorld.face,
            recognizer = com.bunnyos.voice.StandInRecognizer(AndroidRecognizer(app)),
            speaker = speaker,
            route = {
                if (com.bunnyos.voice.SongRequests.mayName(it)) MusicWorld.songsRead()
                // the first read of the birthday decrypts
                if ("birthday" in it.lowercase()) withContext(Dispatchers.IO) { com.bunnyos.occasions.OccasionSettings.config(app) }
                if (router.asksForecast(it)) weather.freshen(scope)
                router.route(it)
            },
            song = { MusicWorld.songsRead(); router.song(it) },
            place = router::place,
            halfSaid = router::halfSaid,
            onEffect = effects::apply,
            onArrive = effects::arrive,
            releaseGraceMs = VoiceSession.RELEASE_GRACE_MS,
            releaseMaxMs = VoiceSession.RELEASE_MAX_MS,
            tailMaxMs = VoiceSession.TAIL_MAX_MS,
            friend = { VoiceWorld.slug(FriendStore.get(app).look.animal.name) },
            talk = { text, who, history ->
                val mark: (String, Long) -> Unit = { stage, at -> if (BuildConfig.DEBUG) VoiceWorld.session?.mark(stage, at) }
                val voice by lazy { VoiceSettings.config(app) }
                GatewayClient(VoiceSettings.gatewayUrl(app), { voice.gatewayToken }, mark, online = {
                    app.getSystemService(android.net.ConnectivityManager::class.java)?.activeNetwork != null
                }, names = { voice.names }, today = com.bunnyos.occasions.OccasionWorld::today, occasion = { com.bunnyos.occasions.OccasionWorld.moment?.occasion?.slug }).talk(text, who, history)
            },
            // the settings are decrypted on every read, a few hundred ms on the watch: never on the main thread during a press
            prepareNetwork = {
                scope.launch(Dispatchers.IO) {
                    runCatching { if (VoiceSettings.enabled(app)) GatewayClient.warm(VoiceSettings.gatewayUrl(app)) }
                }
            },
            logTimings = BuildConfig.DEBUG,
            conversation = VoiceWorld.conversation,
            onBusy = MusicWorld::hush,
        )
    }
    val asked = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // a denial (or one Android gives at once after earlier ones) would otherwise leave the hold silent
        if (!granted) { VoiceWorld.troubled(VoiceSession.NO_MIC); session.speakAloud(VoiceSession.NO_MIC) }
    }
    val voiceState = remember(session) { mutableStateOf(session.state) }
    DisposableEffect(session) {
        session.onState = { voiceState.value = it }
        onDispose { session.onState = {} }
    }
    DisposableEffect(session) {
        VoiceWorld.session = session
        onDispose { session.cancel(); VoiceWorld.session = null }
    }
    LaunchedEffect(live) { if (!live) { session.cancel(); session.cool() } }
    // the song titles are read ahead, so a song can be asked for by name
    LaunchedEffect(live) { if (live) MusicWorld.mine.look(app) }
    // keep the recogniser ready whenever the Friend is on screen and quiet, so a hold starts listening at once
    LaunchedEffect(live, voiceState.value) { if (live && voiceState.value == com.bunnyos.voice.VoiceState.IDLE && VoiceSettings.enabled(app)) session.warm() }
    LaunchedEffect(live) { if (live) speaker.prefetch(CloudPrefetch.lines(FriendStore.get(app).look.animal), com.bunnyos.talk.TalkStore(app)) }
    val greeting = remember(app) { Greeting({ VoiceSettings.names(app) }, GreetingKeep(app), hour = { java.time.LocalTime.now().hour }) }
    // reading the settings decrypts them: not on the main thread
    suspend fun greet(tapped: Boolean) { withContext(Dispatchers.IO) { greeting.next(tapped) }?.let { session.greet(it, greeting::greeted) } }
    VoiceSettings.revision // names a parent has just added are greeted too
    LaunchedEffect(live, VoiceSettings.revision) {
        if (!live) return@LaunchedEffect
        delay(GREET_AFTER_MS)
        // silenced: she does not speak up by herself, and the child's first tap gets the greeting instead
        if (!silenced(app) && !com.bunnyos.occasions.OccasionWorld.greetingDue(app)) greet(false)
    }
    val say = com.bunnyos.voice.VoiceWorld.sayRequest
    LaunchedEffect(say.seq, live) {
        if (live) com.bunnyos.voice.VoiceWorld.takeSay()?.let { session.speakAloud(it) }
    }
    VoiceSettings.revision // read so the answer below is re-asked when a parent changes the switch
    if (!live || !VoiceSettings.enabled(app)) return null
    return remember(session) { VoiceHold(session, context, { asked.launch(android.Manifest.permission.RECORD_AUDIO) }, { scope.launch { greet(true) } }, voiceState) }
}

/**
 * The accelerometer, at game rate, and the step sensor, registered only while the home friend is the settled page, the
 * editor is closed and the app is in front. Ambient mode and a dark screen drop the page, which
 * unregisters this, so a sleeping watch never runs the sensor.
 */
@Composable
private fun FriendSensor(on: Boolean) {
    val context = LocalContext.current
    DisposableEffect(on) {
        val sm = context.getSystemService(SensorManager::class.java)
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (!on || sm == null || sensor == null) return@DisposableEffect onDispose {}
        val tilt = FriendWorld.tilt
        val brain = FriendWorld.brain
        val jump = LiftJump()
        val listener = object : SensorEventListener {
            private var last = 0L
            private var shakeUntil = 0L
            override fun onSensorChanged(e: SensorEvent) {
                val dt = if (last == 0L) .02f else ((e.timestamp - last) / 1e9f).coerceIn(.001f, .2f)
                last = e.timestamp
                when (tilt.sample(e.values[0], e.values[1], e.values[2], dt)) {
                    TiltEyes.Event.JOLT -> brain.jolt()
                    TiltEyes.Event.SHAKE -> { shakeUntil = e.timestamp + SHAKE_HOLD_NS; brain.shake() }
                    TiltEyes.Event.NONE -> Unit
                }
                // a quick lift makes it jump; a shake, a steady walk and a chat keep their own reactions
                val busy = brain.walking || brain.engaged || brain.reaction == Reaction.DIZZY || e.timestamp < shakeUntil
                if (jump.sample(e.values[0], e.values[1], e.values[2], dt, busy)) brain.lift()
            }
            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}
        }
        sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        // footsteps: the step detector fires once per step; a step counter only reports its total
        val walker = if (context.checkSelfPermission(android.Manifest.permission.ACTIVITY_RECOGNITION) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED) {
            val detector = sm.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
            val counter = if (detector == null) sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) else null
            val stepper = detector ?: counter
            if (stepper == null) null else object : SensorEventListener {
                private var total = -1f
                override fun onSensorChanged(e: SensorEvent) {
                    if (e.sensor.type == Sensor.TYPE_STEP_COUNTER) {
                        val now = e.values[0]
                        val gained = if (total < 0f) 0 else (now - total).toInt().coerceIn(0, 3)
                        total = now
                        repeat(gained) { brain.step() }
                    } else brain.step()
                }
                override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}
            }.also { sm.registerListener(it, stepper, SensorManager.SENSOR_DELAY_NORMAL) }
        } else null
        onDispose {
            sm.unregisterListener(listener)
            walker?.let { sm.unregisterListener(it) }
            tilt.reset()
            jump.reset()
            brain.tilt(0f, 0f)
        }
    }
}

private const val SHAKE_HOLD_NS = 2_000_000_000L
private const val RENDER_MAX = 454
/** The Friend alone on her page, as a part of the dial: a little smaller than it, so she has room round her. */
private const val HOME_SCALE = .9f
private const val IDLE_GAP_MS = 40L
private const val ASLEEP_GAP_MS = 140L
private const val HINT_MS = 2200L
private const val REASON_MS = 4500L
private const val HOLD_LINE = "Hold to talk"
private const val EARLY_LINE = "Wait for the ring"
private const val PAIR_GAP_MS = 1800L

/** The Friend's touch decision: a tap plays with her and stays here; only a hold reaches the voice. Swiping up dresses her. */
internal class FriendTouch(private val play: () -> Unit, private val talk: () -> Unit) {
    fun tap() = play()
    fun hold() = talk()
}

/** Silent ringer or Do Not Disturb. */
private fun silenced(context: Context): Boolean {
    val filter = context.getSystemService(android.app.NotificationManager::class.java).currentInterruptionFilter
    return filter > android.app.NotificationManager.INTERRUPTION_FILTER_ALL ||
        context.getSystemService(android.media.AudioManager::class.java).ringerMode != android.media.AudioManager.RINGER_MODE_NORMAL
}

/** When she last greeted, kept over restarts. Holds no name. */
private class GreetingKeep(context: Context) : Greeting.Keep {
    private val prefs = context.getSharedPreferences("bunnyos_greeting", Context.MODE_PRIVATE)
    override var at: Long
        get() = prefs.getLong("at", 0L)
        set(value) = prefs.edit().putLong("at", value).apply()
    override var count: Int
        get() = prefs.getInt("count", 0)
        set(value) = prefs.edit().putInt("count", value).apply()
}

/** What the page drives: a hold talks. */
private class VoiceHold(
    val session: VoiceSession,
    val context: Context,
    val askMic: () -> Unit,
    /** The child tapped her: says hello when a greeting is due. */
    val tapped: () -> Unit,
    val shownState: androidx.compose.runtime.State<com.bunnyos.voice.VoiceState>,
) {
    val listening get() = shownState.value == com.bunnyos.voice.VoiceState.LISTENING
    val busy get() = shownState.value != com.bunnyos.voice.VoiceState.IDLE

    fun stop() = session.cancel()

    fun warm() = session.warm()

    private fun micAllowed() =
        context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED

    /** Starts listening, or asks for the microphone first (nothing listens this time). Returns whether it listens now. */
    fun press(): Boolean {
        if (!micAllowed()) { askMic(); return false }
        session.press()
        return true
    }

    fun release() = session.release()
}

/** Where each animal's ears join the head, so they swing from the root and never leave a gap. */
internal fun earRoot(animal: Animal): Pair<Float, Float> = when (animal) {
    Animal.BUNNY, Animal.HOPPER -> .3f to -.5f
    Animal.CAT, Animal.CALICO, Animal.WOLF, Animal.FOX -> .58f to -.3f
    Animal.CUB -> .56f to -.78f
    Animal.PEAR -> .53f to -.68f
    else -> .52f to -.68f
}
