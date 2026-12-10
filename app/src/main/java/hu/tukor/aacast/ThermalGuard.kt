package hu.tukor.aacast

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import androidx.core.content.ContextCompat

/**
 * Melegedésfigyelő, amíg az autó csatlakozik. Az akku hőmérséklete és a rendszer hőállapota alapján
 * először figyelmeztet (és a Térkép dual-pane kikapcsolható), túlmelegedésnél leállítja a második
 * kijelzőt, mielőtt a telefon magától lekapcsolna.
 */
class ThermalGuard(private val context: Context, private val onOverheat: () -> Unit) {

    private enum class Level { OK, WARM, HOT }

    private var level = Level.OK
    private var batteryTemp = 0f
    private var thermalStatus = PowerManager.THERMAL_STATUS_NONE
    /** Volt-e túlmelegedéses leállítás, amire a lehűlés után folytatni kell. */
    private var stoppedForHeat = false
    private val powerManager = context.getSystemService(PowerManager::class.java)

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // Tized Celsius-fokban érkezik.
            batteryTemp = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f
            evaluate()
        }
    }

    private val thermalListener = PowerManager.OnThermalStatusChangedListener { status ->
        thermalStatus = status
        evaluate()
    }

    fun start() {
        ContextCompat.registerReceiver(
            context, batteryReceiver,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        powerManager.addThermalStatusListener(context.mainExecutor, thermalListener)
    }

    fun stop() {
        context.unregisterReceiver(batteryReceiver)
        powerManager.removeThermalStatusListener(thermalListener)
        level = Level.OK
        stoppedForHeat = false
    }

    private fun evaluate() {
        val next = when {
            batteryTemp >= HOT_C || thermalStatus >= PowerManager.THERMAL_STATUS_CRITICAL -> Level.HOT
            batteryTemp >= WARM_C || thermalStatus >= PowerManager.THERMAL_STATUS_SEVERE -> Level.WARM
            // Hiszterézis: csak érezhető lehűlés után jelezzük, hogy rendben van.
            batteryTemp <= WARM_C - COOL_DOWN_C -> Level.OK
            else -> level
        }
        if (next == level) return
        level = next
        val temp = "%.0f °C".format(batteryTemp)
        EventLog.log("Hőállapot: $next (akku $temp, rendszer: $thermalStatus)")

        when (next) {
            Level.OK -> {
                CarEvents.announce("A telefon lehűlt ($temp)")
                CarEvents.thermalOk()
                if (stoppedForHeat) {
                    stoppedForHeat = false
                    CarEvents.cooled()
                }
            }
            Level.WARM -> {
                CarEvents.announce("A telefon melegszik ($temp)")
                CarEvents.warming()
            }
            Level.HOT -> {
                stoppedForHeat = true
                CarEvents.announce("A telefon túlmelegedett ($temp), a lejátszás leáll")
                onOverheat()
            }
        }
    }

    private companion object {
        const val WARM_C = 42f
        const val HOT_C = 47f
        const val COOL_DOWN_C = 3f
    }
}
