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

    fun pickerOrder(context: Context, withMap: Boolean): List<String> {
        val pm = context.packageManager
        val selected = selected(context)
        val apps = selected - MAPS
        val known = VIDEO_APPS.filter { it in apps }
        val others = (apps - VIDEO_APPS.toSet()).sortedBy { label(pm, it).lowercase() }
        val recent = Prefs.recentApps(context).filter { it in apps }
        val rest = (known + others).filter { it !in recent }.sortedBy { it in DRM_PROTECTED }
        val ordered = (recent + rest).filter { info(pm, it) != null }
        val showMap = withMap && MAPS in selected && info(pm, MAPS) != null
        return if (showMap) ordered.take(1) + MAPS + ordered.drop(1) else ordered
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
