package hu.tukor.aacast

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        EventLog.log("Telefon indulás: AA Cast készenlét")
        KeepAliveService.start(context)
    }
}
