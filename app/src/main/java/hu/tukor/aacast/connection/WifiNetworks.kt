package hu.tukor.aacast.connection

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import hu.tukor.aacast.Prefs

object WifiNetworks {

    private const val UNKNOWN_SSID = "<unknown ssid>"

    fun hasLocationPermission(context: Context): Boolean =
        granted(context, Manifest.permission.ACCESS_FINE_LOCATION) &&
            granted(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION)

    @Suppress("DEPRECATION")
    fun currentSsid(context: Context): String? {
        val info = runCatching { context.getSystemService(WifiManager::class.java)?.connectionInfo }.getOrNull()
            ?: return null
        val ssid = info.ssid?.removeSurrounding("\"").orEmpty()
        return ssid.takeIf { it.isNotEmpty() && it != UNKNOWN_SSID }
    }

    fun allowed(context: Context): Set<String> = Prefs.allowedWifi(context)

    fun isBlocked(context: Context, ssid: String?): Boolean {
        val list = allowed(context)
        return ssid != null && list.isNotEmpty() && ssid !in list
    }

    fun add(context: Context, ssid: String): Boolean {
        val list = allowed(context)
        if (ssid in list) return false
        Prefs.setAllowedWifi(context, list + ssid)
        return true
    }

    fun remove(context: Context, ssid: String) = Prefs.setAllowedWifi(context, allowed(context) - ssid)

    private fun granted(context: Context, permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
}
