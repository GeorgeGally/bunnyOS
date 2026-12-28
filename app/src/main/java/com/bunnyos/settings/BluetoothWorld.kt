package com.bunnyos.settings

import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat

/**
 * Finding, pairing and connecting headphones and speakers. It listens only between [open] and [close],
 * while the Bluetooth pages are on screen. Once connected, the system itself moves music and the Friend's
 * voice to the headphones, and back to the speaker when they go.
 */
@SuppressLint("MissingPermission") // every way in is behind [allowed]
internal object BluetoothWorld {
    private const val TAG = "bunnyOS.settings"
    val permissions: Array<String> =
        if (Build.VERSION.SDK_INT >= 31) arrayOf(android.Manifest.permission.BLUETOOTH_SCAN, android.Manifest.permission.BLUETOOTH_CONNECT)
        else arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION)

    var items by mutableStateOf<Map<String, BtItem>>(emptyMap()); private set
    var search by mutableStateOf<Search>(Search.Idle); private set
    var on by mutableStateOf(false); private set
    var pairing by mutableStateOf<Pairing>(Pairing.Idle); private set
    /** The device a connection is being made to, until it is made or given up. */
    var connecting by mutableStateOf<String?>(null); private set
    /** The device that did not answer, until it is tried again or left. */
    var missed by mutableStateOf<String?>(null); private set

    private var app: Context? = null
    private val main = Handler(Looper.getMainLooper())
    private var a2dp: BluetoothProfile? = null
    private var headset: BluetoothProfile? = null
    private val adapter: BluetoothAdapter? get() = app?.getSystemService(BluetoothManager::class.java)?.adapter
    /** The radio is in the middle of a round. */
    private var scanning = false
    /** Everything heard in this search; what an earlier one found goes once this one ends without it. */
    private val heard = mutableSetOf<String>()
    private val round = Runnable { startRound() }
    private val timeUp = Runnable { search(SearchEvent.TIME_UP) }
    private val giveUp = Runnable { missed = connecting; connecting = null }
    private val pairTimeout = Runnable { (pairing as? Pairing.Working)?.let { on(PairEvent.Lost(it.address)) } }

    fun allowed(context: Context) = permissions.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private val profiles = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            if (app == null) { adapter?.closeProfileProxy(profile, proxy); return }
            if (profile == BluetoothProfile.A2DP) a2dp = proxy else headset = proxy
            refresh()
        }
        override fun onServiceDisconnected(profile: Int) { if (profile == BluetoothProfile.A2DP) a2dp = null else headset = null }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            @Suppress("DEPRECATION")
            val device: BluetoothDevice? = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
            when (intent.action) {
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    on = adapter?.isEnabled == true
                    if (on) { proxies(); refresh() } else { search(SearchEvent.STOP); scanning = false; items = emptyMap(); connecting = null; a2dp = null; headset = null }
                }
                BluetoothAdapter.ACTION_DISCOVERY_STARTED -> scanning = true
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> if (scanning) { scanning = false; search(SearchEvent.ROUND_OVER) }
                BluetoothDevice.ACTION_FOUND, BluetoothDevice.ACTION_NAME_CHANGED, BluetoothDevice.ACTION_CLASS_CHANGED -> device?.let {
                    if (intent.action == BluetoothDevice.ACTION_FOUND) heard += it.address
                    val rssi = intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE).toInt()
                    put(it, rssi.takeIf { r -> r != Short.MIN_VALUE.toInt() })
                }
                BluetoothDevice.ACTION_PAIRING_REQUEST -> device?.let {
                    val variant = intent.getIntExtra(BluetoothDevice.EXTRA_PAIRING_VARIANT, -1)
                    val before = pairing
                    on(PairEvent.Request(it.address, variant, intent.getIntExtra(BluetoothDevice.EXTRA_PAIRING_KEY, 0)))
                    // a code typed here is the whole answer: the system need not ask as well
                    if (pairing != before && pairing is Pairing.AskPin && isOrderedBroadcast) abortBroadcast()
                }
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> device?.let {
                    when (intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)) {
                        BluetoothDevice.BOND_BONDED -> { val ours = pairing !is Pairing.Idle; on(PairEvent.Bonded(it.address)); if (ours) connect(it.address) }
                        BluetoothDevice.BOND_NONE -> on(PairEvent.Lost(it.address))
                    }
                    refresh()
                }
                else -> {
                    if (device != null && device.address == connecting && connected(device)) { main.removeCallbacks(giveUp); connecting = null }
                    refresh()
                }
            }
        }
    }

    fun open(context: Context) {
        if (app != null || !allowed(context)) return
        val ctx = context.applicationContext
        app = ctx
        on = adapter?.isEnabled == true
        val filter = IntentFilter().apply {
            priority = IntentFilter.SYSTEM_HIGH_PRIORITY
            listOf(
                BluetoothAdapter.ACTION_STATE_CHANGED, BluetoothAdapter.ACTION_DISCOVERY_STARTED, BluetoothAdapter.ACTION_DISCOVERY_FINISHED,
                BluetoothDevice.ACTION_FOUND, BluetoothDevice.ACTION_NAME_CHANGED, BluetoothDevice.ACTION_CLASS_CHANGED,
                BluetoothDevice.ACTION_PAIRING_REQUEST, BluetoothDevice.ACTION_BOND_STATE_CHANGED,
                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED, BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED,
                BluetoothDevice.ACTION_ACL_CONNECTED, BluetoothDevice.ACTION_ACL_DISCONNECTED,
            ).forEach(::addAction)
        }
        // these all come from the Bluetooth system app, which is not part of the core system process
        ContextCompat.registerReceiver(ctx, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        if (on) { proxies(); refresh() }
    }

    fun close() {
        val ctx = app ?: return
        stopLooking()
        runCatching { ctx.unregisterReceiver(receiver) }
        a2dp?.let { adapter?.closeProfileProxy(BluetoothProfile.A2DP, it) }
        headset?.let { adapter?.closeProfileProxy(BluetoothProfile.HEADSET, it) }
        main.removeCallbacks(giveUp); main.removeCallbacks(pairTimeout)
        a2dp = null; headset = null; app = null
        items = emptyMap(); scanning = false; connecting = null; missed = null; pairing = Pairing.Idle
    }

    private fun proxies() {
        val ctx = app ?: return
        if (a2dp == null) adapter?.getProfileProxy(ctx, profiles, BluetoothProfile.A2DP)
        if (headset == null) adapter?.getProfileProxy(ctx, profiles, BluetoothProfile.HEADSET)
    }

    private fun connected(device: BluetoothDevice) =
        listOfNotNull(a2dp, headset).any { runCatching { it.getConnectionState(device) }.getOrNull() == BluetoothProfile.STATE_CONNECTED }

    /** A phone carries no music from here, so for it any link counts. Android has no public way to ask. */
    private fun linked(device: BluetoothDevice) =
        runCatching { BluetoothDevice::class.java.getMethod("isConnected").invoke(device) as Boolean }.getOrDefault(false)

    private fun item(device: BluetoothDevice, rssi: Int?): BtItem {
        val type = device.bluetoothClass
        val kind = BtLogic.kind(type?.majorDeviceClass, type?.deviceClass, type?.hasService(BluetoothClass.Service.AUDIO) == true)
        return BtItem(
            device.address, device.alias ?: device.name, kind,
            device.bondState == BluetoothDevice.BOND_BONDED, connected(device) || kind == DeviceKind.OTHER && linked(device),
            rssi ?: items[device.address]?.rssi ?: -127, device.type == BluetoothDevice.DEVICE_TYPE_LE,
        )
    }

    private fun put(device: BluetoothDevice, rssi: Int?) { items = items + (device.address to item(device, rssi)) }

    private fun refresh() {
        val bonded = adapter?.bondedDevices.orEmpty()
        val keep = items.filter { (address, _) -> bonded.none { it.address == address } }.mapValues { it.value.copy(bonded = false, connected = false) }
        items = keep + bonded.associate { it.address to item(it, null) }
    }

    /** Starts a new search. What is already listed stays while it runs. */
    fun look() {
        heard.clear()
        main.removeCallbacks(timeUp); main.postDelayed(timeUp, SearchLogic.LIMIT_MS)
        search(SearchEvent.BEGIN)
    }

    fun stopLooking() = search(SearchEvent.STOP)

    private fun search(event: SearchEvent) {
        val before = search
        search = SearchLogic.next(before, event)
        if (search == before && event != SearchEvent.BEGIN) return
        main.removeCallbacks(round)
        if (search is Search.Looking) { main.postDelayed(round, GAP_MS); return }
        main.removeCallbacks(timeUp)
        scanning = false
        runCatching { adapter?.cancelDiscovery() }
        if (search == Search.Done) items = items.filterValues { it.bonded || it.address in heard }
    }

    /** One round finds both classic and low energy devices. A radio that is not ready yet is asked again. */
    private fun startRound() {
        if (search !is Search.Looking) return
        if (adapter?.isDiscovering == true || adapter?.startDiscovery() == true) scanning = true
        else main.postDelayed(round, GAP_MS)
    }

    private fun on(event: PairEvent) {
        pairing = PairLogic.next(pairing, event)
        main.removeCallbacks(pairTimeout)
        if (pairing is Pairing.Working) main.postDelayed(pairTimeout, PAIR_MS)
    }

    private fun device(address: String) = adapter?.getRemoteDevice(address)

    /**
     * Android lets only itself give the last yes to a pairing, with a small prompt that belongs to the Wear Settings app.
     * With that app disabled (tools/lockdown.sh) nobody answers, and [pairTimeout] ends the wait.
     */
    fun pair(address: String) {
        // a radio busy looking around pairs badly
        stopLooking()
        on(PairEvent.Start(address))
        if (device(address)?.createBond() != true) on(PairEvent.Lost(address))
    }

    fun sendPin(address: String, pin: String) {
        val sent = device(address)?.setPin(pin.toByteArray()) == true
        on(if (sent) PairEvent.PinSent(address) else PairEvent.Lost(address))
    }

    fun leavePairing() = on(PairEvent.Leave)

    fun connect(address: String) {
        stopLooking()
        connecting = address; missed = null
        main.removeCallbacks(giveUp); main.postDelayed(giveUp, CONNECT_MS)
        profiles("connect", address)
    }

    fun leaveMissed() { missed = null }

    fun disconnect(address: String) = profiles("disconnect", address)

    /** There is no public way to connect a paired device, only this one every Bluetooth app uses. */
    private fun profiles(method: String, address: String) {
        val device = device(address) ?: return
        for (p in listOfNotNull(a2dp, headset)) runCatching { p.javaClass.getMethod(method, BluetoothDevice::class.java).invoke(p, device) }
            .onFailure { Log.w(TAG, "$method refused: ${(it.cause ?: it).javaClass.simpleName}") }
    }

    fun forget(address: String) {
        val device = device(address) ?: return
        runCatching { BluetoothDevice::class.java.getMethod("removeBond").invoke(device) }.onFailure { Log.w(TAG, "forget refused: ${(it.cause ?: it).javaClass.simpleName}") }
    }

    private const val GAP_MS = 500L
    private const val PAIR_MS = 40_000L
    private const val CONNECT_MS = 12_000L
}
