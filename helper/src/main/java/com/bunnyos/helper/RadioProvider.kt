@file:Suppress("DEPRECATION")

package com.bunnyos.helper

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.os.Binder
import android.os.Bundle
import android.util.Log

/**
 * The radio switches bunnyOS may not touch itself. Each call answers `ok`.
 * A Wi-Fi password goes straight to the system and is never kept or logged here.
 */
@SuppressLint("MissingPermission")
class RadioProvider : ContentProvider() {
    private val wifi get() = context!!.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private val bluetooth get() = (context!!.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val caller = Binder.getCallingUid()
        if (context!!.packageManager.checkSignatures(caller, android.os.Process.myUid()) != PackageManager.SIGNATURE_MATCH)
            throw SecurityException("not bunnyOS")
        // from here on the radios see this app asking, not its caller
        val token = Binder.clearCallingIdentity()
        try {
            return when (method) {
                "wifi" -> ok(wifi.setWifiEnabled(arg == "on"))
                "bluetooth" -> ok(bluetooth?.let { if (arg == "on") it.enable() else it.disable() } ?: false)
                "join" -> join(arg.orEmpty(), extras?.getString("password"), extras?.getString("security").orEmpty())
                "why" -> Bundle().apply { putString("why", why(arg.orEmpty())) }
                "forget" -> ok(forget(arg.orEmpty()))
                "saved" -> Bundle().apply { putStringArrayList("names", ArrayList(saved().map { it.SSID.removeSurrounding("\"") }.distinct())) }
                else -> ok(false)
            }
        } finally {
            Binder.restoreCallingIdentity(token)
        }
    }

    private fun ok(value: Boolean) = Bundle().apply { putBoolean("ok", value) }
    private fun no(why: String) = Bundle().apply { putBoolean("ok", false); putString("why", why) }

    private fun saved(): List<WifiConfiguration> = wifi.configuredNetworks.orEmpty()

    private fun named(ssid: String) = saved().filter { it.SSID == "\"$ssid\"" }.distinctBy { it.networkId }

    /** In the last scan, or the one the watch is on. */
    private fun near(ssid: String) =
        wifi.scanResults.orEmpty().any { it.SSID == ssid } || wifi.connectionInfo?.ssid == "\"$ssid\""

    /** Why [ssid] is not joining: "password" only when the watch itself has found the password wrong. */
    private fun why(ssid: String): String? {
        if (named(ssid).any(::wrongPassword)) return "password"
        return if (near(ssid)) null else "range"
    }

    /** The watch's own verdict; the SDK hides it, so it is read by name, and is false wherever this Android will not say. */
    private fun wrongPassword(config: WifiConfiguration): Boolean = runCatching {
        val status = WifiConfiguration::class.java.getMethod("getNetworkSelectionStatus").invoke(config)!!
        val reason = status.javaClass.getMethod("getNetworkSelectionDisableReason").invoke(status) as Int
        reason == status.javaClass.getField("DISABLED_BY_WRONG_PASSWORD").getInt(null)
    }.onFailure { Log.w("bunnyOS.helper", "no disable reason: ${it.javaClass.simpleName}") }.getOrDefault(false)

    private fun join(ssid: String, password: String?, security: String): Bundle {
        if (!near(ssid)) return no("range")
        val old = named(ssid).firstOrNull()
        // already saved and no new password: just go back to it
        if (password == null && old != null) return ok(connect(old.networkId))
        if (password == null && security != "open") return ok(false)
        val config = WifiConfiguration().apply {
            SSID = "\"$ssid\""
            when (security) {
                "open" -> setSecurityParams(WifiConfiguration.SECURITY_TYPE_OPEN)
                "sae" -> setSecurityParams(WifiConfiguration.SECURITY_TYPE_SAE)
                else -> setSecurityParams(WifiConfiguration.SECURITY_TYPE_PSK)
            }
            if (password != null) preSharedKey = "\"$password\""
        }
        val id = wifi.addNetwork(config)
        // one saved by the watch's own set-up may only be changed there
        if (id < 0) return if (old != null) no("locked") else ok(false)
        return ok(connect(id))
    }

    private fun connect(id: Int): Boolean = wifi.enableNetwork(id, true) && wifi.reconnect()

    /** Removes the network; one saved by the system's own set-up cannot be removed by an app, so it is told not to join it again. */
    private fun forget(ssid: String): Boolean {
        val mine = named(ssid)
        val gone = mine.map { wifi.removeNetwork(it.networkId) || wifi.disableNetwork(it.networkId) }
        // joining one network by name turns the others off; with that one gone they may be used again
        saved().filter { it.SSID != "\"$ssid\"" }.forEach { wifi.enableNetwork(it.networkId, false) }
        wifi.reconnect()
        return mine.isNotEmpty() && gone.all { it }
    }

    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?) = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
}
