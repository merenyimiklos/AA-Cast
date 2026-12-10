package hu.tukor.aacast.background

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import hu.tukor.aacast.EventLog
import hu.tukor.aacast.R
import hu.tukor.aacast.car.CarActivity

// Android Auto allows the template mode only for apps installed "from the Play Store" (e.g. with KingInstaller).
object CarEntryMode {

    private const val PLAY_STORE = "com.android.vending"
    private val PACKAGE_INSTALLERS = setOf("com.google.android.packageinstaller", "com.android.packageinstaller")

    data class Status(
        val preferTemplate: Boolean,
        val installer: String?,
        val initiatingInstaller: String?,
        val carActivityEnabled: Boolean,
    )

    @Volatile
    private var lastLoggedPreferTemplate: Boolean? = null

    fun status(context: Context): Status {
        val pm = context.packageManager
        val source = runCatching { pm.getInstallSourceInfo(context.packageName) }.getOrNull()
        val installer = source?.installingPackageName
        val initiating = source?.initiatingPackageName
        val preferTemplate = installer == PLAY_STORE && initiating in PACKAGE_INSTALLERS
        val carActivityEnabled = pm.getComponentEnabledSetting(carActivity(context)) !=
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        return Status(preferTemplate, installer, initiating, carActivityEnabled)
    }

    fun apply(context: Context): Status {
        val appContext = context.applicationContext
        val pm = appContext.packageManager
        val target = if (status(appContext).preferTemplate) {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        }
        val component = carActivity(appContext)
        val changed = pm.getComponentEnabledSetting(component) != target
        if (changed) pm.setComponentEnabledSetting(component, target, PackageManager.DONT_KILL_APP)
        val after = status(appContext)
        if (changed || lastLoggedPreferTemplate != after.preferTemplate) {
            lastLoggedPreferTemplate = after.preferTemplate
            EventLog.log("Car entry: " + describe(after))
        }
        return after
    }

    fun phoneSummary(context: Context, status: Status): String = when {
        status.preferTemplate -> context.getString(R.string.entry_template)
        status.installer == PLAY_STORE && status.initiatingInstaller !in PACKAGE_INSTALLERS ->
            context.getString(R.string.entry_incomplete_install, status.initiatingInstaller ?: "?")
        else -> context.getString(R.string.entry_simplified)
    }

    private fun describe(status: Status) = if (status.preferTemplate) {
        "template (stock AA bar); CarActivity disabled"
    } else {
        "activity fallback (simplified bar); installer=${status.installer ?: "?"} initiated by=${status.initiatingInstaller ?: "?"}"
    }

    private fun carActivity(context: Context) = ComponentName(context, CarActivity::class.java)
}
