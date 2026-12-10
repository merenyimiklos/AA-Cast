package hu.tukor.aacast.background

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import androidx.core.content.ContextCompat
import hu.tukor.aacast.EventLog

class ThermalGuard(private val context: Context, private val onOverheat: () -> Unit) {

    private enum class Level { OK, WARM, HOT }

    private var level = Level.OK
    private var batteryCelsius = 0f
    private var thermalStatus = PowerManager.THERMAL_STATUS_NONE
    private var stoppedForHeat = false
    private val powerManager = context.getSystemService(PowerManager::class.java)

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            batteryCelsius = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f
            evaluate()
        }
    }

    private val thermalListener = PowerManager.OnThermalStatusChangedListener { status ->
        thermalStatus = status
        evaluate()
    }

    fun start() {
        ContextCompat.registerReceiver(
            context, batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED,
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
        val next = nextLevel()
        if (next == level) return
        level = next
        val temperature = "%.0f °C".format(batteryCelsius)
        EventLog.log("Hőállapot: $next (akku $temperature, rendszer: $thermalStatus)")
        when (next) {
            Level.OK -> onCooledDown(temperature)
            Level.WARM -> {
                CarEvents.announce("A telefon melegszik ($temperature)")
                CarEvents.warming()
            }
            Level.HOT -> {
                stoppedForHeat = true
                CarEvents.announce("A telefon túlmelegedett ($temperature), a lejátszás leáll")
                onOverheat()
            }
        }
    }

    private fun nextLevel() = when {
        batteryCelsius >= HOT_CELSIUS || thermalStatus >= PowerManager.THERMAL_STATUS_CRITICAL -> Level.HOT
        batteryCelsius >= WARM_CELSIUS || thermalStatus >= PowerManager.THERMAL_STATUS_SEVERE -> Level.WARM
        batteryCelsius <= WARM_CELSIUS - COOL_DOWN_CELSIUS -> Level.OK
        else -> level
    }

    private fun onCooledDown(temperature: String) {
        CarEvents.announce("A telefon lehűlt ($temperature)")
        CarEvents.thermalOk()
        if (stoppedForHeat) {
            stoppedForHeat = false
            CarEvents.cooled()
        }
    }

    private companion object {
        const val WARM_CELSIUS = 42f
        const val HOT_CELSIUS = 47f
        const val COOL_DOWN_CELSIUS = 3f
    }
}
