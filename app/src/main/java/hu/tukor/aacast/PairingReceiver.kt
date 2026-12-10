package hu.tukor.aacast

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import hu.tukor.aacast.background.Notifications
import hu.tukor.aacast.connection.AdbStarter
import hu.tukor.aacast.connection.ShellGate
import kotlin.concurrent.thread

// The pairing code is only valid while the Settings screen stays open, so it is entered from a notification.
class PairingReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val code = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_CODE)?.toString()?.trim()
        if (code.isNullOrEmpty()) return
        show(context, context.getString(R.string.pairing_in_progress), withInput = false)
        val pending = goAsync()
        thread(name = "AACast-pairing") {
            runCatching { AdbStarter.pair(context.applicationContext, code) }
                .onSuccess {
                    show(context, context.getString(R.string.pairing_done), withInput = false)
                    ShellGate.ensureRunning()
                }
                .onFailure {
                    EventLog.log("ADB pairing failed: $it")
                    show(context, context.getString(R.string.pairing_failed, it.message), withInput = true)
                }
            pending.finish()
        }
    }

    companion object {
        private const val KEY_CODE = "code"

        fun start(context: Context) {
            show(context, context.getString(R.string.pairing_instructions), withInput = true)
            val settings = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                .putExtra(":settings:fragment_args_key", "toggle_adb_wireless")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(settings) }
        }

        private fun show(context: Context, text: String, withInput: Boolean) {
            val builder = Notifications.builder(context, Notifications.Channel.PAIRING)
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentTitle(context.getString(R.string.pairing_title))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setOnlyAlertOnce(true)
            if (withInput) builder.addAction(codeInputAction(context))
            Notifications.show(context, Notifications.PAIRING_ID, builder.build())
        }

        private fun codeInputAction(context: Context): NotificationCompat.Action {
            val reply = PendingIntent.getBroadcast(
                context,
                0,
                Intent(context, PairingReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            val input = RemoteInput.Builder(KEY_CODE).setLabel(context.getString(R.string.pairing_code)).build()
            return NotificationCompat.Action.Builder(0, context.getString(R.string.pairing_enter_code), reply).addRemoteInput(input).build()
        }
    }
}
