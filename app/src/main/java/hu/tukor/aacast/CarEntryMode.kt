package hu.tukor.aacast

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import hu.tukor.aacast.car.CarActivity

/**
 * Az autó indítójában két belépési út van:
 * - [CarActivity] (CAR_LAUNCHER): parked/játék mód, egyszerűsített alsó sáv
 * - [hu.tukor.aacast.car.SecondScreenCarAppService]: sablonos navigáció, **gyári AA sáv appokkal**
 *
 * Az Android Auto a sablonos (TEMPLATE) appot csak akkor engedi az indítóba, ha a telepítő
 * a Play Áruház (és a telepítést a rendszer csomagtelepítője indította — pl. KingInstaller).
 * Ilyenkor a [CarActivity]-t kikapcsoljuk, hogy az indító a sablonos utat adja.
 * Egyébként a [CarActivity] marad fallback, különben eltűnne az ikon.
 */
object CarEntryMode {

    private const val PLAY_STORE = "com.android.vending"
    private val PACKAGE_INSTALLERS = setOf(
        "com.google.android.packageinstaller",
        "com.android.packageinstaller",
    )

    data class Status(
        /** true: sablonos út várható (gyári AA sáv). */
        val preferTemplate: Boolean,
        val installer: String?,
        val initiating: String?,
        val carActivityEnabled: Boolean,
    )

    fun status(context: Context): Status {
        val pm = context.packageManager
        val source = runCatching { pm.getInstallSourceInfo(context.packageName) }.getOrNull()
        val installer = source?.installingPackageName
        val initiating = source?.initiatingPackageName
        // Ugyanaz a szabály, amit az AA 17.7 a Play-telepítő elfogadásánál néz.
        val preferTemplate = installer == PLAY_STORE && initiating in PACKAGE_INSTALLERS
        val carActivity = ComponentName(context, CarActivity::class.java)
        val enabled = pm.getComponentEnabledSetting(carActivity) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        return Status(preferTemplate, installer, initiating, enabled)
    }

    /** Induláskor: Play-telepítésnél kikapcsolja a [CarActivity]-t, különben visszakapcsolja. */
    fun apply(context: Context): Status {
        val appContext = context.applicationContext
        val before = status(appContext)
        val carActivity = ComponentName(appContext, CarActivity::class.java)
        val target = if (before.preferTemplate) {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        }
        val current = appContext.packageManager.getComponentEnabledSetting(carActivity)
        val changed = current != target
        if (changed) {
            appContext.packageManager.setComponentEnabledSetting(
                carActivity,
                target,
                PackageManager.DONT_KILL_APP,
            )
        }
        val after = status(appContext)
        if (changed || lastLoggedPreferTemplate != after.preferTemplate) {
            lastLoggedPreferTemplate = after.preferTemplate
            EventLog.log(
                "Autós indítás: " +
                    if (after.preferTemplate) {
                        "sablonos (gyári AA sáv); CarActivity kikapcsolva"
                    } else {
                        "activity fallback (egyszerűsített sáv); telepítő=${after.installer ?: "?"} indító=${after.initiating ?: "?"}"
                    },
            )
        }
        return after
    }

    @Volatile
    private var lastLoggedPreferTemplate: Boolean? = null

    fun phoneSummary(status: Status): String = when {
        status.preferTemplate ->
            "✅ Gyári Android Auto sáv (sablonos indítás) — menet közben is az indítóban"
        status.installer == PLAY_STORE && status.initiating !in PACKAGE_INSTALLERS ->
            "⚠️ Telepítés hiányos (indító: ${status.initiating ?: "?"}). " +
                "Az Android Auto elutasítja a sablonos utat (Package DENIED) → " +
                "menet közben eltűnhet az app listából. " +
                "Telepítsd újra KingInstallerrel (Installed by: Play Store)."
        else ->
            "⚠️ Egyszerűsített alsó sáv (parked) — menet közben az AA elrejtheti. " +
                "Gyári sáv + állandó lista: KingInstaller."
    }
}
