package hu.tukor.aacast

import android.content.Context
import androidx.core.content.edit

object Prefs {
    private const val FILE = "settings"
    private const val KEY_LAST_APP = "last_app"
    private const val KEY_RECENT_APPS = "recent_apps"
    private const val KEY_CAR_APPS = "car_apps"
    private const val MAX_RECENT_APPS = 3
    private const val KEY_MAP = "map_enabled"
    private const val KEY_SHARED = "shared_video"
    private const val KEY_SHARED_AT = "shared_video_at"
    private const val KEY_ADB_PAIRED = "adb_paired"
    private const val KEY_ALLOWED_WIFI = "allowed_wifi"
    private const val KEY_ADB_WIFI_BY_APP = "adb_wifi_by_app"
    private const val KEY_AUTO_OPEN = "auto_open_on_connect"

    /** Az utoljára az autón futtatott app; a következő indításkor választó nélkül ez indul. */
    fun lastApp(context: Context): String? = prefs(context).getString(KEY_LAST_APP, null)

    fun setLastApp(context: Context, pkg: String) {
        val recent = (listOf(pkg) + recentApps(context).filter { it != pkg }).take(MAX_RECENT_APPS)
        prefs(context).edit {
            putString(KEY_LAST_APP, pkg)
            putString(KEY_RECENT_APPS, recent.joinToString(","))
        }
    }

    /** Az autós appválasztóban felkínált appok (a telefonon választhatók). Null: még nem választottak. */
    fun carApps(context: Context): Set<String>? = prefs(context).getStringSet(KEY_CAR_APPS, null)?.toSet()

    fun setCarApps(context: Context, packages: Set<String>) =
        prefs(context).edit { putStringSet(KEY_CAR_APPS, packages.toSet()) }

    /** A legutóbb az autón futtatott appok, a legutolsó elöl (az appválasztó sorrendjéhez). */
    fun recentApps(context: Context): List<String> =
        prefs(context).getString(KEY_RECENT_APPS, null)?.split(',')?.filter { it.isNotEmpty() }
            ?: listOfNotNull(lastApp(context))

    /** A telefonról az autóra küldött, még el nem indított videó ([SharedVideo]) és a küldés ideje. */
    fun sharedVideo(context: Context): Pair<String, Long>? {
        val p = prefs(context)
        val value = p.getString(KEY_SHARED, null) ?: return null
        return value to p.getLong(KEY_SHARED_AT, 0)
    }

    fun setSharedVideo(context: Context, value: String?) = prefs(context).edit {
        if (value == null) {
            remove(KEY_SHARED)
            remove(KEY_SHARED_AT)
        } else {
            putString(KEY_SHARED, value)
            putLong(KEY_SHARED_AT, System.currentTimeMillis())
        }
    }

    /** A Térkép a videó mellett, a bal oldalon. */
    fun mapEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_MAP, false)

    fun setMapEnabled(context: Context, enabled: Boolean) = prefs(context).edit { putBoolean(KEY_MAP, enabled) }

    /** Megtörtént-e az egyszeri párosítás a vezeték nélküli hibakereséssel. */
    fun adbPaired(context: Context): Boolean = prefs(context).getBoolean(KEY_ADB_PAIRED, false)

    fun setAdbPaired(context: Context, paired: Boolean) = prefs(context).edit { putBoolean(KEY_ADB_PAIRED, paired) }

    /** Az engedélyezett Wi-Fi hálózatok nevei ([WifiNetworks]). */
    fun allowedWifi(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_ALLOWED_WIFI, null)?.toSet().orEmpty()

    fun setAllowedWifi(context: Context, ssids: Set<String>) =
        prefs(context).edit { putStringSet(KEY_ALLOWED_WIFI, ssids.toSet()) }

    /** A vezeték nélküli hibakeresést az app kapcsolta be (és ezért neki kell kikapcsolnia). */
    fun adbWifiByApp(context: Context): Boolean = prefs(context).getBoolean(KEY_ADB_WIFI_BY_APP, false)

    fun setAdbWifiByApp(context: Context, value: Boolean) =
        prefs(context).edit { putBoolean(KEY_ADB_WIFI_BY_APP, value) }

    /** Autócsatlakozáskor az AA Cast magától előtérbe kerüljön az autó kijelzőjén. */
    fun autoOpenOnConnect(context: Context): Boolean = prefs(context).getBoolean(KEY_AUTO_OPEN, true)

    fun setAutoOpenOnConnect(context: Context, enabled: Boolean) =
        prefs(context).edit { putBoolean(KEY_AUTO_OPEN, enabled) }

    private fun prefs(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}
