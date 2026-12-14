package hu.tukor.aacast.background

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.view.Display
import androidx.car.app.notification.CarPendingIntent
import hu.tukor.aacast.EventLog
import hu.tukor.aacast.car.CarActivity
import hu.tukor.aacast.car.SecondScreenCarAppService

object CarForeground {

    private const val REQUEST_CAR_APP = 40
    private val CAR_DISPLAY_NAMES = listOf("Car", "Auto", "Projection")

    fun open(context: Context) {
        val app = context.applicationContext
        openTemplate(app)
        if (CarEntryMode.status(app).carActivityEnabled) openActivity(app)
    }

    private fun openTemplate(context: Context) {
        val intent = Intent(Intent.ACTION_VIEW).setComponent(ComponentName(context, SecondScreenCarAppService::class.java))
        runCatching {
            CarPendingIntent.getCarApp(context, REQUEST_CAR_APP, intent, PendingIntent.FLAG_UPDATE_CURRENT).send()
            EventLog.log("Car foreground: template launch sent")
        }.onFailure { EventLog.log("Car foreground (template) failed: $it") }
    }

    private fun openActivity(context: Context) {
        val intent = Intent(context, CarActivity::class.java).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP,
        )
        val displayId = carDisplayId(context)
        runCatching {
            if (displayId != null) {
                context.startActivity(intent, ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle())
                EventLog.log("Car foreground: CarActivity on display #$displayId")
            } else {
                context.startActivity(intent)
                EventLog.log("Car foreground: CarActivity (no separate car display)")
            }
        }.onFailure { EventLog.log("Car foreground (activity) failed: $it") }
    }

    private fun carDisplayId(context: Context): Int? {
        val displays = context.getSystemService(DisplayManager::class.java)?.displays ?: return null
        val external = displays.filter { it.displayId != Display.DEFAULT_DISPLAY }
        val named = external
            .filter { it.state == Display.STATE_ON || it.state == Display.STATE_UNKNOWN }
            .firstOrNull { it.looksLikeCarDisplay() }
        return (named ?: external.firstOrNull { it.state == Display.STATE_ON })?.displayId
    }

    private fun Display.looksLikeCarDisplay(): Boolean {
        val displayName = name.orEmpty()
        return CAR_DISPLAY_NAMES.any { displayName.contains(it, ignoreCase = true) } ||
            (flags and Display.FLAG_PRESENTATION) != 0
    }
}
