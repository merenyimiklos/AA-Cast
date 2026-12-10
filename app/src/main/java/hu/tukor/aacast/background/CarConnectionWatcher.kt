package hu.tukor.aacast.background

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.car.app.connection.CarConnection
import hu.tukor.aacast.EventLog
import hu.tukor.aacast.KeepAliveService
import hu.tukor.aacast.Prefs
import hu.tukor.aacast.connection.ShellGate

object CarConnectionWatcher {

    private const val SERVER_CHECK_DELAY_MS = 20_000L
    private const val DIAGNOSTICS_DELAY_MS = 20_000L
    private const val OPEN_DELAY_MS = 2_000L
    private const val OPEN_RETRY_MS = 5_000L

    private lateinit var appContext: Context
    private lateinit var thermal: ThermalGuard
    private val handler = Handler(Looper.getMainLooper())
    private var connected = false

    private val checkServer = Runnable { warnIfServerMissing() }
    private val captureDiagnostics = Runnable { AaDiagnostics.capture(appContext, "autó csatlakozás") }
    private val openOnCar = Runnable {
        if (!Prefs.autoOpenOnConnect(appContext)) return@Runnable
        EventLog.log("Autócsatlakozás: AA Cast előtérbe")
        CarForeground.open(appContext)
    }

    fun init(context: Context) {
        appContext = context.applicationContext
        thermal = ThermalGuard(appContext, onOverheat = ::stopForHeat)
        CarConnection(appContext).type.observeForever { type ->
            val nowConnected = type != CarConnection.CONNECTION_TYPE_NOT_CONNECTED
            if (nowConnected && !connected) onConnected()
            if (!nowConnected && connected) onDisconnected()
            connected = nowConnected
        }
    }

    private fun onConnected() {
        EventLog.log("Autó csatlakozott")
        KeepAliveService.start(appContext)
        thermal.start()
        PhoneScreenKeeper.start(appContext)
        ShellGate.setCarConnected(true)
        handler.postDelayed(checkServer, SERVER_CHECK_DELAY_MS)
        handler.postDelayed(captureDiagnostics, DIAGNOSTICS_DELAY_MS)
        handler.postDelayed(openOnCar, OPEN_DELAY_MS)
        handler.postDelayed(openOnCar, OPEN_RETRY_MS)
    }

    private fun onDisconnected() {
        EventLog.log("Autó lecsatlakozott: appok parkolása, második kijelző leáll")
        releaseDisplays()
        thermal.stop()
        PhoneScreenKeeper.stop()
        ShellGate.setCarConnected(false)
        handler.removeCallbacks(checkServer)
        handler.removeCallbacks(captureDiagnostics)
        handler.removeCallbacks(openOnCar)
        AaDiagnostics.capture(appContext, "lecsatlakozás")
        Notifications.cancel(appContext, Notifications.SERVER_PROBLEM_ID)
    }

    private fun stopForHeat() {
        EventLog.log("Túlmelegedés: a második kijelző leáll")
        releaseDisplays()
        CarEvents.overheated()
    }

    private fun warnIfServerMissing() {
        val state = ShellGate.state()
        if (state == ShellGate.State.READY || state == ShellGate.State.STARTING) return
        EventLog.log("Autó csatlakozott, de a szerver nem fut ($state)")
        val reason = if (state == ShellGate.State.NOT_PAIRED) {
            "Párosítsd egyszer az AA Cast appban."
        } else {
            "${ShellGate.lastError ?: "Ismeretlen hiba"}. Az autós Wi-Fi-re csatlakozva magától újrapróbálja."
        }
        Notifications.showServerProblem(appContext, reason)
    }

    private fun releaseDisplays() {
        runCatching { ShellGate.client?.release() }
            .onFailure { EventLog.log("Leállítás sikertelen: $it") }
    }
}
