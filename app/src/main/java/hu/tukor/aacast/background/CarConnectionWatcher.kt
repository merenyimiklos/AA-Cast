package hu.tukor.aacast.background

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.car.app.connection.CarConnection
import hu.tukor.aacast.EventLog
import hu.tukor.aacast.KeepAliveService
import hu.tukor.aacast.Prefs
import hu.tukor.aacast.R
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
    private val captureDiagnostics = Runnable { AaDiagnostics.capture(appContext, "car connected") }
    private val openOnCar = Runnable {
        if (!Prefs.autoOpenOnConnect(appContext)) return@Runnable
        EventLog.log("Car connected: bringing AA Cast to the front")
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
        EventLog.log("Car connected")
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
        EventLog.log("Car disconnected: parking apps, stopping the second display")
        releaseDisplays()
        thermal.stop()
        PhoneScreenKeeper.stop()
        ShellGate.setCarConnected(false)
        handler.removeCallbacks(checkServer)
        handler.removeCallbacks(captureDiagnostics)
        handler.removeCallbacks(openOnCar)
        AaDiagnostics.capture(appContext, "disconnected")
        Notifications.cancel(appContext, Notifications.SERVER_PROBLEM_ID)
    }

    private fun stopForHeat() {
        EventLog.log("Overheated: stopping the second display")
        releaseDisplays()
        CarEvents.overheated()
    }

    private fun warnIfServerMissing() {
        val state = ShellGate.state()
        if (state == ShellGate.State.READY || state == ShellGate.State.STARTING) return
        EventLog.log("Car connected, but the server is not running ($state)")
        val reason = if (state == ShellGate.State.NOT_PAIRED) {
            appContext.getString(R.string.server_problem_not_paired)
        } else {
            appContext.getString(R.string.server_problem_failed, ShellGate.lastError ?: appContext.getString(R.string.unknown_error))
        }
        Notifications.showServerProblem(appContext, reason)
    }

    private fun releaseDisplays() {
        runCatching { ShellGate.client?.release() }
            .onFailure { EventLog.log("Stopping failed: $it") }
    }
}
