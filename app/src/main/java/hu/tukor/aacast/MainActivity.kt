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

    private inner class StatusRow(private val label: Int, buttonText: Int, onClick: () -> Unit) {
        val status = views.text()
        val button = views.button(getString(buttonText), onClick)

        fun update(ok: Boolean) {
            status.text = (if (ok) "✅ " else "❌ ") + getString(label)
            button.visibility = if (ok) View.GONE else View.VISIBLE
        }
    }

    private val views by lazy { PhoneViews(this) }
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
        serverStatus = views.text(size = SERVER_STATUS_SP)
        entryStatus = views.text()
        serverAction = views.button()
        autoOpenButton = views.button {
            Prefs.setAutoOpenOnConnect(this, !Prefs.autoOpenOnConnect(this))
            refresh()
        }
        videoRow = StatusRow(R.string.main_video_access, R.string.main_video_access_button) {
            permissionRequest.launch(Manifest.permission.READ_MEDIA_VIDEO)
        }
        notificationRow = StatusRow(R.string.main_notifications, R.string.main_notifications_button) {
            permissionRequest.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        batteryRow = StatusRow(R.string.main_battery, R.string.main_battery_button, ::requestBatteryExemption)
        locationRow = StatusRow(R.string.main_location, R.string.main_location_button, ::requestLocation)
        wifiList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        KeepAliveService.start(this)
        setContentView(views.page(ScrollView(this).apply { addView(content()) }))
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

    private fun content() = views.column {
        addView(views.title("AA Cast"))
        addView(views.text(getString(R.string.main_intro)))
        addView(serverStatus)
        addView(entryStatus)
        addView(serverAction)
        addView(autoOpenButton)
        addView(views.button(getString(R.string.car_apps_title)) { open(CarAppsActivity::class.java) })
        addRow(videoRow)
        addRow(notificationRow)
        addRow(batteryRow)
        addView(views.heading(getString(R.string.main_wifi_heading)))
        addView(views.text(getString(R.string.main_wifi_help)))
        addRow(locationRow)
        addView(wifiList)
        addView(views.button(getString(R.string.main_log)) { open(LogActivity::class.java) })
        addView(views.button(getString(R.string.main_pair_again)) { PairingReceiver.start(this@MainActivity) })
        addView(diagnosticsButton())
        addView(views.text(getString(R.string.main_setup_help)))
    }

    private fun refresh() {
        autoOpenButton.text = getString(if (Prefs.autoOpenOnConnect(this)) R.string.main_auto_open_on else R.string.main_auto_open_off)
        val notificationsAllowed = isGranted(Manifest.permission.POST_NOTIFICATIONS)
        videoRow.update(isGranted(Manifest.permission.READ_MEDIA_VIDEO))
        notificationRow.update(notificationsAllowed)
        batteryRow.update(getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName))
        locationRow.update(WifiNetworks.hasLocationPermission(this))
        refreshWifiList()
        entryStatus.text = CarEntryMode.phoneSummary(this, CarEntryMode.apply(this))
        refreshServer(notificationsAllowed)
    }

    private fun refreshServer(notificationsAllowed: Boolean) {
        val state = ShellGate.state()
        serverStatus.text = when (state) {
            ShellGate.State.NOT_PAIRED -> getString(R.string.main_not_paired)
            ShellGate.State.STARTING -> getString(R.string.main_starting)
            ShellGate.State.FAILED -> ShellGate.lastError?.let { getString(R.string.main_not_running, it) }
                ?: getString(R.string.main_waiting_for_car)
            ShellGate.State.READY -> getString(R.string.main_ready)
        }
        when (state) {
            ShellGate.State.NOT_PAIRED -> setServerAction(getString(R.string.main_pair)) {
                if (notificationsAllowed) {
                    PairingReceiver.start(this)
                } else {
                    permissionRequest.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            ShellGate.State.FAILED -> setServerAction(getString(R.string.main_restart)) { ShellGate.ensureRunning() }
            else -> serverAction.visibility = View.GONE
        }
    }

    private fun refreshWifiList() {
        wifiList.removeAllViews()
        val allowed = WifiNetworks.allowed(this).sorted()
        if (allowed.isEmpty()) wifiList.addView(views.text(getString(R.string.main_no_wifi)))
        allowed.forEach { ssid ->
            wifiList.addView(views.button("✕  $ssid") {
                WifiNetworks.remove(this, ssid)
                refreshWifiList()
            })
        }
        val current = WifiNetworks.currentSsid(this)
        if (current != null && current !in allowed) {
            wifiList.addView(views.button(getString(R.string.main_add_wifi, current)) {
                WifiNetworks.add(this, current)
                refreshWifiList()
            })
        }
    }

    private fun diagnosticsButton(): Button {
        val button = views.button(getString(R.string.diagnostics_title))
        button.setOnClickListener {
            button.text = getString(R.string.main_diagnostics_running)
            AaDiagnostics.capture(this, "manual") {
                button.text = getString(R.string.diagnostics_title)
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

    private fun open(activity: Class<*>) = startActivity(Intent(this, activity))

    private fun LinearLayout.addRow(row: StatusRow) {
        addView(row.status)
        addView(row.button)
    }

    private companion object {
        const val SERVER_STATUS_SP = 17f
    }
}
