package hu.tukor.aacast

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.view.Display
import androidx.car.app.notification.CarPendingIntent
import hu.tukor.aacast.car.CarActivity
import hu.tukor.aacast.car.SecondScreenCarAppService

/**
 * Az AA Cast előtérbe hozása az autó kijelzőjén. Csatlakozáskor hívjuk: a sablonos út
 * [CarPendingIntent]-tel indul, a fallback [CarActivity] az autós (projekciós) kijelzőn.
 */
object CarForeground {

    private const val REQUEST_CAR_APP = 40

    fun open(context: Context) {
        val app = context.applicationContext
        val status = CarEntryMode.status(app)
        // Sablonos / gyári sáv: a hoston keresztül nyitjuk (értesítés-PendingIntent, de programozottan).
        openTemplate(app)
        // Fallback: ha a CarActivity be van kapcsolva, közvetlenül az autós kijelzőre.
        if (status.carActivityEnabled) openActivity(app)
    }

    private fun openTemplate(context: Context) {
        val intent = Intent(Intent.ACTION_VIEW)
            .setComponent(ComponentName(context, SecondScreenCarAppService::class.java))
        runCatching {
            val pending = CarPendingIntent.getCarApp(
                context,
                REQUEST_CAR_APP,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT,
            )
            pending.send()
            EventLog.log("Autós előtér: sablonos indítás elküldve")
        }.onFailure { EventLog.log("Autós előtér (sablon) sikertelen: $it") }
    }

    private fun openActivity(context: Context) {
        val intent = Intent(context, CarActivity::class.java)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP,
            )
        val displayId = carDisplayId(context)
        runCatching {
            if (displayId != null) {
                val options = ActivityOptions.makeBasic().setLaunchDisplayId(displayId)
                context.startActivity(intent, options.toBundle())
                EventLog.log("Autós előtér: CarActivity kijelző #$displayId")
            } else {
                context.startActivity(intent)
                EventLog.log("Autós előtér: CarActivity (nincs külön autós kijelző)")
            }
        }.onFailure { EventLog.log("Autós előtér (activity) sikertelen: $it") }
    }

    /** Az Android Auto projekciós kijelzője, ha van. */
    private fun carDisplayId(context: Context): Int? {
        val dm = context.getSystemService(DisplayManager::class.java) ?: return null
        return dm.displays
            .asSequence()
            .filter { it.displayId != Display.DEFAULT_DISPLAY }
            .filter { it.state == Display.STATE_ON || it.state == Display.STATE_UNKNOWN }
            .firstOrNull { display ->
                val name = display.name.orEmpty()
                name.contains("Car", ignoreCase = true) ||
                    name.contains("Auto", ignoreCase = true) ||
                    name.contains("Projection", ignoreCase = true) ||
                    (display.flags and Display.FLAG_PRESENTATION) != 0
            }?.displayId
            // Ha a név nem árulkodik: az első nem-alap, bekapcsolt kijelző (gyakran az AA).
            ?: dm.displays.firstOrNull { it.displayId != Display.DEFAULT_DISPLAY && it.state == Display.STATE_ON }
                ?.displayId
    }
}
