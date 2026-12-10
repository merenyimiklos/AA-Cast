package hu.tukor.aacast

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Telefon újraindítás után (az első feloldáskor) újra feléleszti a készenléti szolgáltatást és a
 * szerverindítást. Feloldás előtt nem indulunk: a beállítások addig zárolt tárhelyen vannak.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        // Az Application.onCreate már lefutott; a szolgáltatás életben tartja a folyamatot.
        EventLog.log("Telefon indulás: AA Cast készenlét")
        KeepAliveService.start(context)
    }
}
