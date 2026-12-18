package com.bunnyos.ootd

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.abs

sealed interface Screen {
    data object Stage : Screen
    data object Colours : Screen
    data object Name : Screen
    data object Closet : Screen
    /** [locked]: a step reward not yet earned; it can be looked at through its tile only, not opened. */
    data class Look(val outfit: Outfit, val backdrop: Int, val saved: Saved? = null, val locked: com.bunnyos.steps.Reward? = null) : Screen

    /** One step out: the screen behind this one, or null when the next step leaves the dress-up. */
    fun behind(): Screen? = when (this) {
        Stage -> null
        is Look -> Closet
        else -> Stage
    }
}

/** Everything the screens share. One place, plain functions, no hidden rules in the UI. */
@Stable
class DressUpState(
    val figure: Figure,
    val wardrobe: Wardrobe,
    private val store: Store,
    private val scope: CoroutineScope,
    start: Outfit,
) {
    val m = wardrobe.m
    var outfit by mutableStateOf(start)
        private set
    var catIndex by mutableIntStateOf(0)
        private set
    var screen: Screen by mutableStateOf(Screen.Stage)
        private set
    var image: ImageBitmap? by mutableStateOf(null)
        private set
    var poses by mutableStateOf<Map<Int, ImageBitmap>>(emptyMap())
        private set
    private var displayed: Outfit? = null
    val closet = mutableStateListOf<Saved>()

    /** Bumps whenever something happened worth a small flourish: 1 = item changed, 2 = emptied, 3 = saved. */
    var flash by mutableIntStateOf(0)
        private set
    var flashKind by mutableIntStateOf(0)
        private set

    /** Colours the child chose per item, so stepping away and back keeps her pink skirt. */
    private val memory = start.worn.values.associateByTo(HashMap()) { it.id }
    /** Which colour a tap changes on two-tone items: false = main, true = trim. */
    var paintTrim by mutableStateOf(false)

    val cat: Category get() = m.categories[catIndex]

    fun load() {
        scope.launch(Dispatchers.IO) {
            val saved = store.closet()
            withContext(Dispatchers.Main) {
                closet.clear()
                closet.addAll(saved)
            }
        }
    }

    suspend fun redraw() {
        val o = outfit
        val bmp = withContext(Dispatchers.Default) { figure.compose(o) }
        image = bmp.asImageBitmap()
        displayed = o
        poses = emptyMap()
    }

    suspend fun prepareTurn() {
        val o = outfit
        if (displayed != o || poses.isNotEmpty()) return
        // Compose off the UI thread once per outfit. A drag just selects frames.
        val rest = image ?: return
        poses = withContext(Dispatchers.Default) {
            m.angles.associateWith {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (it == REST_ANGLE) rest else figure.compose(o, it).asImageBitmap()
            }
        }
    }

    private fun apply(next: Outfit, kind: Int = 1) {
        outfit = next
        next.worn.forEach { (_, w) -> memory[w.id] = w }
        scope.launch(Dispatchers.IO) { store.saveCurrent(next) }
        flashKind = kind
        flash++
    }

    fun go(s: Screen) {
        screen = s
        if (s is Screen.Colours) paintTrim = false
    }

    /** Back button, back gesture or a swipe to the right: one screen out, and from the stage to the splash. */
    fun back() {
        screen.behind()?.let { screen = it } ?: OotdWorld.leave()
    }

    fun category(dir: Int) {
        val n = m.categories.size
        catIndex = ((catIndex + dir) % n + n) % n
        paintTrim = false
    }

    fun step(dir: Int) {
        val next = wardrobe.step(outfit, cat, dir, memory)
        val emptied = wardrobe.optionsFor(cat)[wardrobe.indexOf(cat, next)] is Option.None
        apply(next, if (emptied) 2 else 1)
    }

    /** What a tap on the figure would colour right now, or null when there is nothing to colour. */
    fun colourable(): Boolean = when (cat.slots.first()) {
        "hair", "face" -> true
        else -> wardrobe.activeSlot(cat, outfit) != null
    }

    val activeSlot: String? get() = wardrobe.activeSlot(cat, outfit)
    val activeItem: Item? get() = activeSlot?.let { s -> outfit.worn[s]?.let { m.itemOrNull(it.id) } }
    val activeWorn: Worn? get() = activeSlot?.let { outfit.worn[it] }

    fun paint(colour: Int) {
        val slot = activeSlot ?: return
        apply(
            when {
                cat.slots.first() == "hair" -> outfit.copy(hairColour = colour)
                paintTrim -> wardrobe.withTrim(outfit, slot, colour)
                else -> wardrobe.withMain(outfit, slot, colour)
            },
        )
    }

    fun pattern(p: Int) {
        val slot = activeSlot ?: return
        apply(wardrobe.withPattern(outfit, slot, p))
    }

    fun skin(i: Int) = apply(outfit.copy(skin = i))

    fun rename(name: String) = apply(outfit.copy(name = name))

    fun wear(look: Outfit) {
        apply(look)
        screen = Screen.Stage
    }

    fun forget(saved: Saved) {
        closet.removeAll { it.id == saved.id }
        scope.launch(Dispatchers.IO) { store.remove(saved.id) }
        screen = Screen.Closet
    }

    /** The camera: keep today's look on the shelf. */
    fun save() {
        flashKind = 3
        flash++
        val o = outfit
        scope.launch {
            val updated = withContext(Dispatchers.IO) {
                store.add(o)
                store.closet()
            }
            closet.clear()
            closet.addAll(updated)
        }
    }
}

/**
 * OOTD's place in the Games stack: [playing] once its splash has been tapped (swipes and the crown
 * then belong to the dress-up) until a step back from the stage, and the crown's one job, stepping the item in the open category.
 */
object OotdWorld {
    var playing by mutableStateOf(false)
        private set
    private var stepper: ((Int) -> Unit)? = null

    fun start() { playing = true }
    fun leave() { playing = false }
    fun crown(dir: Int) { stepper?.invoke(dir) }

    internal fun bind(step: ((Int) -> Unit)?) { stepper = step }
}

/** How far a finger travels before a drag counts as a swipe. */
internal val SWIPE = 36.dp

/** The dress-up as a bunnyOS page. Nothing runs while [active] is false. */
@Composable
fun DressUp(active: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val state = remember {
        val m = Manifest.parse(context.assets.open("ootd/items.json").bufferedReader().use { it.readText() })
        val store = Store(context)
        val wardrobe = Wardrobe(m)
        val start = store.loadCurrent()?.takeIf { o -> o.worn.values.all { m.itemOrNull(it.id) != null } } ?: m.defaultLook
        DressUpState(Figure(context.assets, m, wardrobe), wardrobe, store, scope, start)
    }
    val family = remember { fontFamily(context) }
    LaunchedEffect(Unit) { state.load() }
    LaunchedEffect(state.outfit) { state.redraw() }
    LaunchedEffect(active, state.screen, state.outfit, state.image) {
        if (active && state.screen == Screen.Stage) state.prepareTurn()
    }
    DisposableEffect(active) {
        OotdWorld.bind(if (active) { dir -> if (state.screen == Screen.Stage) state.step(dir) } else null)
        onDispose { OotdWorld.bind(null) }
    }
    BackHandler(enabled = active) { state.back() }
    // the splash wears what she has on now
    DisposableEffect(Unit) { onDispose { OotdArt.refresh(context) } }

    Box(
        modifier.fillMaxSize().pointerInput(Unit) {
            // Judged from where the finger went down to where it came up: on a busy watch the moves
            // between can be lost, and the buttons and the figure would take the swipe for a tap.
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                do {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    val d = change.position - down.position
                    if (!change.pressed && d.x > SWIPE.toPx() && d.x > abs(d.y)) {
                        change.consume()
                        state.back()
                    }
                } while (change.pressed)
            }
        },
    ) {
        when (val s = state.screen) {
            Screen.Stage -> StageScreen(state, family, active)
            Screen.Colours -> ColourScreen(state, family)
            Screen.Name -> NameScreen(state, family)
            Screen.Closet -> ClosetScreen(state)
            is Screen.Look -> LookScreen(state, s)
        }
    }
}
