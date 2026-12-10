package hu.tukor.aacast

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.concurrent.thread

/**
 * A jogosult szerver ([ShellServer]) állapota és kapcsolata. A szerver adja meg root
 * nélkül azt a fejlesztői jogot, amivel más appok a második kijelzőn indíthatók.
 *
 * Magától csak akkor indítjuk, amíg az autó csatlakozik ([autoStart]), és csak engedélyezett Wi-Fi-n
 * ([WifiNetworks]): az indítás bekapcsolja a vezeték nélküli hibakeresést, ami ismeretlen hálózaton
 * engedélykérést dob fel a telefonon, és felülírná a felhasználó kikapcsolását. Autó nélkül csak
 * kézi kérésre indul ([ensureRunning]). A bekapcsolt hibakeresést az autó lecsatlakozásakor és a
 * Wi-Fi elvesztésekor kikapcsoljuk, hogy a következő hálózaton ne kérdezzen rá a rendszer.
 */
object ShellGate {

    enum class State { NOT_PAIRED, STARTING, FAILED, READY }

    // A már futó szerver ennyi időn belül jelentkezik az induló appnál; csak utána indítunk újat.
    private const val EXISTING_SERVER_WAIT_MS = 4000L
    private const val START_TIMEOUT_MS = 10_000L
    private val RETRY_DELAYS_MS = longArrayOf(5_000L, 15_000L, 30_000L, 60_000L, 120_000L)

    private lateinit var appContext: Context
    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    var client: ShellClient? = null
        private set

    /** Az utolsó sikertelen indítás oka. */
    var lastError: String? = null
        private set

    private var starting = false
    private var retryIndex = 0
    private var carConnected = false

    // Kézi indítás (Újrapróbálás gomb, párosítás): az engedélyezett hálózatok listája nem számít.
    private var manualStart = false

    // A Wi-Fi, amelyen a hibakeresést bekapcsoltuk; sikeres autós indításnál felkerül a listára.
    private var startSsid: String? = null

    /** Az automatikus indítást ezen a Wi-Fi-n a lista nem engedte. */
    var blockedSsid: String? = null
        private set
    private val retryRunnable = Runnable { start() }
    private val startTimeout = Runnable {
        if (client == null) {
            starting = false
            lastError = "A szerver nem jelentkezett"
            EventLog.log("Szerver indítása sikertelen: $lastError")
            notifyListeners()
            scheduleRetry()
        }
    }

    fun init(context: Context) {
        appContext = context.applicationContext
        mainHandler.postDelayed(::autoStart, EXISTING_SERVER_WAIT_MS)
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        appContext.getSystemService(ConnectivityManager::class.java).registerNetworkCallback(
            request,
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    mainHandler.postDelayed(::autoStart, EXISTING_SERVER_WAIT_MS)
                }

                override fun onLost(network: Network) {
                    mainHandler.post { releaseAdbWifi("a Wi-Fi megszűnt") }
                }
            },
        )
        // Ha korábban bekapcsolva maradt (pl. az app vagy a telefon újraindult), és nincs autó, kikapcsoljuk.
        mainHandler.postDelayed({ if (!carConnected) releaseAdbWifi("nincs autó") }, EXISTING_SERVER_WAIT_MS)
    }

    private fun releaseAdbWifi(reason: String) {
        if (starting) return
        if (AdbStarter.releaseAdbWifi(appContext)) {
            EventLog.log("Vezeték nélküli hibakeresés kikapcsolva ($reason), hogy más Wi-Fi-n ne kérdezzen rá")
        }
    }

    fun state(): State = when {
        client != null -> State.READY
        !AdbStarter.isPaired(appContext) -> State.NOT_PAIRED
        starting -> State.STARTING
        else -> State.FAILED
    }

    /** Üzenet az autós képernyőre, amíg a szerver nem áll készen. */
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

    /** Az autó kapcsolata. Csatlakozáskor indítjuk a szervert, lecsatlakozáskor nem próbálkozunk tovább. */
    fun setCarConnected(connected: Boolean) {
        carConnected = connected
        if (connected) {
            ensureRunning(manual = false)
        } else {
            mainHandler.removeCallbacks(retryRunnable)
            releaseAdbWifi("az autó lecsatlakozott")
        }
    }

    /** Automatikus indítás: csak akkor, ha az autó csatlakozik. */
    fun autoStart() {
        if (carConnected) ensureRunning(manual = false)
    }

    /**
     * Ha a szerver nem fut, elindítja (háttérszálon), és az újrapróbálások elölről kezdődnek.
     * [manual]: a felhasználó kérte, ezért nem engedélyezett Wi-Fi-n is indul.
     */
    fun ensureRunning(manual: Boolean = true) {
        retryIndex = 0
        manualStart = manual
        start()
    }

    private fun start() {
        if (client != null || starting || !AdbStarter.isPaired(appContext)) return
        val ssid = WifiNetworks.currentSsid(appContext)
        if (!manualStart && WifiNetworks.isBlocked(appContext, ssid)) {
            if (blockedSsid != ssid) EventLog.log("Szerver: a(z) „$ssid” Wi-Fi nincs engedélyezve, nem indítom")
            blockedSsid = ssid
            lastError = "a(z) „$ssid” Wi-Fi nincs az engedélyezett hálózatok között"
            mainHandler.removeCallbacks(retryRunnable)
            notifyListeners()
            return
        }
        if (ssid == null) EventLog.log("Szerver: a Wi-Fi neve nem olvasható (helyengedély / helymeghatározás)")
        blockedSsid = null
        startSsid = ssid
        starting = true
        notifyListeners()
        EventLog.log("Szerver indítása…")
        thread(name = "AA Cast indítás") {
            val result = runCatching { AdbStarter.startServer(appContext) }
            mainHandler.post {
                result.onSuccess {
                    // A szerver pár másodpercen belül jelentkezik (onBinderReceived).
                    mainHandler.postDelayed(startTimeout, START_TIMEOUT_MS)
                }.onFailure {
                    starting = false
                    lastError = it.message ?: it.toString()
                    EventLog.log("Szerver indítása sikertelen: $lastError")
                    notifyListeners()
                    scheduleRetry()
                }
            }
        }
    }

    private fun scheduleRetry() {
        if (client != null || !AdbStarter.isPaired(appContext)) return
        // Minden próba újra feldobhatja az engedélykérést, ezért nem próbálkozunk a végtelenségig.
        // Új Wi-Fi, az autó újracsatlakozása vagy az Újrapróbálás gomb ismét elindítja.
        if (retryIndex > RETRY_DELAYS_MS.lastIndex) {
            EventLog.log("Szerver: nincs több újrapróbálás")
            return
        }
        val delay = RETRY_DELAYS_MS[retryIndex++]
        mainHandler.removeCallbacks(retryRunnable)
        EventLog.log("Szerver újrapróbálás ${delay / 1000} mp múlva…")
        mainHandler.postDelayed(retryRunnable, delay)
    }

    /** A szerver átadta a szolgáltatását ([ShellBinderProvider]). */
    fun onBinderReceived(binder: IBinder) = mainHandler.post {
        if (client?.binder === binder) return@post
        try {
            binder.linkToDeath({ mainHandler.post { onServerDied(binder) } }, 0)
        } catch (_: Exception) {
            return@post
        }
        client = ShellClient(binder)
        // Az autós hálózat, amelyen sikerült elindítani: a lista része lesz.
        val ssid = startSsid
        startSsid = null
        if (ssid != null && carConnected && WifiNetworks.add(appContext, ssid)) {
            EventLog.log("„$ssid” Wi-Fi felvéve az engedélyezett hálózatok közé")
        }
        blockedSsid = null
        starting = false
        lastError = null
        retryIndex = 0
        mainHandler.removeCallbacks(startTimeout)
        mainHandler.removeCallbacks(retryRunnable)
        EventLog.log("Szerver csatlakozott")
        notifyListeners()
    }

    private fun onServerDied(binder: IBinder) {
        if (client?.binder !== binder) return
        client = null
        EventLog.log("Szerver leállt")
        notifyListeners()
        autoStart()
    }

    fun addListener(listener: () -> Unit) = listeners.add(listener)

    fun removeListener(listener: () -> Unit) = listeners.remove(listener)

    private fun notifyListeners() = mainHandler.post { listeners.forEach { it() } }
}
