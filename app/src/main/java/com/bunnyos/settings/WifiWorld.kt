@file:Suppress("DEPRECATION")

package com.bunnyos.settings

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.SupplicantState
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.bunnyos.location.hasPermission
import java.util.concurrent.Executors

/** How joining a network is going. */
/** AWAY: not in range. WRONG: the watch says the password is wrong. LOCKED: saved by the watch's set-up, which only it may change. */
internal enum class Joining { NONE, TRYING, JOINED, FAILED, AWAY, WRONG, LOCKED }

/** The networks around the watch. It looks only between [open] and [close], while the Wi-Fi pages are on screen. */
@SuppressLint("MissingPermission")
internal object WifiWorld {
    var items by mutableStateOf<List<WifiItem>>(emptyList()); private set
    var radios by mutableStateOf(Radios(false, false)); private set
    /** A switch has been pressed and the radios have not settled yet. */
    var busy by mutableStateOf(false); private set
    /** The last switch did not move, until the child has read so. */
    var refused by mutableStateOf(false); private set
    var joining by mutableStateOf(Joining.NONE); private set
    /** What was typed for the network being joined, so a wrong one can be put right. Only ever held here, never saved or logged. */
    var typed by mutableStateOf(""); private set
    private var target: String? = null

    private var app: Context? = null
    private var saved: Set<String> = emptySet()
    private val main = Handler(Looper.getMainLooper())
    private val work = Executors.newSingleThreadExecutor()
    private val wifi get() = app?.getSystemService(WifiManager::class.java)
    /** The network being joined was not saved before: if it can not be joined, nothing of it is left behind. */
    private var fresh: WifiItem? = null
    private val giveUp = Runnable { if (joining == Joining.TRYING) ask(last = true) }
    /** The watch may say why a join is not working before it gives up. */
    private val check = object : Runnable { override fun run() { if (joining == Joining.TRYING) { ask(last = false); main.postDelayed(this, CHECK_MS) } } }
    private val rescan = object : Runnable { override fun run() { wifi?.startScan(); main.postDelayed(this, SCAN_MS) } }

    private val receiver = object : BroadcastReceiver() { override fun onReceive(context: Context, intent: Intent) = refresh() }

    fun allowed(context: Context) = hasPermission(context)

    fun open(context: Context) {
        if (app != null) return
        val ctx = context.applicationContext
        app = ctx
        val filter = IntentFilter().apply {
            addAction(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION); addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
            addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION); addAction(android.net.ConnectivityManager.CONNECTIVITY_ACTION)
        }
        ContextCompat.registerReceiver(ctx, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        reload()
        main.post(rescan)
    }

    fun close() {
        val ctx = app ?: return
        if (joining == Joining.TRYING) failed()
        runCatching { ctx.unregisterReceiver(receiver) }
        main.removeCallbacks(rescan); main.removeCallbacks(giveUp); main.removeCallbacks(check)
        app = null; items = emptyList(); joining = Joining.NONE; target = null
    }

    private fun connectedName(): String? =
        wifi?.connectionInfo?.takeIf { it.supplicantState == SupplicantState.COMPLETED }?.let { WifiLogic.cleanName(it.ssid) }

    fun look(context: Context) { radios = WatchSystem.radios(context) }

    private fun refresh() {
        val ctx = app ?: return
        if (!busy) radios = WatchSystem.radios(ctx)
        val now = connectedName()
        if (joining == Joining.TRYING && now != null && now == target) { joining = Joining.JOINED; fresh = null; main.removeCallbacks(giveUp); main.removeCallbacks(check); reload() }
        items = if (!radios.wifi || !allowed(ctx)) emptyList()
        else WifiLogic.steady(items, WifiLogic.list(runCatching { wifi?.scanResults }.getOrNull().orEmpty().map { Sighting(it.SSID.orEmpty(), it.capabilities.orEmpty(), it.level) }, saved, now))
    }

    /** Asks the helper which networks are saved, then draws the list again. */
    private fun reload() {
        val ctx = app ?: return
        work.execute { val names = WatchSystem.savedNetworks(ctx); main.post { saved = names; refresh() } }
        refresh()
    }

    /** One of the radio switches. It shows its new place at once, and the true one when the radios have settled. */
    fun switch(context: Context, plan: RadioPlan, expected: Radios) {
        if (busy) return
        val ctx = context.applicationContext
        busy = true; radios = expected
        work.execute {
            val ok = WatchSystem.apply(ctx, plan)
            main.postDelayed({ busy = false; refused = !ok; radios = WatchSystem.radios(ctx); refresh(); if (radios.wifi) wifi?.startScan() }, if (ok) SETTLED_MS else 0)
        }
    }

    fun refuse() { refused = true }
    fun leaveRefused() { refused = false }

    /** A wrong password would otherwise be kept, and the watch held off the network it was on. */
    private fun failed(why: Joining = Joining.FAILED) {
        joining = why
        main.removeCallbacks(giveUp); main.removeCallbacks(check)
        fresh?.let(::forget); fresh = null
    }

    /** Asks the helper why the network being joined has not joined; at the [last] check, no answer is a plain failure. */
    private fun ask(last: Boolean) {
        val ctx = app ?: return
        val name = target ?: return
        work.execute {
            val why = WatchSystem.why(ctx, name)
            main.post { if (joining == Joining.TRYING && target == name && (last || why != null)) failed(WifiLogic.missed(why)) }
        }
    }

    fun join(item: WifiItem, password: String?) {
        val ctx = app ?: return
        target = item.name
        if (password != null) typed = password
        // the radio would look for it until it gave up
        if (!item.near && !item.connected) { joining = Joining.AWAY; return }
        fresh = item.takeIf { !it.saved }
        joining = Joining.TRYING
        main.removeCallbacks(giveUp); main.postDelayed(giveUp, JOIN_MS)
        main.removeCallbacks(check); main.postDelayed(check, CHECK_MS)
        work.execute {
            val answer = WatchSystem.join(ctx, item.name, item.security, password)
            main.post { if (joining == Joining.TRYING && target == item.name) { if (answer == WatchSystem.JOINING) refresh() else failed(WifiLogic.missed(answer)) } }
        }
    }

    fun forget(item: WifiItem) {
        val ctx = app ?: return
        work.execute { WatchSystem.forget(ctx, item.name); main.post(::reload) }
    }

    /** [keep] holds what was typed, for typing it again. */
    fun leaveJoining(keep: Boolean = false) { if (joining == Joining.TRYING) failed(); joining = Joining.NONE; target = null; if (!keep) typed = ""; main.removeCallbacks(giveUp); main.removeCallbacks(check) }

    private const val SCAN_MS = 35_000L
    private const val SETTLED_MS = 2500L
    private const val JOIN_MS = 25_000L
    private const val CHECK_MS = 3_000L
}
