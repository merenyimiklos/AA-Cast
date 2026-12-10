package hu.tukor.aacast

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.Display

/**
 * Lezárt telefonnál a rendszer a második kijelzőt is elaltatná, és az autón fekete lenne a kép.
 * Ezért amíg az autó csatlakozik, a telefon kikapcsolásakor a rendszert ébren tartjuk, és csak
 * a telefon kijelzőjének paneljét sötétítjük el. A telefon közben le van zárva.
 *
 * Ha a sötét telefonon megnyomják a bekapcsológombot, a panel rendesen bekapcsol (a lezárási
 * képernyővel), a következő kikapcsoláskor pedig újra elsötétül. Ha a rendszer más okból alszik el
 * (pl. időtúllépés), a panel sötét marad: különben a lezárási képernyő újra és újra felvillanna.
 */
object PhoneScreenKeeper {

    // Felébredés után a rendszer maga kapcsolja be a panelt, de nem tudjuk pontosan, mikor. Eleinte
    // sűrűn sötétítünk, hogy minél rövidebb legyen a felvillanás, utána ritkábban, ha a rendszer
    // közben visszakapcsolná. A hívás olcsó: ha a panel már sötét, a rendszer nem csinál semmit.
    private const val PANEL_OFF_FAST_MS = 40L
    private const val PANEL_OFF_FAST_COUNT = 40
    private const val PANEL_OFF_SLOW_MS = 400L
    private const val PANEL_ON_RECHECK_MS = 500L

    // Az elalvás okai, amelyeknél a felhasználó maga kapcsolta ki a telefont.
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

    // Fut a „miért aludt el” lekérdezés. Ha közben a rendszer felébred, azt nem mi kértük, hanem a
    // felhasználó (bekapcsológomb, dupla koppintás): a telefont akarja látni.
    private var sleepCheckPending = false
    private val keepPanelOff = object : Runnable {
        override fun run() {
            if (!panelOff) return
            shell { setPhonePanel(false) }
            val delay = if (++panelOffTicks < PANEL_OFF_FAST_COUNT) PANEL_OFF_FAST_MS else PANEL_OFF_SLOW_MS
            handler.postDelayed(this, delay)
        }
    }

    // Ha a telefon akkor kapcsolt ki, amikor a szerver még nem volt kész, a kapcsolódáskor pótoljuk.
    private var pendingOff = false
    private val gateListener: () -> Unit = {
        if (active && pendingOff && ShellGate.client != null) {
            pendingOff = false
            onScreenOff()
        }
    }

    // A telefon kijelzőjének állapotát közvetlenül figyeljük: a SCREEN_OFF rendszerüzenetet a Samsung
    // késve vagy egyáltalán nem kézbesíti. A panel saját elsötétítése nem változtat ezen az állapoton.
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY) checkPhoneDisplay()
        }

        override fun onDisplayAdded(displayId: Int) = Unit

        override fun onDisplayRemoved(displayId: Int) = Unit
    }

    private fun displayManager() = appContext.getSystemService(DisplayManager::class.java)

    private fun checkPhoneDisplay() {
        val state = displayManager().getDisplay(Display.DEFAULT_DISPLAY)?.state ?: Display.STATE_UNKNOWN
        if (state != lastState) {
            lastState = state
            EventLog.log("Telefon kijelző állapota: $state, sötét panel: $panelOff")
        }
        val on = state == Display.STATE_ON
        if (phoneOn && !on) {
            onScreenOff()
        } else if (!phoneOn && on && panelOff) {
            if (sleepCheckPending) {
                // A sötét panel mellett elaludt a rendszer, és még a lekérdezés előtt újra felébresztették
                // (pl. a semmit nem mutató első gombnyomás után még egyszer megnyomták): a felhasználó volt.
                exitDark("felébresztették, mielőtt kiderült az elalvás oka")
            } else {
                // A saját ébresztésünk után a rendszer épp most kapcsolta be a panelt: azonnal sötétítünk,
                // és sűrűn ismételjük.
                darken()
            }
        }
        phoneOn = on
    }

    fun start(context: Context) {
        if (active) return
        appContext = context.applicationContext
        active = true
        displayManager().registerDisplayListener(displayListener, handler)
        ShellGate.addListener(gateListener)
        EventLog.log("Telefon kijelzőfigyelés indul")
        phoneOn = true
        checkPhoneDisplay()
    }

    fun stop() {
        if (!active) return
        active = false
        displayManager().unregisterDisplayListener(displayListener)
        ShellGate.removeListener(gateListener)
        pendingOff = false
        sleepCheck++
        sleepCheckPending = false
        handler.removeCallbacksAndMessages(null)
        if (panelOff) {
            panelOff = false
            shell { setPhonePanel(true) }
        }
        releaseWakeLock()
    }

    private fun onScreenOff() {
        if (ShellGate.client == null) {
            EventLog.log("Telefon kikapcsolt, a szerverre várok")
            pendingOff = true
            return
        }
        handler.removeCallbacksAndMessages(null)
        if (!panelOff) {
            goDark()
            return
        }
        // A sötét panel mellett elaludt a rendszer. Bekapcsológomb volt, vagy más (pl. időtúllépés)?
        // A `dumpsys power` lassú, ezért külön szálon kérdezzük meg.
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
            // Megnyomták a bekapcsológombot: a felhasználó a telefont akarja látni. (Ha az ok nem
            // derül ki, ezt feltételezzük, hogy a telefon mindig elérhető maradjon.)
            exitDark("elalvás oka: ${reason.ifEmpty { "ismeretlen" }}")
        } else {
            EventLog.log("A rendszer elaludt ($reason), a panel sötét marad")
            goDark()
        }
    }

    /**
     * Vissza a normál telefonhoz (lezárási képernyő). A panelt kifejezetten visszakapcsoljuk: ha a
     * rendszer közben már ébren van, magától nem tenné meg, és a kijelző fekete maradna.
     */
    private fun exitDark(why: String) {
        EventLog.log("Telefon kijelzője: be (lezárási képernyő), $why")
        sleepCheck++
        sleepCheckPending = false
        panelOff = false
        handler.removeCallbacks(keepPanelOff)
        releaseWakeLock()
        shell { wake() }
        shell { setPhonePanel(true) }
        // Ha az ébredés még folyamatban volt, a rendszer a panelt utána is átállíthatja; ismételjük.
        handler.postDelayed({ if (active && !panelOff) shell { setPhonePanel(true) } }, PANEL_ON_RECHECK_MS)
    }

    private fun goDark() {
        EventLog.log("Telefon kijelzője: sötét, a rendszer ébren marad")
        // A telefonra átkerült app (pl. YouTube) ilyenkor visszamehet az autóra.
        CarEvents.phoneLocked()
        panelOff = true
        acquireWakeLock()
        // Már a felébresztés előtt sötétre állítjuk, hogy a lehető legkevesebb fény jusson ki.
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

    /** Megakadályozza, hogy az időtúllépés újra elaltassa a rendszert, amíg a panel sötét. */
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

    private fun shell(block: ShellClient.() -> Unit) {
        runCatching { ShellGate.client?.block() }
            .onFailure { EventLog.log("Telefon kijelző vezérlése sikertelen: $it") }
    }
}
