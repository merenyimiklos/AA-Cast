package hu.tukor.aacast

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.WifiManager

/**
 * Az engedélyezett Wi-Fi hálózatok: az AA Cast csak ezeken kapcsolja be magától a vezeték nélküli
 * hibakeresést, így más hálózaton (otthon, munkahelyen) nem ugrik fel a rendszer engedélykérése.
 *
 * Üres listánál bármelyik hálózaton indulhat. Az első sikeres autós indítás hálózata (az autós
 * adapter Wi-Fi-je) magától felkerül, és az autón az Újrapróbálás gomb is felveszi az aktuálisat.
 *
 * A Wi-Fi nevét az Android csak helyengedéllyel adja ki (háttérben a „mindig” változattal).
 */
object WifiNetworks {

    private const val UNKNOWN_SSID = "<unknown ssid>"

    fun hasLocationPermission(context: Context): Boolean =
        granted(context, Manifest.permission.ACCESS_FINE_LOCATION) &&
            granted(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION)

    /** Az aktuális Wi-Fi neve, vagy null, ha nincs Wi-Fi, vagy nem olvasható (nincs helyengedély / ki van kapcsolva). */
    @Suppress("DEPRECATION")
    fun currentSsid(context: Context): String? {
        val info = runCatching { context.getSystemService(WifiManager::class.java)?.connectionInfo }.getOrNull()
            ?: return null
        val ssid = info.ssid?.removeSurrounding("\"").orEmpty()
        return ssid.takeIf { it.isNotEmpty() && it != UNKNOWN_SSID }
    }

    fun allowed(context: Context): Set<String> = Prefs.allowedWifi(context)

    /** Igaz, ha a hálózat ismert, van lista, és nincs rajta. */
    fun isBlocked(context: Context, ssid: String?): Boolean {
        val list = allowed(context)
        return ssid != null && list.isNotEmpty() && ssid !in list
    }

    /** Felveszi a listára; igaz, ha új volt. */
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
