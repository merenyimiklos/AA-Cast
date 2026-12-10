package hu.tukor.aacast.connection

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import hu.tukor.aacast.EventLog
import hu.tukor.aacast.Listeners
import hu.tukor.aacast.notifyOnMain
import kotlin.concurrent.thread

object ShellGate {

    enum class State { NOT_PAIRED, STARTING, FAILED, READY }

    private const val EXISTING_SERVER_WAIT_MS = 4000L
    private const val START_TIMEOUT_MS = 10_000L
    private val RETRY_DELAYS_MS = longArrayOf(5_000L, 15_000L, 30_000L, 60_000L, 120_000L)

    val onStateChanged = Listeners<() -> Unit>()

    var client: ShellClient? = null
        private set

    var lastError: String? = null
        private set

    var blockedSsid: String? = null
        private set

    private lateinit var appContext: Context
    private val handler = Handler(Looper.getMainLooper())
    private var starting = false
    private var retryIndex = 0
    private var carConnected = false
    private var manualStart = false
    private var startSsid: String? = null

    private val retry = Runnable { start() }
    private val startTimeout = Runnable {
        if (client == null) fail("A szerver nem jelentkezett")
    }

    fun init(context: Context) {
        appContext = context.applicationContext
        handler.postDelayed(::autoStart, EXISTING_SERVER_WAIT_MS)
        watchWifi()
        handler.postDelayed({ if (!carConnected) releaseAdbWifi("nincs autó") }, EXISTING_SERVER_WAIT_MS)
    }

    fun state(): State = when {
        client != null -> State.READY
        !AdbStarter.isPaired(appContext) -> State.NOT_PAIRED
        starting -> State.STARTING
        else -> State.FAILED
    }

    fun carMessage(state: State): String = when (state) {
        State.NOT_PAIRED -> "Párosítsd egyszer az AA Castot a telefonon: AA Cast app → Párosítás."
        State.STARTING -> "Indítás…"
        State.FAILED -> blockedSsid?.let {
            "A(z) „$it” Wi-Fi nincs az AA Cast hálózatai között, ezért magától nem indult el. " +
                "Az Újrapróbálás elindítja, és felveszi ezt a hálózatot."
        } ?: ("Nem sikerült elindítani: ${lastError ?: "ismeretlen hiba"}. " +
            "A telefonnak Wi-Fi-re (pl. az autós adapterére) kell csatlakoznia.")
        State.READY -> ""
    }

    fun setCarConnected(connected: Boolean) {
        carConnected = connected
        if (connected) {
            ensureRunning(manual = false)
        } else {
            handler.removeCallbacks(retry)
            releaseAdbWifi("az autó lecsatlakozott")
        }
    }

    fun autoStart() {
        if (carConnected) ensureRunning(manual = false)
    }

    fun ensureRunning(manual: Boolean = true) {
        retryIndex = 0
        manualStart = manual
        start()
    }

    fun onBinderReceived(binder: IBinder) = handler.post {
        if (client?.binder === binder) return@post
        try {
            binder.linkToDeath({ handler.post { onServerDied(binder) } }, 0)
        } catch (_: Exception) {
            return@post
        }
        client = ShellClient(binder)
        rememberCarWifi()
        blockedSsid = null
        starting = false
        lastError = null
        retryIndex = 0
        handler.removeCallbacks(startTimeout)
        handler.removeCallbacks(retry)
        EventLog.log("Szerver csatlakozott")
        onStateChanged.notifyOnMain()
    }

    private fun start() {
        if (client != null || starting || !AdbStarter.isPaired(appContext)) return
        val ssid = WifiNetworks.currentSsid(appContext)
        if (!manualStart && WifiNetworks.isBlocked(appContext, ssid)) return block(ssid)
        if (ssid == null) EventLog.log("Szerver: a Wi-Fi neve nem olvasható (helyengedély / helymeghatározás)")
        blockedSsid = null
        startSsid = ssid
        starting = true
        onStateChanged.notifyOnMain()
        EventLog.log("Szerver indítása…")
        thread(name = "AA Cast indítás") {
            val result = runCatching { AdbStarter.startServer(appContext) }
            handler.post {
                result
                    .onSuccess { handler.postDelayed(startTimeout, START_TIMEOUT_MS) }
                    .onFailure { fail(it.message ?: it.toString()) }
            }
        }
    }

    private fun block(ssid: String?) {
        if (blockedSsid != ssid) EventLog.log("Szerver: a(z) „$ssid” Wi-Fi nincs engedélyezve, nem indítom")
        blockedSsid = ssid
        lastError = "a(z) „$ssid” Wi-Fi nincs az engedélyezett hálózatok között"
        handler.removeCallbacks(retry)
        onStateChanged.notifyOnMain()
    }

    private fun fail(error: String) {
        starting = false
        lastError = error
        EventLog.log("Szerver indítása sikertelen: $error")
        onStateChanged.notifyOnMain()
        scheduleRetry()
    }

    private fun scheduleRetry() {
        if (client != null || !AdbStarter.isPaired(appContext)) return
        if (retryIndex > RETRY_DELAYS_MS.lastIndex) {
            EventLog.log("Szerver: nincs több újrapróbálás")
            return
        }
        val delay = RETRY_DELAYS_MS[retryIndex++]
        handler.removeCallbacks(retry)
        EventLog.log("Szerver újrapróbálás ${delay / 1000} mp múlva…")
        handler.postDelayed(retry, delay)
    }

    private fun rememberCarWifi() {
        val ssid = startSsid
        startSsid = null
        if (ssid != null && carConnected && WifiNetworks.add(appContext, ssid)) {
            EventLog.log("„$ssid” Wi-Fi felvéve az engedélyezett hálózatok közé")
        }
    }

    private fun onServerDied(binder: IBinder) {
        if (client?.binder !== binder) return
        client = null
        EventLog.log("Szerver leállt")
        onStateChanged.notifyOnMain()
        autoStart()
    }

    private fun watchWifi() {
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        appContext.getSystemService(ConnectivityManager::class.java).registerNetworkCallback(
            request,
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    handler.postDelayed(::autoStart, EXISTING_SERVER_WAIT_MS)
                }

                override fun onLost(network: Network) {
                    handler.post { releaseAdbWifi("a Wi-Fi megszűnt") }
                }
            },
        )
    }

    private fun releaseAdbWifi(reason: String) {
        if (starting) return
        if (AdbStarter.releaseAdbWifi(appContext)) {
            EventLog.log("Vezeték nélküli hibakeresés kikapcsolva ($reason), hogy más Wi-Fi-n ne kérdezzen rá")
        }
    }
}
