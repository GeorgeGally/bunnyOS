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
        val o = shownOutfit()
        val bmp = withContext(Dispatchers.Default) { figure.compose(o) }
        image = bmp.asImageBitmap()
        displayed = o
        poses = emptyMap()
    }

    suspend fun prepareTurn() {
        val o = shownOutfit()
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
        if (screen == Screen.Stage && changing) {
            changing = false
            focused = false
            return
        }
        screen.behind()?.let { screen = it } ?: OotdWorld.leave()
    }

    fun category(dir: Int) {
        val n = m.categories.size
        catIndex = ((catIndex + dir) % n + n) % n
        focused = true
        paintTrim = false
    }

    /** The step rewards earned so far; pieces waiting for others are locked. */
    var unlocked by mutableStateOf<Set<com.bunnyos.steps.Reward>>(emptySet())

    /** A locked piece was tapped: what it needs, shown over her head for a moment. */
    var notice by mutableStateOf<com.bunnyos.steps.Reward?>(null)
        private set
    var noticeSeq by mutableIntStateOf(0)
        private set

    /** The reward [opt] still waits for, or null when she may wear it. */
    fun lockFor(opt: Option): com.bunnyos.steps.Reward? {
        val owned = outfit.worn.values.mapTo(HashSet()) { it.id }
        closet.forEach { saved -> saved.outfit.worn.values.forEach { owned += it.id } }
        return ItemLocks.lockedBy(opt, unlocked, owned)
    }

    fun step(dir: Int) {
        android.util.Log.i("bunnyOS.ootd", "step $dir")
        val opts = wardrobe.optionsFor(cat)
        var next = wardrobe.step(outfit, cat, dir, memory)
        // the crown and swipes pass over locked pieces
        var guard = opts.size
        while (guard-- > 0 && lockFor(opts[wardrobe.indexOf(cat, next)]) != null) next = wardrobe.step(next, cat, dir, memory)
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

    /** Whether [opt] is what she has on for [kind]. */
    fun wearing(kind: Category, opt: Option): Boolean = wardrobe.optionsFor(kind)[wardrobe.indexOf(kind, outfit)] == opt

    /**
     * [opt] as it would look on her, for a picture: the piece itself in the colours she gave it, or her head with that
     * hair or face. Null for wearing nothing. Slow: call it off the main thread.
     */
    fun picture(kind: Category, opt: Option): android.graphics.Bitmap? = when (opt) {
        is Option.Wear -> figure.itemBitmap(opt.item, memory[opt.item.id] ?: Worn(opt.item.id, opt.item.main, opt.item.trim, -1))
        // the hair or face alone: glasses, earrings and hats would hide what is being chosen
        is Option.Hair -> figure.square(bare(wardrobe.select(outfit, kind, opt, memory)), 72, 0, 336)
        is Option.Face -> figure.square(bare(wardrobe.select(outfit, kind, opt, memory)), 100, 40, 280)
        Option.None -> null
    }

    private fun bare(o: Outfit) = o.copy(worn = o.worn - setOf("glasses", "earrings", "head"))

    /** What the stage draws: while her hair is being chosen, her hat and glasses come off so the hair shows. */
    fun shownOutfit(): Outfit = if (zoomed && cat.id == "hair") bare(outfit) else outfit

    /**
     * The captain: "we should see full character, then have a settings button under". The stage first shows all of
     * her with nothing over her; the button under her opens changing, where the pieces and the camera and closet are.
     */
    var changing by mutableStateOf(false)
        private set

    /** In changing, she has tapped a part of herself (or swiped), so that kind is the one being changed. */
    var focused by mutableStateOf(false)
        private set

    fun startChanging() {
        changing = true
        focused = false
    }

    /**
     * The page as one long scroll: her alone at the top, the changing below. A swipe up scrolls down to the changing,
     * a swipe down scrolls back up to her, and a swipe right steps back. Says whether the swipe was taken.
     */
    internal fun swiped(swipe: Swipe): Boolean = when (swipe) {
        Swipe.RIGHT -> { back(); true }
        Swipe.UP -> (screen == Screen.Stage && !changing).also { if (it) startChanging() }
        Swipe.DOWN -> (screen == Screen.Stage && changing).also { if (it) back() }
        Swipe.NONE -> false
    }

    /** The crown on the stage: forward on her alone scrolls to the changing; there it steps through the pieces. */
    fun crown(dir: Int) {
        if (changing) step(dir) else if (dir > 0) startChanging()
    }

    /** Changing something worn on her head, chosen on her: the stage brings her head closer. */
    val zoomed: Boolean get() = changing && focused && cat.id in BodyMap.headKinds

    /** Puts on [opt] of the kind being chosen, there and then. */
    fun choose(opt: Option) {
        lockFor(opt)?.let {
            notice = it
            noticeSeq++
            return
        }
        apply(wardrobe.select(outfit, cat, opt, memory), if (opt is Option.None) 2 else 1)
    }

    /**
     * A tap on her [kind] (a category id): the first chooses that kind, so the strip shows its pieces; another while it
     * is chosen puts on its next piece. Returns whether it changed what she wears.
     */
    fun touched(kind: String): Boolean {
        // on the main screen a tap on her only makes her react
        if (!changing) return false
        val i = m.categories.indexOfFirst { it.id == kind }
        if (i < 0) return false
        if (i == catIndex && focused) {
            step(1)
            return true
        }
        catIndex = i
        focused = true
        paintTrim = false
        return false
    }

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
 * OOTD's place in the Games stack: [playing] once its splash is over (swipes and the crown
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

/** A swipe judged from where the finger went down to where it came up, by the way it mostly went. */
internal enum class Swipe {
    RIGHT, UP, DOWN, NONE;

    companion object {
        fun of(dx: Float, dy: Float, far: Float) = when {
            dx > far && dx > abs(dy) -> RIGHT
            -dy > far && -dy > abs(dx) -> UP
            dy > far && dy > abs(dx) -> DOWN
            else -> NONE
        }
    }
}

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
    state.unlocked = com.bunnyos.steps.rememberUnlocked()
    LaunchedEffect(state.outfit, state.catIndex) { state.redraw() }
    LaunchedEffect(active, state.screen, state.outfit, state.image) {
        if (active && state.screen == Screen.Stage) state.prepareTurn()
    }
    DisposableEffect(active) {
        // the crown forward on her alone scrolls down to the changing, where it steps through the pieces
        OotdWorld.bind(if (active) { dir -> if (state.screen == Screen.Stage) state.crown(dir) } else null)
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
                    if (!change.pressed) {
                        val swipe = Swipe.of(d.x, d.y, SWIPE.toPx())
                        if (state.swiped(swipe)) change.consume()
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
