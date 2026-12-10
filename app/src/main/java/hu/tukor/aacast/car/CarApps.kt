package hu.tukor.aacast.car

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import hu.tukor.aacast.Prefs

object CarApps {

    const val YOUTUBE = "com.google.android.youtube"
    const val SAMSUNG_VIDEO = "com.samsung.android.video"
    const val SAMSUNG_PLAYER = "com.samsung.android.video/.player.activity.MoviePlayer"
    const val MAPS = "com.google.android.apps.maps"

    val VIDEO_APPS = listOf(
        YOUTUBE,
        SAMSUNG_VIDEO,
        "com.sec.android.app.myfiles",
        "com.netflix.mediaclient",
        "com.disney.disneyplus",
        "com.wbd.stream",
        "com.amazon.avod.thirdpartyclient",
        "org.videolan.vlc",
        "com.sec.android.gallery3d",
        "com.android.chrome",
    )

    private val DRM_PROTECTED = setOf(
        "com.netflix.mediaclient",
        "com.disney.disneyplus",
        "com.wbd.stream",
        "com.amazon.avod.thirdpartyclient",
    )

    private val DEFAULT_SELECTION: Set<String> = (VIDEO_APPS + MAPS).toSet()

    fun selected(context: Context): Set<String> = Prefs.carApps(context) ?: DEFAULT_SELECTION

    fun selectedInOrder(context: Context): List<String> {
        val selected = selected(context)
        val saved = Prefs.carAppOrder(context).filter { it in selected }
        return saved + defaultOrder(context.packageManager, selected).filter { it !in saved }
    }

    fun pickerOrder(context: Context, withMap: Boolean): List<String> {
        val pm = context.packageManager
        val ordered = selectedInOrder(context).filter { (withMap || it != MAPS) && info(pm, it) != null }
        val lastUsed = Prefs.recentApps(context).firstOrNull { it in ordered && it != MAPS }
        return listOfNotNull(lastUsed) + ordered.filter { it != lastUsed }
    }

    private fun defaultOrder(pm: PackageManager, selected: Set<String>): List<String> {
        val apps = selected - MAPS
        val known = VIDEO_APPS.filter { it in apps }
        val others = (apps - VIDEO_APPS.toSet()).sortedBy { label(pm, it).lowercase() }
        val ordered = (known + others).sortedBy { it in DRM_PROTECTED }
        return if (MAPS in selected) ordered.take(1) + MAPS + ordered.drop(1) else ordered
    }

    fun info(pm: PackageManager, pkg: String): ApplicationInfo? = try {
        pm.getApplicationInfo(pkg, 0)
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    fun label(pm: PackageManager, pkg: String): String =
        info(pm, pkg)?.let { pm.getApplicationLabel(it).toString() } ?: pkg

    fun launcherComponent(pm: PackageManager, pkg: String): String? =
        pm.getLaunchIntentForPackage(pkg)?.component?.flattenToShortString()

    fun isLaunchable(pm: PackageManager, pkg: String) = pkg == SAMSUNG_VIDEO || pm.getLaunchIntentForPackage(pkg) != null

    fun drmNote(pkg: String): String? = if (pkg in DRM_PROTECTED) "Fekete kép (DRM)" else null

    fun withArticle(name: String): String {
        val startsWithVowel = name.firstOrNull()?.lowercaseChar()?.let { it in VOWELS } == true
        return (if (startsWithVowel) "Az " else "A ") + name
    }

    private const val VOWELS = "aáeéiíoóöőuúüű"
}
