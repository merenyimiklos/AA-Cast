package hu.tukor.aacast

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import androidx.car.app.connection.CarConnection
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * Figyeli az autó kapcsolatát. Amíg csatlakozik, fut a melegedésfigyelő, és (ha be van kapcsolva)
 * előtérbe hozza az AA Castot az autón; lecsatlakozáskor a második kijelzőn futó appokat a
 * telefonra parkolja (állapot megmarad), majd elengedi a kijelzőt.
 */
object CarSessionWatcher {

    private const val CHANNEL_ID = "server"
    private const val NOTIFICATION_ID = 1

    // A szerver indulására ennyit várunk, mielőtt szólnánk, hogy nem fut.
    private const val SERVER_CHECK_DELAY_MS = 20_000L
    // Az AA hostnak kell egy kis idő, mire fogadja az előtérbe hozást.
    private const val OPEN_DELAY_MS = 2_000L
    private const val OPEN_RETRY_MS = 5_000L

    private var wasConnected = false
    private lateinit var thermal: ThermalGuard
    private lateinit var appContext: Context
    private val handler = Handler(Looper.getMainLooper())
    private val checkServer = Runnable { warnIfServerMissing() }
    private const val DIAGNOSTICS_DELAY_MS = 20_000L
    private val captureDiagnostics = Runnable { AaDiagnostics.capture(appContext, "autó csatlakozás") }
    private val openOnCar = Runnable {
        if (!Prefs.autoOpenOnConnect(appContext)) return@Runnable
        EventLog.log("Autócsatlakozás: AA Cast előtérbe")
        CarForeground.open(appContext)
    }

    fun init(context: Context) {
        appContext = context.applicationContext
        thermal = ThermalGuard(context.applicationContext) {
            EventLog.log("Túlmelegedés: a második kijelző leáll")
            releaseDisplay()
            CarEvents.overheated()
        }
        CarConnection(context.applicationContext).type.observeForever { type ->
            val connected = type != CarConnection.CONNECTION_TYPE_NOT_CONNECTED
            if (connected && !wasConnected) {
                EventLog.log("Autó csatlakozott")
                KeepAliveService.start(context)
                thermal.start()
                PhoneScreenKeeper.start(context)
                // Ha a szerver nem fut (pl. a telefon újraindult), most magától elindul.
                ShellGate.setCarConnected(true)
                handler.postDelayed(checkServer, SERVER_CHECK_DELAY_MS)
                // Az Android Auto ekkorra már eldöntötte, megjelenhetnek-e az appjaink: ezt mentjük el.
                handler.postDelayed(captureDiagnostics, DIAGNOSTICS_DELAY_MS)
                handler.postDelayed(openOnCar, OPEN_DELAY_MS)
                handler.postDelayed(openOnCar, OPEN_RETRY_MS)
            } else if (!connected && wasConnected) {
                EventLog.log("Autó lecsatlakozott: appok parkolása, második kijelző leáll")
                // Előbb parkolás (még sötét panel mellett), aztán a telefon kijelzője visszakapcsolhat.
                releaseDisplay()
                thermal.stop()
                PhoneScreenKeeper.stop()
                ShellGate.setCarConnected(false)
                handler.removeCallbacks(checkServer)
                handler.removeCallbacks(captureDiagnostics)
                handler.removeCallbacks(openOnCar)
                AaDiagnostics.capture(appContext, "lecsatlakozás")
                appContext.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
            }
            wasConnected = connected
        }
    }

    /**
     * Ha a szerver az autó csatlakozása után sem indult el (pl. nincs párosítva, vagy nincs Wi-Fi),
     * értesítést küldünk a telefonra az okkal.
     */
    private fun warnIfServerMissing() {
        val state = ShellGate.state()
        if (state == ShellGate.State.READY || state == ShellGate.State.STARTING) return
        EventLog.log("Autó csatlakozott, de a szerver nem fut ($state)")
        val granted = ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) return
        val nm = appContext.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Szerver állapot", NotificationManager.IMPORTANCE_HIGH),
        )
        val open = Intent(appContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pending = PendingIntent.getActivity(appContext, 0, open, PendingIntent.FLAG_IMMUTABLE)
        val reason = if (state == ShellGate.State.NOT_PAIRED) {
            "Párosítsd egyszer az AA Cast appban."
        } else {
            "${ShellGate.lastError ?: "Ismeretlen hiba"}. Az autós Wi-Fi-re csatlakozva magától újrapróbálja."
        }
        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle("Az AA Cast nem tud elindulni")
            .setContentText(reason)
            .setStyle(NotificationCompat.BigTextStyle().bigText(reason))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        nm.notify(NOTIFICATION_ID, notification)
    }

    private fun releaseDisplay() {
        runCatching { ShellGate.client?.release() }
            .onFailure { EventLog.log("Leállítás sikertelen: $it") }
    }
}
