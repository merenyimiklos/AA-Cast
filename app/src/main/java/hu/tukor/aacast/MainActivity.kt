package hu.tukor.aacast

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

/** Telefonos képernyő: a jogosult szerver állapota, az egyszeri párosítás és az engedélyek. */
class MainActivity : ComponentActivity() {

    private lateinit var status: TextView
    private lateinit var entryStatus: TextView
    private lateinit var action: Button
    private lateinit var videoStatus: TextView
    private lateinit var videoButton: Button
    private lateinit var notifStatus: TextView
    private lateinit var notifButton: Button
    private lateinit var batteryStatus: TextView
    private lateinit var batteryButton: Button
    private lateinit var locationStatus: TextView
    private lateinit var locationButton: Button
    private lateinit var wifiList: LinearLayout
    private lateinit var autoOpenButton: Button
    private val videoPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }
    private val gateListener: () -> Unit = { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (20 * resources.displayMetrics.density).toInt()

        // A gombok között egy kis hely felül és alul.
        fun buttonParams() = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            topMargin = pad / 3
            bottomMargin = pad / 3
        }

        fun text(value: String, size: Float = 15f) = TextView(this).apply {
            text = value
            textSize = size
            setPadding(0, pad / 2, 0, pad / 2)
        }

        status = text("", 17f)
        entryStatus = text("", 15f)
        action = Button(this)
        videoStatus = text("")
        videoButton = Button(this).apply {
            text = "Videók elérésének engedélyezése"
            setOnClickListener { videoPermission.launch(Manifest.permission.READ_MEDIA_VIDEO) }
        }
        notifStatus = text("")
        notifButton = Button(this).apply {
            text = "Értesítések engedélyezése"
            setOnClickListener { videoPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
        locationStatus = text("")
        locationButton = Button(this).apply {
            text = "Helyengedély (a Wi-Fi nevéhez)"
            setOnClickListener {
                val fine = ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.ACCESS_FINE_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED
                // Előbb a pontos hely, utána (a Beállításokban) a „Mindig engedélyezve”.
                videoPermission.launch(
                    if (fine) Manifest.permission.ACCESS_BACKGROUND_LOCATION else Manifest.permission.ACCESS_FINE_LOCATION,
                )
            }
        }
        wifiList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        batteryStatus = text("")
        batteryButton = Button(this).apply {
            text = "Akkukímélő kikapcsolása"
            setOnClickListener { requestBatteryExemption() }
        }
        val diag = Button(this).apply {
            text = "Android Auto diagnosztika"
            setOnClickListener {
                text = "Diagnosztika fut…"
                AaDiagnostics.capture(this@MainActivity, "kézi") {
                    text = "Android Auto diagnosztika"
                    startActivity(Intent(this@MainActivity, LogActivity::class.java).putExtra(LogActivity.EXTRA_DIAGNOSTICS, true))
                }
            }
        }
        val repair = Button(this).apply {
            text = "Párosítás újra"
            setOnClickListener { PairingReceiver.start(this@MainActivity) }
        }
        val carApps = Button(this).apply {
            text = "Appok az autón"
            setOnClickListener { startActivity(Intent(this@MainActivity, CarAppsActivity::class.java)) }
        }
        autoOpenButton = Button(this).apply {
            setOnClickListener {
                Prefs.setAutoOpenOnConnect(this@MainActivity, !Prefs.autoOpenOnConnect(this@MainActivity))
                refresh()
            }
        }
        val log = Button(this).apply {
            text = "Napló (hibakereséshez)"
            setOnClickListener { startActivity(Intent(this@MainActivity, LogActivity::class.java)) }
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            addView(text("AA Cast", 28f))
            addView(text("Az autó kijelzőjén a választott app (pl. YouTube, Samsung Videólejátszó) egy második, láthatatlan képernyőn fut, így a telefon közben szabadon használható."))
            addView(status)
            addView(entryStatus)
            addView(action, buttonParams())
            addView(autoOpenButton, buttonParams())
            addView(carApps, buttonParams())
            addView(videoStatus)
            addView(videoButton, buttonParams())
            addView(notifStatus)
            addView(notifButton, buttonParams())
            addView(batteryStatus)
            addView(batteryButton, buttonParams())
            addView(text("Wi-Fi hálózatok", 20f))
            addView(
                text(
                    "Az AA Cast csak ezeken a Wi-Fi-ken kapcsolja be magától a vezeték nélküli hibakeresést, " +
                        "így máshol nem ugrik fel az engedélykérés. Az első autós indítás hálózata magától felkerül; " +
                        "üres listánál bármelyiken indulhat. Ha az autó egy új Wi-Fi-n van, az autón az " +
                        "Újrapróbálás felveszi.",
                ),
            )
            addView(locationStatus)
            addView(locationButton, buttonParams())
            addView(wifiList)
            addView(log, buttonParams())
            addView(repair, buttonParams())
            addView(diag, buttonParams())
            addView(
                text(
                    "Beállítás (egyszer):\n" +
                        "1. Engedélyezd fent az értesítéseket és az akkukímélő kivételt.\n" +
                        "2. Wi-Fi-hálózaton nyomd meg a Párosítás gombot. Megnyílnak a Fejlesztői beállítások: " +
                        "Vezeték nélküli hibakeresés → bekapcsolás → Párosítás kóddal. A kódot az értesítésbe írd be.\n" +
                        "3. Állandó app lista + gyári AA sáv: telepítsd KingInstallerrel (Installed by: Play Store). " +
                        "A sima adb telepítésnél az AA „Package DENIED”-et ad, és menet közben eltűnhet az ikon.\n" +
                        "4. Android Autóban: Fejlesztői beállítások → Ismeretlen források.\n\n" +
                        "Utána a szerver magától indul (autó / Wi-Fi / telefon boot). Az első alkalommal az autóban " +
                        "a telefon megkérdezheti a hibakeresést a hálózaton: válaszd a „Mindig” lehetőséget.",
                ),
            )
        }
        KeepAliveService.start(this)
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(content)
        })
    }

    override fun onStart() {
        super.onStart()
        ShellGate.addListener(gateListener)
        refresh()
    }

    override fun onStop() {
        ShellGate.removeListener(gateListener)
        super.onStop()
    }

    private fun refresh() {
        val autoOpen = Prefs.autoOpenOnConnect(this)
        autoOpenButton.text = if (autoOpen) {
            "✅ Csatlakozáskor előtérbe (be)"
        } else {
            "Csatlakozáskor előtérbe (ki)"
        }
        val videos = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO) ==
            PackageManager.PERMISSION_GRANTED
        videoStatus.text = (if (videos) "✅ " else "❌ ") + "Videók listázása (Samsung Videólejátszóhoz)"
        videoButton.visibility = if (videos) Button.GONE else Button.VISIBLE
        val notifications = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        notifStatus.text = (if (notifications) "✅ " else "❌ ") + "Értesítések (párosítás, és ha az AA Cast nem tud elindulni)"
        notifButton.visibility = if (notifications) Button.GONE else Button.VISIBLE
        val batteryOk = isIgnoringBatteryOptimizations()
        batteryStatus.text = (if (batteryOk) "✅ " else "❌ ") + "Akkukímélő kivétel (kell a háttérbeli auto-starthoz)"
        batteryButton.visibility = if (batteryOk) Button.GONE else Button.VISIBLE
        val location = WifiNetworks.hasLocationPermission(this)
        locationStatus.text = (if (location) "✅ " else "❌ ") +
            "Helyengedély „mindig” (csak ezzel látszik a Wi-Fi neve; a szerver indításkor magától is megadja)"
        locationButton.visibility = if (location) Button.GONE else Button.VISIBLE
        refreshWifiList()
        entryStatus.text = CarEntryMode.phoneSummary(CarEntryMode.apply(this))

        val state = ShellGate.state()
        status.text = when (state) {
            ShellGate.State.NOT_PAIRED -> "❌ Még nincs párosítva"
            ShellGate.State.STARTING -> "⏳ Indítás…"
            ShellGate.State.FAILED -> ShellGate.lastError?.let { "❌ Nem fut: $it" } ?: "💤 Az autó csatlakozásakor indul"
            ShellGate.State.READY -> "✅ Szerver kész — indítsd az „AA Cast” ikont az autón"
        }
        when (state) {
            ShellGate.State.NOT_PAIRED -> setAction("Párosítás") {
                if (notifications) {
                    PairingReceiver.start(this)
                } else {
                    videoPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            ShellGate.State.FAILED -> setAction("Indítás újra") { ShellGate.ensureRunning() }
            else -> action.visibility = Button.GONE
        }
    }

    private fun refreshWifiList() {
        wifiList.removeAllViews()
        val allowed = WifiNetworks.allowed(this).sorted()
        if (allowed.isEmpty()) {
            wifiList.addView(TextView(this).apply { text = "Még nincs hálózat: bármelyik Wi-Fi-n indulhat." })
        }
        allowed.forEach { ssid ->
            wifiList.addView(
                Button(this).apply {
                    text = "✕  $ssid"
                    setOnClickListener {
                        WifiNetworks.remove(this@MainActivity, ssid)
                        refreshWifiList()
                    }
                },
            )
        }
        val current = WifiNetworks.currentSsid(this)
        if (current != null && current !in allowed) {
            wifiList.addView(
                Button(this).apply {
                    text = "+  Jelenlegi Wi-Fi hozzáadása: $current"
                    setOnClickListener {
                        WifiNetworks.add(this@MainActivity, current)
                        refreshWifiList()
                    }
                },
            )
        }
    }

    private fun isIgnoringBatteryOptimizations(): Boolean {
        val pm = getSystemService(PowerManager::class.java)
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    @SuppressLint("BatteryLife")
    private fun requestBatteryExemption() {
        startActivity(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).setData(Uri.parse("package:$packageName")),
        )
    }

    private fun setAction(label: String, onClick: () -> Unit) {
        action.visibility = Button.VISIBLE
        action.text = label
        action.setOnClickListener { onClick() }
    }
}
