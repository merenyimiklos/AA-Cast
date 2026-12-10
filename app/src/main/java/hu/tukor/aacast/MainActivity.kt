package hu.tukor.aacast

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import hu.tukor.aacast.background.AaDiagnostics
import hu.tukor.aacast.background.CarEntryMode
import hu.tukor.aacast.connection.ShellGate
import hu.tukor.aacast.connection.WifiNetworks

class MainActivity : ComponentActivity() {

    private inner class StatusRow(private val label: String, buttonText: String, onClick: () -> Unit) {
        val status = text("")
        val button = button(buttonText, onClick)

        fun update(ok: Boolean) {
            status.text = (if (ok) "✅ " else "❌ ") + label
            button.visibility = if (ok) View.GONE else View.VISIBLE
        }
    }

    private val padding by lazy { (20 * resources.displayMetrics.density).toInt() }
    private val permissionRequest =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }
    private val shellStateListener: () -> Unit = { refresh() }

    private lateinit var serverStatus: TextView
    private lateinit var entryStatus: TextView
    private lateinit var serverAction: Button
    private lateinit var autoOpenButton: Button
    private lateinit var videoRow: StatusRow
    private lateinit var notificationRow: StatusRow
    private lateinit var batteryRow: StatusRow
    private lateinit var locationRow: StatusRow
    private lateinit var wifiList: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        serverStatus = text("", 17f)
        entryStatus = text("", 15f)
        serverAction = Button(this)
        autoOpenButton = button("") {
            Prefs.setAutoOpenOnConnect(this, !Prefs.autoOpenOnConnect(this))
            refresh()
        }
        videoRow = StatusRow("Videók listázása (Samsung Videólejátszóhoz)", "Videók elérésének engedélyezése") {
            permissionRequest.launch(Manifest.permission.READ_MEDIA_VIDEO)
        }
        notificationRow = StatusRow(
            "Értesítések (párosítás, és ha az AA Cast nem tud elindulni)", "Értesítések engedélyezése",
        ) { permissionRequest.launch(Manifest.permission.POST_NOTIFICATIONS) }
        batteryRow = StatusRow(
            "Akkukímélő kivétel (kell a háttérbeli auto-starthoz)", "Akkukímélő kikapcsolása", ::requestBatteryExemption,
        )
        locationRow = StatusRow(
            "Helyengedély „mindig” (csak ezzel látszik a Wi-Fi neve; a szerver indításkor magától is megadja)",
            "Helyengedély (a Wi-Fi nevéhez)",
            ::requestLocation,
        )
        wifiList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        KeepAliveService.start(this)
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(content())
        })
    }

    override fun onStart() {
        super.onStart()
        ShellGate.onStateChanged.add(shellStateListener)
        refresh()
    }

    override fun onStop() {
        ShellGate.onStateChanged.remove(shellStateListener)
        super.onStop()
    }

    private fun content() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(padding, padding, padding, padding)
        addView(text("AA Cast", 28f))
        addView(text(INTRO))
        addView(serverStatus)
        addView(entryStatus)
        addButton(serverAction)
        addButton(autoOpenButton)
        addButton(button("Appok az autón") { startActivity(Intent(this@MainActivity, CarAppsActivity::class.java)) })
        addRow(videoRow)
        addRow(notificationRow)
        addRow(batteryRow)
        addView(text("Wi-Fi hálózatok", 20f))
        addView(text(WIFI_HELP))
        addRow(locationRow)
        addView(wifiList)
        addButton(button("Napló (hibakereséshez)") { startActivity(Intent(this@MainActivity, LogActivity::class.java)) })
        addButton(button("Párosítás újra") { PairingReceiver.start(this@MainActivity) })
        addButton(diagnosticsButton())
        addView(text(SETUP_HELP))
    }

    private fun refresh() {
        autoOpenButton.text = if (Prefs.autoOpenOnConnect(this)) "✅ Csatlakozáskor előtérbe (be)" else "Csatlakozáskor előtérbe (ki)"
        val notificationsAllowed = isGranted(Manifest.permission.POST_NOTIFICATIONS)
        videoRow.update(isGranted(Manifest.permission.READ_MEDIA_VIDEO))
        notificationRow.update(notificationsAllowed)
        batteryRow.update(getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName))
        locationRow.update(WifiNetworks.hasLocationPermission(this))
        refreshWifiList()
        entryStatus.text = CarEntryMode.phoneSummary(CarEntryMode.apply(this))
        refreshServer(notificationsAllowed)
    }

    private fun refreshServer(notificationsAllowed: Boolean) {
        val state = ShellGate.state()
        serverStatus.text = when (state) {
            ShellGate.State.NOT_PAIRED -> "❌ Még nincs párosítva"
            ShellGate.State.STARTING -> "⏳ Indítás…"
            ShellGate.State.FAILED -> ShellGate.lastError?.let { "❌ Nem fut: $it" } ?: "💤 Az autó csatlakozásakor indul"
            ShellGate.State.READY -> "✅ Szerver kész — indítsd az „AA Cast” ikont az autón"
        }
        when (state) {
            ShellGate.State.NOT_PAIRED -> setServerAction("Párosítás") {
                if (notificationsAllowed) {
                    PairingReceiver.start(this)
                } else {
                    permissionRequest.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            ShellGate.State.FAILED -> setServerAction("Indítás újra") { ShellGate.ensureRunning() }
            else -> serverAction.visibility = View.GONE
        }
    }

    private fun refreshWifiList() {
        wifiList.removeAllViews()
        val allowed = WifiNetworks.allowed(this).sorted()
        if (allowed.isEmpty()) wifiList.addView(TextView(this).apply { text = "Még nincs hálózat: bármelyik Wi-Fi-n indulhat." })
        allowed.forEach { ssid ->
            wifiList.addView(button("✕  $ssid") {
                WifiNetworks.remove(this, ssid)
                refreshWifiList()
            })
        }
        val current = WifiNetworks.currentSsid(this)
        if (current != null && current !in allowed) {
            wifiList.addView(button("+  Jelenlegi Wi-Fi hozzáadása: $current") {
                WifiNetworks.add(this, current)
                refreshWifiList()
            })
        }
    }

    private fun diagnosticsButton(): Button {
        val button = Button(this).apply { text = DIAGNOSTICS_TITLE }
        button.setOnClickListener {
            button.text = "Diagnosztika fut…"
            AaDiagnostics.capture(this, "kézi") {
                button.text = DIAGNOSTICS_TITLE
                startActivity(Intent(this, LogActivity::class.java).putExtra(LogActivity.EXTRA_DIAGNOSTICS, true))
            }
        }
        return button
    }

    private fun requestLocation() {
        val hasFine = isGranted(Manifest.permission.ACCESS_FINE_LOCATION)
        permissionRequest.launch(
            if (hasFine) Manifest.permission.ACCESS_BACKGROUND_LOCATION else Manifest.permission.ACCESS_FINE_LOCATION,
        )
    }

    @SuppressLint("BatteryLife")
    private fun requestBatteryExemption() {
        startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).setData(Uri.parse("package:$packageName")))
    }

    private fun setServerAction(label: String, onClick: () -> Unit) {
        serverAction.visibility = View.VISIBLE
        serverAction.text = label
        serverAction.setOnClickListener { onClick() }
    }

    private fun isGranted(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun text(value: String, size: Float = 15f) = TextView(this).apply {
        text = value
        textSize = size
        setPadding(0, padding / 2, 0, padding / 2)
    }

    private fun button(title: String, onClick: () -> Unit) = Button(this).apply {
        text = title
        setOnClickListener { onClick() }
    }

    private fun LinearLayout.addButton(button: Button) = addView(button, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
        topMargin = padding / 3
        bottomMargin = padding / 3
    })

    private fun LinearLayout.addRow(row: StatusRow) {
        addView(row.status)
        addButton(row.button)
    }

    private companion object {
        const val DIAGNOSTICS_TITLE = "Android Auto diagnosztika"
        const val INTRO = "Az autó kijelzőjén a választott app (pl. YouTube, Samsung Videólejátszó) egy második, " +
            "láthatatlan képernyőn fut, így a telefon közben szabadon használható."
        const val WIFI_HELP = "Az AA Cast csak ezeken a Wi-Fi-ken kapcsolja be magától a vezeték nélküli hibakeresést, " +
            "így máshol nem ugrik fel az engedélykérés. Az első autós indítás hálózata magától felkerül; " +
            "üres listánál bármelyiken indulhat. Ha az autó egy új Wi-Fi-n van, az autón az " +
            "Újrapróbálás felveszi."
        const val SETUP_HELP = "Beállítás (egyszer):\n" +
            "1. Engedélyezd fent az értesítéseket és az akkukímélő kivételt.\n" +
            "2. Wi-Fi-hálózaton nyomd meg a Párosítás gombot. Megnyílnak a Fejlesztői beállítások: " +
            "Vezeték nélküli hibakeresés → bekapcsolás → Párosítás kóddal. A kódot az értesítésbe írd be.\n" +
            "3. Állandó app lista + gyári AA sáv: telepítsd KingInstallerrel (Installed by: Play Store). " +
            "A sima adb telepítésnél az AA „Package DENIED”-et ad, és menet közben eltűnhet az ikon.\n" +
            "4. Android Autóban: Fejlesztői beállítások → Ismeretlen források.\n\n" +
            "Utána a szerver magától indul (autó / Wi-Fi / telefon boot). Az első alkalommal az autóban " +
            "a telefon megkérdezheti a hibakeresést a hálózaton: válaszd a „Mindig” lehetőséget."
    }
}
