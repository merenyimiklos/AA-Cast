package hu.tukor.aacast.background

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.Display
import hu.tukor.aacast.EventLog
import hu.tukor.aacast.connection.ShellClient
import hu.tukor.aacast.connection.ShellGate

// Lezárt telefonnál a rendszer a második kijelzőket is elaltatná, ezért csak a telefon paneljét sötétítjük el.
object PhoneScreenKeeper {

    private const val PANEL_OFF_FAST_MS = 40L
    private const val PANEL_OFF_FAST_COUNT = 40
    private const val PANEL_OFF_SLOW_MS = 400L
    private const val PANEL_ON_RECHECK_MS = 500L
    private val USER_SLEEP_REASONS = listOf("power_button", "sleep_button")

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var appContext: Context
    private var active = false
    private var panelOff = false
    private var wakeLock: PowerManager.WakeLock? = null

    private var phoneOn = true
    private var lastState = -1
    private var panelOffTicks = 0
    private var sleepCheck = 0
    private var sleepCheckPending = false
    private var pendingOff = false

    private val keepPanelOff = object : Runnable {
        override fun run() {
            if (!panelOff) return
            shell { setPhonePanel(false) }
            val delay = if (++panelOffTicks < PANEL_OFF_FAST_COUNT) PANEL_OFF_FAST_MS else PANEL_OFF_SLOW_MS
            handler.postDelayed(this, delay)
        }
    }

    private val shellStateListener: () -> Unit = {
        if (active && pendingOff && ShellGate.client != null) {
            pendingOff = false
            onScreenOff()
        }
    }

    // A Samsung a SCREEN_OFF üzenetet késve vagy egyáltalán nem küldi, ezért a kijelző állapotát figyeljük.
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY) checkPhoneDisplay()
        }

        override fun onDisplayAdded(displayId: Int) = Unit

        override fun onDisplayRemoved(displayId: Int) = Unit
    }

    fun start(context: Context) {
        if (active) return
        appContext = context.applicationContext
        active = true
        displayManager().registerDisplayListener(displayListener, handler)
        ShellGate.onStateChanged.add(shellStateListener)
        EventLog.log("Telefon kijelzőfigyelés indul")
        phoneOn = true
        checkPhoneDisplay()
    }

    fun stop() {
        if (!active) return
        active = false
        displayManager().unregisterDisplayListener(displayListener)
        ShellGate.onStateChanged.remove(shellStateListener)
        pendingOff = false
        cancelSleepCheck()
        handler.removeCallbacksAndMessages(null)
        if (panelOff) {
            panelOff = false
            shell { setPhonePanel(true) }
        }
        releaseWakeLock()
    }

    private fun checkPhoneDisplay() {
        val state = displayManager().getDisplay(Display.DEFAULT_DISPLAY)?.state ?: Display.STATE_UNKNOWN
        if (state != lastState) {
            lastState = state
            EventLog.log("Telefon kijelző állapota: $state, sötét panel: $panelOff")
        }
        val on = state == Display.STATE_ON
        when {
            phoneOn && !on -> onScreenOff()
            !phoneOn && on && panelOff && sleepCheckPending -> exitDark("felébresztették, mielőtt kiderült az elalvás oka")
            !phoneOn && on && panelOff -> darken()
        }
        phoneOn = on
    }

    private fun onScreenOff() {
        if (ShellGate.client == null) {
            EventLog.log("Telefon kikapcsolt, a szerverre várok")
            pendingOff = true
            return
        }
        handler.removeCallbacksAndMessages(null)
        if (panelOff) checkWhySlept() else goDark()
    }

    private fun checkWhySlept() {
        val check = ++sleepCheck
        sleepCheckPending = true
        Thread {
            val reason = runCatching { ShellGate.client?.sleepReason() }.getOrNull().orEmpty()
            handler.post {
                if (check != sleepCheck) return@post
                sleepCheckPending = false
                if (active && panelOff) onSleptWhileDark(reason)
            }
        }.start()
    }

    private fun onSleptWhileDark(reason: String) {
        val byUser = reason.isEmpty() || USER_SLEEP_REASONS.any { reason.contains(it, ignoreCase = true) }
        if (byUser) {
            exitDark("elalvás oka: ${reason.ifEmpty { "ismeretlen" }}")
        } else {
            EventLog.log("A rendszer elaludt ($reason), a panel sötét marad")
            goDark()
        }
    }

    private fun exitDark(why: String) {
        EventLog.log("Telefon kijelzője: be (lezárási képernyő), $why")
        cancelSleepCheck()
        panelOff = false
        handler.removeCallbacks(keepPanelOff)
        releaseWakeLock()
        shell { wake() }
        shell { setPhonePanel(true) }
        handler.postDelayed({ if (active && !panelOff) shell { setPhonePanel(true) } }, PANEL_ON_RECHECK_MS)
    }

    private fun goDark() {
        EventLog.log("Telefon kijelzője: sötét, a rendszer ébren marad")
        CarEvents.phoneLocked()
        panelOff = true
        acquireWakeLock()
        shell { setPhonePanel(false) }
        shell { wake() }
        darken()
    }

    private fun darken() {
        handler.removeCallbacks(keepPanelOff)
        shell { setPhonePanel(false) }
        panelOffTicks = 0
        handler.postDelayed(keepPanelOff, PANEL_OFF_FAST_MS)
    }

    private fun cancelSleepCheck() {
        sleepCheck++
        sleepCheckPending = false
    }

    @Suppress("DEPRECATION")
    private fun acquireWakeLock() {
        if (wakeLock != null) return
        wakeLock = appContext.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK, "AACast:panel")
            .apply { acquire() }
    }

    private fun releaseWakeLock() {
        wakeLock?.release()
        wakeLock = null
    }

    private fun displayManager() = appContext.getSystemService(DisplayManager::class.java)

    private fun shell(block: ShellClient.() -> Unit) {
        runCatching { ShellGate.client?.block() }
            .onFailure { EventLog.log("Telefon kijelző vezérlése sikertelen: $it") }
    }
}
