package com.bunnyos.settings

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.bunnyos.BuildConfig
import com.bunnyos.alarms.*
import com.bunnyos.location.locationOn
import com.bunnyos.location.openAppSettings
import com.bunnyos.location.rememberResumed
import com.bunnyos.friends.FriendHome
import com.bunnyos.friends.toyBackdrop
import com.bunnyos.pages.PageNav
import com.bunnyos.volume.Volume
import com.bunnyos.volume.VolumePage
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlin.math.abs

/** Which setting is up, for the pager, the crown and anything that opens one. They lie below the Friend's options. */
internal object SettingsNav {
    /** The page of the stack on screen; null while the Friend or its options are. */
    var page by mutableStateOf<SettingsStep?>(null); private set
    /** What lies over it: pairing, joining, or the missing set-up. */
    var over by mutableStateOf<SettingsStep?>(null); private set
    val step get() = over ?: page
    val showing get() = step != null
    /** The device being paired, and the network being joined. */
    var device by mutableStateOf<String?>(null); private set
    var network by mutableStateOf<WifiItem?>(null); private set
    /** Crown detents, for the page on screen. */
    val crown = MutableSharedFlow<Int>(extraBufferCapacity = 16)

    fun scroll(dir: Int) { if (step == SettingsStep.VOLUME) Volume.step(dir, test = true) else crown.tryEmit(dir) }

    /** A swipe: the next page down or up. Above the first are the Friend's options; below the last is nothing. */
    fun turn(dir: Int) {
        if (over != null) return
        val to = SettingsStep.stack.indexOf(page) + dir
        if (to < SettingsStep.stack.size) page = SettingsStep.stack.getOrNull(to)
        if (BuildConfig.DEBUG) Log.d("bunnyOS.nav", "setting ${page ?: "none"}")
    }

    fun go(to: SettingsStep) { if (to in SettingsStep.stack) { page = to; over = null } else { to.page?.let { page = it }; over = to } }
    fun pair(address: String) { device = address; go(SettingsStep.PAIRING) }
    fun network(item: WifiItem) { network = item; go(SettingsStep.JOIN) }
    /** The radios need the helper: without it a change could only fail, so the page says it is not set up instead. */
    var unset by mutableStateOf(false); private set
    fun radio(helper: Boolean, change: () -> Unit) { if (helper) change() else unset = true }
    fun leaveUnset() { unset = false }
    /** Off whatever lies over the page, then up to the Friend's options. */
    fun back() { if (over != null) over = null else page = null }
    fun close() { page = null; over = null }

    /** From any app: slides to the Friend with [to] already up. */
    fun open(to: SettingsStep) { close(); go(to); FriendHome.open(); PageNav.open("friend") }
}

/**
 * The settings below the Friend's options. [position] is how far down the Friend's stack the dial is,
 * and the first setting sits at [first]; a page only exists while some of it shows.
 */
@Composable
internal fun SettingsPages(active: Boolean, position: () -> Float, first: Int) {
    val step = SettingsNav.step
    BackHandler(active && step != null) { SettingsNav.back() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val height = constraints.maxHeight
        SettingsStep.stack.forEachIndexed { i, page ->
            val near by remember(position) { derivedStateOf { abs(first + i - position()) < .99f } }
            if (near) key(page) {
                val covered = if (SettingsNav.over != null) Modifier.clearAndSetSemantics {} else Modifier
                Box(Modifier.fillMaxSize().then(covered).graphicsLayer { translationY = (first + i - position()) * height }.drawBehind { toyBackdrop() }) {
                    val here = active && step == page
                    AlarmScale {
                        AlarmPlate(Modifier.fillMaxSize())
                        when (page) {
                            SettingsStep.BLUETOOTH -> BluetoothPage(here)
                            SettingsStep.VOLUME -> VolumePage(here)
                            SettingsStep.WIFI -> WifiPage(here)
                            else -> BrightnessPage(here)
                        }
                    }
                }
            }
        }
        AnimatedContent(SettingsNav.over, Modifier.fillMaxSize(), label = "settings-over", transitionSpec = {
            (slideInHorizontally(tween(260)) { it / 4 } + fadeIn(tween(200))) togetherWith
                (slideOutHorizontally(tween(200)) { it / 4 } + fadeOut(tween(160)))
        }) { shown -> if (shown != null) Over(shown, active && shown == step) }
    }
    // the radios are only listened to while a page about them is up
    val context = LocalContext.current
    val resumed = rememberResumed()
    val heard = remember(Grants.revision, resumed) { BluetoothWorld.allowed(context) }
    val seen = remember(Grants.revision, resumed) { WifiWorld.allowed(context) && locationOn(context) }
    // the system's own yes or no covers the page while a device pairs, and the answer must not be missed
    val bluetooth = active && step in listOf(SettingsStep.BLUETOOTH, SettingsStep.PAIRING) && (resumed || BluetoothWorld.pairing != Pairing.Idle)
    val wifi = active && resumed && step in listOf(SettingsStep.WIFI, SettingsStep.JOIN)
    DisposableEffect(bluetooth, heard) { if (bluetooth) BluetoothWorld.open(context); onDispose { BluetoothWorld.close() } }
    DisposableEffect(wifi, seen) { if (wifi) WifiWorld.open(context); onDispose { WifiWorld.close() } }
}

/** A screen over the stack; a swipe to the right goes back, and no touch reaches the page underneath. */
@Composable
private fun Over(step: SettingsStep, active: Boolean) {
    val swipe = Modifier.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var dx = 0f
            val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over -> change.consume(); dx = over } ?: return@awaitEachGesture
            if (horizontalDrag(start.id) { dx += it.positionChange().x; it.consume() } && dx > 32.dp.toPx()) SettingsNav.back()
        }
    }
    AlarmScale {
        Box(Modifier.fillMaxSize().then(swipe)) {
            AlarmPlate(Modifier.fillMaxSize())
            when (step) {
                SettingsStep.PAIRING -> PairingPage(active)
                SettingsStep.JOIN -> JoinPage(active)
                else -> SettingsMessage(Icon.KEY, "Ask a grown-up", "to finish set-up", action = "OK") { SettingsNav.back() }
            }
        }
    }
}

/** Bumped when a permission or setting may have changed, so pages read it again. */
internal object Grants { var revision by mutableIntStateOf(0) }

/** A radio switch the watch would not move: said plainly, then back to the page it was on. */
@Composable
private fun NotChanged(icon: Icon) {
    DisposableEffect(Unit) { onDispose { WifiWorld.leaveRefused() } }
    SettingsMessage(icon, "Did not change", action = "OK") { WifiWorld.leaveRefused() }
}

/** The radios without the helper: said plainly, then back to the page. */
@Composable
private fun NotSetUp(icon: Icon) {
    DisposableEffect(Unit) { onDispose { SettingsNav.leaveUnset() } }
    SettingsMessage(icon, "Not set up", action = "OK") { SettingsNav.leaveUnset() }
}

/** Asks for [permissions]; once the system will no longer ask, only its own page can allow them. */
@Composable
private fun rememberAsk(vararg permissions: String): () -> Unit {
    val activity = LocalActivity.current as? Activity
    val prefs = remember { activity?.getSharedPreferences("bunnyos_settings", Context.MODE_PRIVATE) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        Grants.revision++
        if (answers.isNotEmpty() && answers.values.none { it }) prefs?.edit()?.putBoolean("no-${permissions[0]}", true)?.apply()
    }
    return {
        val refused = prefs?.getBoolean("no-${permissions[0]}", false) == true
        if (activity != null && refused && permissions.none(activity::shouldShowRequestPermissionRationale)) openAppSettings(activity)
        else launcher.launch(arrayOf(*permissions))
    }
}

/** The switch, then the headphones: a tap connects or pairs. Looking for new ones needs no button. */
@Composable
private fun BluetoothPage(active: Boolean) {
    val context = LocalContext.current
    val world = BluetoothWorld
    val allowed = remember(Grants.revision, active) { world.allowed(context) }
    val ask = rememberAsk(*world.permissions)
    val missed = world.missed
    // without the helper, Android's own yes or no does the switching
    val prompt = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { Grants.revision++ }
    if (SettingsNav.unset) { NotSetUp(Icon.BLUETOOTH); return }
    if (WifiWorld.refused) { NotChanged(Icon.BLUETOOTH); return }
    if (!allowed) { SettingsMessage(Icon.HEADPHONES, "Find headphones?", action = "Allow", onAction = ask); return }
    if (missed != null) {
        SettingsMessage(Icon.HEADPHONES, "Did not connect", action = "Try again", second = "Forget",
            onSecond = { world.forget(missed); world.leaveMissed() }) { world.connect(missed) }
        return
    }
    val mine = BtLogic.mine(world.items.values)
    val near = BtLogic.nearby(world.items.values)
    // looking starts by itself each time the page is shown, but not over music
    val look = active && rememberResumed() && world.on && world.connecting == null && !BtLogic.listening(world.items.values)
    LaunchedEffect(look) { if (look) world.look() else world.stopLooking() }
    val looking = world.search is Search.Looking || look && world.search == Search.Idle
    val none = world.search == Search.Done && near.isEmpty()
    SettingsList("Bluetooth", active) {
        val on = if (WifiWorld.busy) WifiWorld.radios.bluetooth else world.on
        SettingsRow(if (on) "On" else "Off", Icon.BLUETOOTH, {
            if (WatchSystem.hasHelper(context)) WifiWorld.switch(context, RadioLogic.bluetooth(!on), WatchSystem.radios(context).copy(bluetooth = !on))
            else runCatching { prompt.launch(WatchSystem.bluetoothPrompt(!on)) }.onFailure { SettingsNav.radio(helper = false) {} }
        }, switch = on, lit = on, busy = WifiWorld.busy)
        if (world.on) {
            mine.forEach { d -> key(d.address) {
                SettingsRow(if (world.connecting == d.address) "Connecting" else d.label, d.kind.icon,
                    { if (d.connected) world.disconnect(d.address) else world.connect(d.address) }, mark = if (d.connected) Icon.TICK else null, lit = d.connected)
            } }
            Spacer(Modifier.height(10.dp))
            if (near.isNotEmpty()) Reveal(below = 106.dp) { Words("Tap to pair") } else if (looking) Words("Looking...") else if (none) Words("None found")
            near.forEach { d -> key(d.address) {
                SettingsRow(d.label, d.kind.icon, { world.pair(d.address); SettingsNav.pair(d.address) }, lit = false)
            } }
            if (!looking && world.connecting == null) {
                Spacer(Modifier.height(10.dp))
                if (none) Reveal { SettingsButton("Try again") { world.look() } } else SettingsButton("Look again") { world.look() }
            }
        }
    }
}

@Composable
private fun PairingPage(active: Boolean) {
    val world = BluetoothWorld
    val address = SettingsNav.device ?: return
    DisposableEffect(address) { onDispose { world.leavePairing() } }
    val item = world.items[address]
    val icon = item?.kind?.icon ?: Icon.HEADPHONES
    val name = item?.label ?: "Headphones"
    when (val p = world.pairing) {
        is Pairing.AskPin -> Keyboard(digitsOnly = true, ready = { it.isNotEmpty() }) { world.sendPin(address, it) }
        is Pairing.ShowCode -> SettingsMessage(icon, name, p.code)
        is Pairing.Done -> Ready(active, name)
        is Pairing.Failed -> SettingsMessage(icon, "Did not pair", action = "Try again") { world.pair(address) }
        else -> SettingsMessage(icon, "Pairing", name)
    }
}

/** It worked: said for a moment, then back to the page by itself. */
@Composable
private fun Ready(active: Boolean, name: String) {
    LaunchedEffect(active) { if (active) { delay(1800); SettingsNav.back() } }
    SettingsMessage(Icon.TICK, name, "is ready")
}

private val BtItem.label get() = name?.takeIf { it.isNotBlank() } ?: if (kind == DeviceKind.SPEAKER) "Speaker" else "Headphones"
private val DeviceKind.icon get() = when (this) { DeviceKind.HEADPHONES -> Icon.HEADPHONES; DeviceKind.SPEAKER -> Icon.SPEAKER; DeviceKind.OTHER -> Icon.BLUETOOTH }

/** The switch, then the networks: a tap joins, asking for a password only when one is needed. */
@Composable
private fun WifiPage(active: Boolean) {
    val context = LocalContext.current
    val world = WifiWorld
    val revision = Grants.revision
    val allowed = remember(revision, active) { world.allowed(context) }
    val located = remember(revision, active) { locationOn(context) }
    val ask = rememberAsk(*com.bunnyos.location.PRECISE_LOCATION)
    val helper = remember(revision, active) { WatchSystem.hasHelper(context) }
    if (SettingsNav.unset) { NotSetUp(Icon.WIFI); return }
    if (world.refused) { NotChanged(Icon.WIFI); return }
    SettingsList("Wi-Fi", active) {
        val on = world.radios.wifi
        SettingsRow(if (on) "On" else "Off", Icon.WIFI, {
            SettingsNav.radio(helper) { world.switch(context, RadioLogic.wifi(!on, world.radios), world.radios.copy(wifi = !on)) }
        }, switch = on, lit = on, busy = world.busy)
        if (on) when {
            // Android keeps network names from an app without location
            !allowed -> { Spacer(Modifier.height(14.dp)); SettingsButton("Show networks", width = 150.dp, onClick = ask) }
            !located -> { Spacer(Modifier.height(14.dp)); SettingsButton("Show networks", width = 150.dp) {
                if (WatchSystem.setLocation(context, true)) Grants.revision++
                else runCatching { context.startActivity(WatchSystem.locationPage()) }.onFailure { world.refuse() }
            } }
            world.items.isEmpty() -> { Spacer(Modifier.height(10.dp)); Words("Looking...") }
            else -> world.items.forEach { w -> key(w.name) {
                SettingsRow(w.name, Icon.WIFI, {
                    if (!w.connected) SettingsNav.radio(helper) { if (!WifiLogic.asksPassword(w)) world.join(w, null); SettingsNav.network(w) }
                }, mark = if (w.connected) Icon.TICK else if (WifiLogic.asksPassword(w)) Icon.LOCK else null, lit = w.connected, bars = w.level)
            } }
        }
    }
}

@Composable
private fun JoinPage(active: Boolean) {
    val world = WifiWorld
    val item = SettingsNav.network ?: return
    DisposableEffect(item.name) { onDispose { world.leaveJoining() } }
    when (world.joining) {
        Joining.NONE -> if (WifiLogic.asksPassword(item)) Keyboard(digitsOnly = false, ready = WifiLogic::passwordOk, start = world.typed, title = item.name) { world.join(item, it) }
        Joining.TRYING -> SettingsMessage(Icon.WIFI, "Joining", item.name)
        Joining.JOINED -> Ready(active, item.name)
        // whatever went wrong, what was typed is still there to check and put right
        Joining.AWAY -> SettingsMessage(Icon.WIFI, "Out of range", item.name, action = "OK") { if (WifiLogic.asksPassword(item)) world.leaveJoining(keep = true) else SettingsNav.back() }
        // a saved network's password belongs to the watch's own set-up, which the helper may not change
        Joining.WRONG -> if (WifiLogic.asksPassword(item)) SettingsMessage(Icon.WIFI, "Wrong password", item.name, action = "Try again") { world.leaveJoining(keep = true) }
            else SettingsMessage(Icon.WIFI, "Wrong password", "Change it in watch set-up", action = "OK") { SettingsNav.back() }
        Joining.LOCKED -> SettingsMessage(Icon.WIFI, item.name, "Change it in watch set-up", action = "OK") { if (WifiLogic.asksPassword(item)) world.leaveJoining(keep = true) else SettingsNav.back() }
        Joining.FAILED -> SettingsMessage(Icon.WIFI, "Did not join", item.name, action = "Try again") {
            if (WifiLogic.asksPassword(item)) world.leaveJoining(keep = true) else world.join(item, null)
        }
    }
}

/** One slider: the screen itself answers every step. */
@Composable
private fun BrightnessPage(active: Boolean) {
    val context = LocalContext.current
    val level = remember(Grants.revision, active) { ScreenGlow.step(context) }
    fun set(to: Int) { ScreenGlow.set(context, to); Grants.revision++ }
    LaunchedEffect(active) { if (active) SettingsNav.crown.collect { set(ScreenGlow.step(context) + it) } }
    Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
        IconBadge(Icon.BRIGHTNESS, 46.dp)
        Spacer(Modifier.height(16.dp))
        Bubbles(level, ScreenLogic.STEPS, Modifier.size(136.dp, 26.dp))
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Sign("Darker", false, level > 1) { set(level - 1) }
            Sign("Brighter", true, level < ScreenLogic.STEPS) { set(level + 1) }
        }
    }
}
