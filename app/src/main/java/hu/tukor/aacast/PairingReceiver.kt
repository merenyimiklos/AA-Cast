package hu.tukor.aacast

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import kotlin.concurrent.thread

/**
 * Egyszeri párosítás a vezeték nélküli hibakereséssel. A kódot a Beállítások „Párosítás kóddal”
 * ablaka mutatja, és csak addig érvényes, amíg az ablak nyitva van; ezért értesítésből írható be,
 * a Beállítások elhagyása nélkül.
 */
class PairingReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val code = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_CODE)?.toString()?.trim()
        if (code.isNullOrEmpty()) return
        show(context, "Párosítás…", withInput = false)
        val pending = goAsync()
        thread(name = "AA Cast párosítás") {
            val result = runCatching { AdbStarter.pair(context.applicationContext, code) }
            result.onSuccess {
                show(context, "Kész! Az AA Cast mostantól magától indul.", withInput = false)
                ShellGate.ensureRunning()
            }.onFailure {
                EventLog.log("ADB párosítás sikertelen: $it")
                show(context, "Nem sikerült: ${it.message}. Próbáld újra egy új kóddal.", withInput = true)
            }
            pending.finish()
        }
    }

    companion object {
        private const val CHANNEL_ID = "pairing"
        private const val NOTIFICATION_ID = 3 // 1: CarSessionWatcher, 2: KeepAliveService
        private const val KEY_CODE = "code"

        /** Értesítés a kód beírásához, és a Fejlesztői beállítások megnyitása. */
        fun start(context: Context) {
            show(context, "Fejlesztői beállítások → Vezeték nélküli hibakeresés → Párosítás kóddal. A kódot írd be ide.", withInput = true)
            val settings = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                .putExtra(":settings:fragment_args_key", "toggle_adb_wireless")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(settings) }
        }

        private fun show(context: Context, text: String, withInput: Boolean) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Párosítás", NotificationManager.IMPORTANCE_HIGH))
            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentTitle("AA Cast párosítás")
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setOnlyAlertOnce(true)
            if (withInput) {
                val reply = Intent(context, PairingReceiver::class.java)
                    .setComponent(ComponentName(context, PairingReceiver::class.java))
                val pending = PendingIntent.getBroadcast(
                    context, 0, reply, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                )
                val input = RemoteInput.Builder(KEY_CODE).setLabel("Párosítási kód").build()
                builder.addAction(
                    NotificationCompat.Action.Builder(0, "Kód beírása", pending).addRemoteInput(input).build(),
                )
            }
            nm.notify(NOTIFICATION_ID, builder.build())
        }
    }
}
